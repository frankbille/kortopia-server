package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.synckey.CreatedSyncKey
import dk.frankbille.kortopia.server.synckey.SyncKey
import dk.frankbille.kortopia.server.synckey.SyncKeyRepository
import dk.frankbille.kortopia.server.user.NewUser
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.useradministration.ChangeUserInput
import dk.frankbille.kortopia.server.useradministration.UserAdministrationService
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import javax.sql.DataSource
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** Time stands still, until a test moves it. */
class TestClock : Clock() {
    @Volatile
    var now: Instant = START
    override fun instant() = now
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?) = this
    fun forward(by: Duration) { now += by }

    companion object {
        val START: Instant = Instant.parse("2030-06-15T12:00:00Z")
    }
}

@Configuration
class TestBeans {
    @Bean
    @Primary
    fun testClock() = TestClock()
}

/**
 * The whole server with a database of its own, on PostgreSQL in a container. Tests talk to it over HTTP, as the app does.
 *
 * @param prepare is run on the empty database before the server starts, as to fill it as an older version left it
 */
class Server(vararg settings: String, prepare: ((DataSource) -> Unit)? = null) : AutoCloseable {
    private val dataDir = Files.createTempDirectory("kortopia-test")
    private val databaseSettings: Array<String> = newDatabase()
    val context: ConfigurableApplicationContext = run {
        if (prepare != null) {
            prepare(DriverManagerDataSource(databaseSettings.first().substringAfter('='), postgres.username, postgres.password))
        }
        SpringApplicationBuilder(Application::class.java).run(
            "--server.port=0", "--kortopia.data-dir=$dataDir",
            "--kortopia.admin.username=$ADMIN", "--kortopia.admin.password=$PASSWORD", *databaseSettings, *settings,
        )
    }
    val port = context.environment.getProperty("local.server.port")!!.toInt()
    val clock = bean<TestClock>()
    val db = bean<Database>()

    inline fun <reified T : Any> bean(): T = context.getBean(T::class.java)

    /** Empties everything, and makes the administrator again. */
    fun reset() {
        clock.now = TestClock.START
        bean<AttemptLimitService>().forgetAll()
        db.write {
            // First, as the worker that adds up the days locks it before the others. In another order the two could wait for each other.
            for (table in listOf("price_day_work", "price_point", "price_series", "price_source", "card_image", "card", "card_set", "app_user", "sync_key", "oidc_attempt", "backoffice_session", "last_delivery", "exchange_rate", "price_day", "price_jump",
                "backoffice_administrator", "delivery", "administrator_action")) {
                db.jdbc.update("DELETE FROM $table")
            }
        }
        createUser(ADMIN, password = PASSWORD, isAdministrator = true, isEmailTrusted = true)
    }

    /** The value of portfolios and the totals of prices for each day are worked out after the answer. This waits until there is nothing left to do. */
    fun settled() {
        val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        for (left in listOf("portfolio_value_work WHERE from_day IS NOT NULL", "price_day_work WHERE todo = TRUE")) {
            while (db.jdbc.queryForObject("SELECT COUNT(*) FROM $left", Long::class.java) != 0L) {
                check(System.nanoTime() < until) { "Not worked out within 10 seconds: $left" }
                Thread.sleep(10)
            }
        }
    }

    fun anonymous() = Client(this, null)

    /** Signed in without going through sign-in, which has tests of its own. */
    fun signedIn(username: String, device: String = "test"): Client {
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
        return users.saveNewUser(users.prepareNewUser(NewUser(username, email, password, isAdministrator, isEmailTrusted)))
    }

    /** As an administrator does it, but nothing is remembered of that. */
    fun changeUser(
        userId: String,
        input: ChangeUserInput,
    ): User {
        val administrator = bean<SessionService>().authenticate(admin().key!!)!!
        val before = db.jdbc.queryForObject("SELECT COUNT(*) FROM administrator_action", Long::class.java)
        val changed = bean<UserAdministrationService>().changeUser(administrator, userId, input)
        db.jdbc.update("DELETE FROM administrator_action WHERE number > (SELECT COALESCE(MAX(number), 0) FROM (SELECT number FROM administrator_action ORDER BY number LIMIT ?) kept)", before)
        db.jdbc.update("DELETE FROM session WHERE id = ?", administrator.sessionId)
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
         * Without autovacuum: it could count the rows of a table just when a test has emptied it. The database would then go on believing that it is nearly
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
                "--kortopia.db.user=${postgres.username}", "--kortopia.db.password=${postgres.password}",
            )
        }

        /** With the default settings. Shared by the tests, which run one at a time and call [reset] first. */
        val shared by lazy { Server() }
        val http: HttpClient = HttpClient.newHttpClient()
    }
}

class Answer(val status: Int, val headers: java.net.http.HttpHeaders, val bytes: ByteArray) {
    val text get() = String(bytes)
    val json: JsonNode by lazy { mapper.readTree(bytes) }
    operator fun get(field: String): JsonNode = json.get(field) ?: error("No $field in $text")
    val lines: List<JsonNode> get() = text.lines().filter { it.isNotBlank() }.map(mapper::readTree)

    companion object {
        val mapper = ObjectMapper()
    }
}

/** Somebody who talks to the server. Every answer is checked against the contract. Paths are without `/api/v1`. */
class Client(private val server: Server, val key: String?) {
    fun get(path: String, vararg headers: Pair<String, String>) = send("GET", path, null, null, *headers)
    fun delete(path: String) = send("DELETE", path, null, null)

    /** [body] is anything that Jackson can write: a map, a list... It must follow the contract unless [wrong]. */
    fun post(path: String, body: Any? = null, wrong: Boolean = false) = sendJson("POST", path, body, wrong)
    fun put(path: String, body: Any, wrong: Boolean = false) = sendJson("PUT", path, body, wrong)
    fun patch(path: String, body: Any, wrong: Boolean = false) = sendJson("PATCH", path, body, wrong)

    /** A delivery of lines. Each is a map, or a text that is sent as it is. */
    fun deliver(path: String, lines: List<Any>, vararg headers: Pair<String, String>) = send(
        "POST", path, lines.joinToString("\n") { it as? String ?: Answer.mapper.writeValueAsString(it) }.toByteArray(), "application/x-ndjson", *headers,
    )

    private fun sendJson(method: String, path: String, body: Any?, wrong: Boolean): Answer {
        val text = body?.let { it as? String ?: Answer.mapper.writeValueAsString(it) }
        if (text != null && !wrong) Contract.checkRequest(method, path.substringBefore('?'), text)
        return send(method, path, text?.toByteArray(), "application/json")
    }

    fun send(method: String, path: String, body: ByteArray?, contentType: String?, vararg headers: Pair<String, String>): Answer {
        val request = HttpRequest.newBuilder(URI("http://localhost:${server.port}/api/v1$path"))
            .method(method, body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
            .header("Accept-Encoding", "gzip").timeout(Duration.ofSeconds(60))
        if (key != null) request.header("Authorization", "Bearer $key")
        if (contentType != null && body != null) request.header("Content-Type", contentType)
        headers.forEach { (name, value) -> request.header(name, value) }
        val response = Server.http.send(request.build(), BodyHandlers.ofByteArray())
        val zipped = response.headers().firstValue("Content-Encoding").orElse("") == "gzip"
        val bytes = if (zipped) GZIPInputStream(ByteArrayInputStream(response.body())).readAllBytes() else response.body()
        Contract.check(method, path.substringBefore('?'), response.statusCode(), response.headers().firstValue("Content-Type").orElse(null), bytes)
        return Answer(response.statusCode(), response.headers(), bytes)
    }
}
