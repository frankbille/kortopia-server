package dk.frankbille.kortopia.contract.server

import dk.frankbille.kortopia.contract.http.Client
import org.assertj.core.api.Assertions.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Semaphore

/**
 * A server with a database and a data folder of its own. It can be stopped and started again with both, also as another
 * version.
 *
 * @param settings on top of the ones every server needs. An empty value takes one of those away
 * @param emptyButSet names that are given to the server with an empty value, as Docker Compose gives what isn't filled
 * in
 */
class TestServer(
    program: ServerProgram = ServerProgram.underTest,
    private var settings: Map<String, String> = emptyMap(),
    private val emptyButSet: Set<String> = emptySet(),
) : AutoCloseable {

    val database = TestDatabase()
    val dataFolder: Path = Files.createTempDirectory("kortopia-contract-data")

    var process: ServerProcess = start(program)
        private set

    val address: String
        get() = "http://127.0.0.1:${process.port}"

    /** Somebody without a key. */
    fun anonymous(): Client =
        Client(this)

    /** The first administrator, on another device each time. */
    fun administrator(device: String = "Keeper's phone"): Client =
        anonymous().signIn(ADMINISTRATOR, PASSWORD, device)

    /** A new user, signed in. Their password is [PASSWORD]. */
    fun newUser(
        username: String,
        administrator: Boolean = false,
    ): Client {
        administrator().post(
            "/admin/users",
            mapOf("username" to username, "password" to PASSWORD, "administrator" to administrator),
        ).expect(201)
        return anonymous().signIn(username, PASSWORD, "$username's phone")
    }

    /** The program that delivers, with a key of its own. */
    fun newDeliverer(name: String = "Moss delivery"): Client {
        val key = administrator().post("/admin/sync-keys", mapOf("name" to name)).expect(201)
        return anonymous().withKey(key.text("key"))
    }

    fun stop() {
        process.stop()
    }

    /** The same database and folder, with this version of the server, and with [changed] settings from now on. */
    fun startAgain(
        program: ServerProgram = ServerProgram.underTest,
        changed: Map<String, String> = emptyMap(),
    ) {
        if (process.isRunning) {
            stop()
        }
        settings = settings + changed
        process = start(program)
    }

    /**
     * The values of portfolios and the totals of prices are worked out after the answer to what changed them. This
     * waits until nothing is left to do.
     */
    fun waitUntilWorkedOut() {
        waitUntil("the values and the totals are worked out") {
            val left = database.value(
                """
                SELECT (SELECT COUNT(*) FROM portfolio_value_work WHERE from_day IS NOT NULL)
                     + (SELECT COUNT(*) FROM price_day_work WHERE todo)
                """.trimIndent(),
            )
            left == 0L
        }
    }

    /** Looks again and again, and fails when it takes longer than [within]. */
    fun waitUntil(
        what: String,
        within: Duration = Duration.ofSeconds(30),
        isSo: () -> Boolean,
    ) {
        val end = System.nanoTime() + within.toNanos()
        while (!isSo()) {
            check(System.nanoTime() < end) {
                "It took longer than $within until $what. The server wrote:\n${process.output()}"
            }
            Thread.sleep(50)
        }
    }

    override fun close() {
        if (process.isRunning) {
            stop()
        }
        checkThatTheLogTellsNoSecrets()
        database.close()
        dataFolder.toFile().deleteRecursively()
    }

    private fun environment(): Map<String, String> =
        (
            mapOf(
                "KORTOPIA_DB_URL" to database.url,
                "KORTOPIA_DB_USER" to database.user,
                "KORTOPIA_DB_PASSWORD" to database.password,
                "KORTOPIA_DATA_DIR" to dataFolder.toString(),
                "KORTOPIA_ADMIN_USERNAME" to ADMINISTRATOR,
                "KORTOPIA_ADMIN_PASSWORD" to PASSWORD,
                "KORTOPIA_EXCHANGE_RATES" to "false",
            ) + settings
        ).filterValues { it.isNotEmpty() } + emptyButSet.associateWith { "" }

    private fun start(program: ServerProgram): ServerProcess {
        // Starting is most of the work, and a small machine that starts many at once finishes none of them.
        starting.acquire()
        try {
            return ServerProcess(program, environment()).also(::waitUntilReady)
        } finally {
            starting.release()
        }
    }

    private fun waitUntilReady(started: ServerProcess) {
        val end = System.nanoTime() + LONGEST_START.toNanos()
        while (!started.isReady()) {
            check(started.isRunning) { "The server stopped:\n${started.output()}" }
            check(System.nanoTime() < end) { "The server wasn't ready after $LONGEST_START:\n${started.output()}" }
            Thread.sleep(50)
        }
    }

    /**
     * Every server in the tests is asked this when it is done: the log never has keys, passwords, emails or what
     * somebody looked at.
     */
    private fun checkThatTheLogTellsNoSecrets() {
        assertThat(process.output())
            .doesNotContainPattern("kp[skb]_[\\w-]{8}")
            .doesNotContain(PASSWORD)
            .doesNotContain("@example.org")
            .doesNotContain("moss1-0")
    }

    companion object {

        const val ADMINISTRATOR = "keeper"
        const val PASSWORD = "correct horse battery staple"

        private val LONGEST_START: Duration = Duration.ofMinutes(3)
        private val starting = Semaphore(3)
    }
}
