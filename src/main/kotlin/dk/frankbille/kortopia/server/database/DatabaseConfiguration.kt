package dk.frankbille.kortopia.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.settings.SettingsRules
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.transaction.annotation.EnableTransactionManagement
import org.springframework.transaction.annotation.RollbackOn

private const val MOST_CONNECTIONS = 10

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KortopiaProperties::class)
@EnableJpaRepositories("dk.frankbille.kortopia.server", queryEnhancerSelector = PlainQueryEnhancerSelector::class)
@EnableTransactionManagement(proxyTargetClass = true, rollbackOn = RollbackOn.ALL_EXCEPTIONS)
class DatabaseConfiguration {

    /** Nothing works without it, so this is where the server stops when the settings are unsafe. */
    @Bean(destroyMethod = "close")
    fun dataSource(properties: KortopiaProperties): HikariDataSource {
        SettingsRules.check(properties)
        return HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = properties.db.url
                username = properties.db.user
                password = properties.db.password
                maximumPoolSize = MOST_CONNECTIONS
                minimumIdle = 1
                // Many rows in one statement instead of one each: several times faster for a big delivery.
                addDataSourceProperty("reWriteBatchedInserts", "true")
                addDataSourceProperty("ApplicationName", "kortopia-server")
                // Would put the values of a row in the log.
                addDataSourceProperty("logServerErrorDetail", "false")
            },
        )
    }
}
