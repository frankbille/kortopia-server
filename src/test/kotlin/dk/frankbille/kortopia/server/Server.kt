package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.synckey.CreatedSyncKey
import dk.frankbille.kortopia.server.synckey.SyncKey
import dk.frankbille.kortopia.server.synckey.SyncKeyRepository
import dk.frankbille.kortopia.server.user.NewUser
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import dk.frankbille.kortopia.server.user.administration.UserAdministrationService
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionOperations
import org.testcontainers.postgresql.PostgreSQLContainer
import java.net.http.HttpClient
import java.nio.file.Files
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

/**
 * The whole server with a database of its own, on PostgreSQL in a container. Tests talk to it over HTTP, as the app
 * does.
 *
 * @param prepare is run on the empty database before the server starts, as to fill it as an older version left it
 */
class Server(
    vararg settings: String,
    prepare: ((DataSource) -> Unit)? = null,
) : AutoCloseable {

    private val dataDir = Files.createTempDirectory("kortopia-test")
    private val databaseSettings: Array<String> = newDatabase()
    val context: ConfigurableApplicationContext =
        run {
            if (prepare != null) {
                prepare(
                    DriverManagerDataSource(
                        databaseSettings.first().substringAfter('='),
                        postgres.username,
                        postgres.password,
                    ),
                )
            }
            SpringApplicationBuilder(Application::class.java).run(
                "--server.port=0",
                // Only here: macOS lets another program take the same port on this address,
                // and it would get our requests.
                "--server.address=127.0.0.1",
                "--kortopia.data-dir=$dataDir",
                "--kortopia.admin.username=$ADMIN",
                "--kortopia.admin.password=$PASSWORD",
                *databaseSettings,
                *settings,
            )
        }
    val port = context.environment.getProperty("local.server.port")!!.toInt()
    val clock = bean<TestClock>()

    /** For what can only be seen in the database, or that no request can do. */
    val jdbcTemplate = bean<JdbcTemplate>()
    val transaction = bean<TransactionOperations>()

    inline fun <reified T : Any> bean(): T = context.getBean(T::class.java)

    /** Empties everything, and makes the administrator again. */
    fun reset() {
        clock.now = TestClock.START
        bean<AttemptLimitService>().forgetAll()
        transaction.executeWithoutResult {
            // price_day_work first: the worker locks it before price_day, and the other order here can deadlock.
            for (table in listOf(
                "price_day_work",
                "price_point",
                "price_series",
                "graded_price_point",
                "graded_price_series",
                "price_source",
                "graded_price_point",
                "graded_price_series",
                "card_image",
                "card_fingerprint",
                "card",
                "card_set",
                "app_user",
                "sync_key",
                "oidc_attempt",
                "backoffice_session",
                "last_delivery",
                "exchange_rate",
                "price_day",
                "price_jump",
                "backoffice_administrator",
                "delivery",
                "administrator_action",
            )) {
                jdbcTemplate.update("DELETE FROM $table")
            }
        }
        createUser(ADMIN, password = PASSWORD, isAdministrator = true, isEmailTrusted = true)
    }

    /**
     * The value of portfolios and the totals of prices for each day are worked out after the answer. This waits until
     * there is nothing left to do.
     */
    fun settled() {
        val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        for (left in listOf("portfolio_value_work WHERE from_day IS NOT NULL", "price_day_work WHERE todo = TRUE")) {
            while (jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $left", Long::class.java) != 0L) {
                check(System.nanoTime() < until) { "Not worked out within 10 seconds: $left" }
                Thread.sleep(10)
            }
        }
    }

    fun anonymous() = Client(this, null)

    /** Signed in without going through sign-in, which has tests of its own. */
    fun signedIn(
        username: String,
        device: String = "test",
    ): Client {
        val users = bean<UserService>()
        val user = users.findUserByLogin(username) ?: createUser(username)
        return Client(this, bean<SessionService>().beginSession(user, device)!!.key)
    }

    /** Without an administrator, so that nothing is remembered as done by one. */
    fun createUser(
        username: String,
        email: String? = null,
        password: String? = null,
        isAdministrator: Boolean = false,
        isEmailTrusted: Boolean = false,
    ): User {
        val users = bean<UserService>()
        return users.saveNewUser(
            users.prepareNewUser(NewUser(username, email, password, isAdministrator, isEmailTrusted)),
        )
    }

    /** As an administrator does it, but nothing is remembered of that. */
    fun changeUser(
        userId: String,
        input: ChangeUserInput,
    ): User {
        val administrator = bean<SessionService>().authenticate(admin().key!!)!!
        val before = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM administrator_action", Long::class.java)
        val changed = bean<UserAdministrationService>().changeUser(administrator, userId, input)
        jdbcTemplate.update(
            "DELETE FROM administrator_action WHERE number > (SELECT COALESCE(MAX(number), 0) " +
                "FROM (SELECT number FROM administrator_action ORDER BY number LIMIT ?) kept)",
            before,
        )
        jdbcTemplate.update("DELETE FROM session WHERE id = ?", administrator.sessionId)
        return changed
    }

    fun admin() = signedIn(ADMIN)

    fun sync() = Client(this, createSyncKey("test").key)

    /** Without an administrator, so that nothing is remembered as done by one. */
    fun createSyncKey(name: String): CreatedSyncKey {
        val created = CreatedSyncKey(UUID.randomUUID().toString(), name, Keys.create(Keys.SYNC_PREFIX))
        bean<SyncKeyRepository>().save(SyncKey(created.id, name, Keys.hash(created.key), clock.millis()))
        return created
    }

    override fun close() = context.close()

    companion object {

        const val ADMIN = "keeper"
        const val PASSWORD = "correct horse battery staple"
        private val databases = AtomicInteger()

        /**
         * Without autovacuum: it could count the rows of a table just when a test has emptied it. The database would
         * then go on believing that it is nearly
         * empty, and work out thousands of prices in a way that takes minutes.
         */
        private val postgres by lazy {
            PostgreSQLContainer("postgres:18-alpine")
                .withPassword("a-long-test-only-value-9481")
                .withCommand("postgres", "-c", "fsync=off", "-c", "autovacuum=off")
                .also { it.start() }
        }

        /** The settings for an empty database. */
        fun newDatabase(): Array<String> {
            val name = "test${databases.incrementAndGet()}"
            postgres.createConnection("").use { it.createStatement().execute("CREATE DATABASE $name") }
            return arrayOf(
                "--kortopia.db.url=jdbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/$name",
                "--kortopia.db.user=${postgres.username}",
                "--kortopia.db.password=${postgres.password}",
            )
        }

        /** With the default settings. Shared by the tests, which run one at a time and call [reset] first. */
        val shared by lazy { Server() }
        val http: HttpClient = HttpClient.newHttpClient()
    }
}
