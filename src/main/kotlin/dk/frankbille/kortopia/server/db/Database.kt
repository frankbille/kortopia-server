package dk.frankbille.kortopia.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import dk.frankbille.kortopia.server.Settings
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.util.Properties
import javax.sql.DataSource

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(Settings::class)
class DatabaseConfiguration {
    @Bean(destroyMethod = "close")
    fun dataSource(settings: Settings): HikariDataSource {
        settings.check()
        return HikariDataSource(if (settings.db.url.isBlank()) sqlite(settings) else postgres(settings.db))
    }

    @Bean
    fun transactionManager(dataSource: DataSource) = JdbcTransactionManager(dataSource)

    private fun postgres(db: Settings.Db) = HikariConfig().apply {
        jdbcUrl = db.url
        username = db.user
        password = db.password
        maximumPoolSize = 10
        minimumIdle = 1
        // Many rows in one statement instead of one each: several times faster for a big delivery.
        addDataSourceProperty("reWriteBatchedInserts", "true")
        addDataSourceProperty("ApplicationName", "kortopia-server")
        addDataSourceProperty("logServerErrorDetail", "false") // would put the values of a row in the log
    }

    private fun sqlite(settings: Settings) = HikariConfig().apply {
        Files.createDirectories(settings.dataDir)
        jdbcUrl = "jdbc:sqlite:${settings.dataDir.resolve("kortopia.db")}"
        maximumPoolSize = 6
        minimumIdle = 1
        dataSourceProperties = Properties().apply {
            setProperty("journal_mode", "WAL") // readers don't wait for the writer
            setProperty("synchronous", "FULL") // what was answered as saved is on the disk
            setProperty("foreign_keys", "true")
            setProperty("busy_timeout", "60000") // a writer waits for its turn
            setProperty("transaction_mode", "IMMEDIATE") // takes the turn at once, so it can't be refused halfway
        }
    }
}

/**
 * The little that both databases share. All other SQL is written so that PostgreSQL and SQLite understand it.
 * Reading needs no transaction: on SQLite, one would wait for the writer.
 */
@Component
class Database(val jdbc: JdbcTemplate, manager: JdbcTransactionManager, private val json: ObjectMapper, settings: Settings) {
    private val transaction = TransactionTemplate(manager)
    val isSqlite = settings.db.url.isBlank()

    /** All or nothing. */
    fun <T : Any> write(work: () -> T): T = transaction.execute { work() }

    /** `"id ${db.among}"` with [list] as its one argument, however long the list is. */
    val among = if (isSqlite) "IN (SELECT value FROM json_each(?))" else "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)))"

    /** For whole numbers. */
    val amongNumbers = if (isSqlite) among else "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)::integer))"

    /** Rows with an `id` and a `number`, which are given as one parameter: see [pairs]. */
    val paired =
        if (isSqlite) "SELECT json_extract(value, '$[0]') AS id, json_extract(value, '$[1]') AS number FROM json_each(?)"
        else "SELECT value ->> 0 AS id, CAST(value ->> 1 AS INTEGER) AS number FROM jsonb_array_elements(CAST(? AS jsonb))"

    fun pairs(numbers: Map<String, Long>) = list(numbers.map { listOf(it.key, it.value) })

    fun list(values: Collection<Any>): String = json.writeValueAsString(values)
}
