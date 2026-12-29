package dk.frankbille.kortopia.contract.server

import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.concurrent.atomic.AtomicInteger

/**
 * An empty database of its own on a PostgreSQL that all tests share. It is set up as in `docker-compose.yml`, because
 * the order of texts depends on that.
 */
class TestDatabase : AutoCloseable {

    private val name = "contract${count.incrementAndGet()}"
    private val connections = lazy { connect(name) }

    val url = "jdbc:postgresql://${container.host}:${container.firstMappedPort}/$name"
    val user: String = container.username
    val password: String = container.password

    init {
        asOwner("CREATE DATABASE $name")
    }

    /** Each row by the names of its columns, in the order of the statement. */
    fun rows(
        sql: String,
        vararg values: Any?,
    ): List<Map<String, Any?>> =
        synchronized(this) {
            connections.value.prepareStatement(sql).use { statement ->
                values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
                statement.executeQuery().use(::read)
            }
        }

    /** The only column of the only row. */
    fun value(
        sql: String,
        vararg values: Any?,
    ): Any? =
        rows(sql, *values).single().values.single()

    fun update(
        sql: String,
        vararg values: Any?,
    ): Int =
        synchronized(this) {
            connections.value.prepareStatement(sql).use { statement ->
                values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
                statement.executeUpdate()
            }
        }

    /** Does [sql] on a connection of its own and holds the rows it locks, until the result is closed. */
    fun hold(sql: String): AutoCloseable {
        val connection = connect(name)
        connection.autoCommit = false
        val rows = connection.createStatement().use { statement ->
            statement.executeQuery(sql).use(::read)
        }
        check(rows.isNotEmpty()) { "Nothing to hold: $sql" }
        return AutoCloseable {
            connection.rollback()
            connection.close()
        }
    }

    /** How many of the server's connections wait for somebody else's rows. */
    fun countWaiting(): Long =
        value("SELECT COUNT(*) FROM pg_stat_activity WHERE datname = '$name' AND wait_event_type = 'Lock'") as Long

    /** Nobody can reach it until [open] is called, as when the machine with the database is away. */
    fun shut() {
        asOwner("ALTER DATABASE $name WITH ALLOW_CONNECTIONS false")
        asOwner(
            """
            SELECT pg_terminate_backend(pid)
            FROM pg_stat_activity
            WHERE datname = '$name' AND application_name <> '$TESTS'
            """.trimIndent(),
        )
    }

    fun open() {
        asOwner("ALTER DATABASE $name WITH ALLOW_CONNECTIONS true")
    }

    override fun close() {
        if (connections.isInitialized()) {
            connections.value.close()
        }
        asOwner("DROP DATABASE $name WITH (FORCE)")
    }

    private fun read(result: ResultSet): List<Map<String, Any?>> {
        val columns = (1..result.metaData.columnCount).map(result.metaData::getColumnLabel)
        return buildList {
            while (result.next()) {
                add(columns.associateWith { column -> result.getObject(column) })
            }
        }
    }

    companion object {

        private const val TESTS = "contract-tests"
        private val count = AtomicInteger()

        private val container = PostgreSQLContainer("postgres:18-alpine")
            .withPassword("a-long-test-only-value-9481")
            .withEnv(
                "POSTGRES_INITDB_ARGS",
                "--locale-provider=builtin --builtin-locale=C.UTF-8 --encoding=UTF8",
            )
            .withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300")
            .also { it.start() }

        private fun connect(database: String): Connection =
            DriverManager.getConnection(
                "jdbc:postgresql://${container.host}:${container.firstMappedPort}/$database?ApplicationName=$TESTS",
                container.username,
                container.password,
            )

        private fun asOwner(sql: String) {
            connect(container.databaseName).use { connection ->
                connection.createStatement().use { it.execute(sql) }
            }
        }
    }
}
