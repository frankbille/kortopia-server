package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.UnsafeSettings
import dk.frankbille.kortopia.server.web.ApiException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.stereotype.Component

/** Makes the first user from the settings, before the server takes any requests. With users in the database, those settings do nothing. */
@Component
class FirstAdministrator(private val users: Users, private val settings: Settings) : SmartInitializingSingleton {
    override fun afterSingletonsInstantiated() {
        if (!users.none()) return
        val admin = settings.admin
        if (admin.username.isBlank() || admin.password.isBlank()) {
            throw UnsafeSettings(listOf("There are no users yet: set KORTOPIA_ADMIN_USERNAME and KORTOPIA_ADMIN_PASSWORD to make the first administrator"))
        }
        try {
            users.hash(admin.password, admin.username, shortest = 12)
            users.create(admin.username, admin.email.ifBlank { null }, admin.password, administrator = true, emailTrusted = true)
        } catch (error: ApiException) {
            throw UnsafeSettings(listOf("The first administrator can't be made: ${error.detail}. See KORTOPIA_ADMIN_USERNAME, _EMAIL and _PASSWORD"))
        }
        LoggerFactory.getLogger(javaClass).info("Made the first administrator. KORTOPIA_ADMIN_PASSWORD isn't needed any more")
    }
}
