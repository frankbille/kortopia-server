package dk.frankbille.kortopia.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import dk.frankbille.kortopia.server.settings.DatabaseProperties
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.settings.SettingsValidator
import javax.sql.DataSource
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KortopiaProperties::class)
class DatabaseConfiguration {
    @Bean(destroyMethod = "close")
    fun dataSource(settings: KortopiaProperties): HikariDataSource {
        SettingsValidator.validate(settings)
        return HikariDataSource(postgres(settings.db))
    }

    @Bean
    fun transactionManager(dataSource: DataSource) = JdbcTransactionManager(dataSource)

    private fun postgres(db: DatabaseProperties) = HikariConfig().apply {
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
}

@Component
class Database(val jdbc: JdbcTemplate, manager: JdbcTransactionManager, private val json: ObjectMapper) {
    private val transaction = TransactionTemplate(manager)

    /** All or nothing. */
    fun <T : Any> write(work: () -> T): T = transaction.execute { work() }

    /** `"id ${db.among}"` with [list] as its one argument, however long the list is. */
    val among = "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)))"

    /** For whole numbers. */
    val amongNumbers = "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)::integer))"

    /** Rows with an `id` and a `number`, which are given as one parameter: see [pairs]. */
    val paired = "SELECT value ->> 0 AS id, CAST(value ->> 1 AS INTEGER) AS number FROM jsonb_array_elements(CAST(? AS jsonb))"

    fun pairs(numbers: Map<String, Long>) = list(numbers.map { listOf(it.key, it.value) })

    fun list(values: Collection<Any>): String = json.writeValueAsString(values)
}
