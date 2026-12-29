package dk.frankbille.kortopia.server.user

import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.settings.UnsafeSettingsException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.stereotype.Component

private const val SHORTEST_PASSWORD = 12

/**
 * Makes the first user from the settings, before the server takes any requests. With users in the database, those
 * settings do nothing.
 */
@Component
class FirstAdministratorInitializer(
    private val userService: UserService,
    private val properties: KortopiaProperties,
) : SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        if (userService.countUsers() > 0) {
            return
        }
        val administrator = properties.admin
        if (administrator.username.isBlank() || administrator.password.isBlank()) {
            stop(
                "There are no users yet: set KORTOPIA_ADMIN_USERNAME and KORTOPIA_ADMIN_PASSWORD to make the first " +
                    "administrator",
            )
        }
        try {
            userService.checkNewPassword(administrator.password, administrator.username, SHORTEST_PASSWORD)
            userService.saveNewUser(
                userService.prepareNewUser(
                    NewUser(
                        username = administrator.username,
                        email = administrator.email.ifBlank { null },
                        password = administrator.password,
                        isAdministrator = true,
                        isEmailTrusted = true,
                    ),
                ),
            )
        } catch (exception: ErrorCodeException) {
            stop(
                "The first administrator can't be made: ${exception.detail}. See KORTOPIA_ADMIN_USERNAME, _EMAIL and " +
                    "_PASSWORD",
            )
        }
        log.info("Made the first administrator. KORTOPIA_ADMIN_PASSWORD isn't needed any more")
    }

    private fun stop(problem: String): Nothing = throw UnsafeSettingsException(listOf(problem))

    private companion object {

        val log = LoggerFactory.getLogger(FirstAdministratorInitializer::class.java)!!
    }
}
