package dk.frankbille.kortopia.server

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.nio.file.Path

/** Everything that can be set, as `kortopia.data-dir` or `KORTOPIA_DATA_DIR`. Explained in README.md. Empty is the same as not set. */
@ConfigurationProperties("kortopia")
data class Settings(
    val dataDir: Path = Path.of("data"),
    val db: Db = Db(),
    val admin: Admin = Admin(),
    /** Where the server is seen from outside, such as https://cards.example.org. Only needed for signing in with a provider. */
    val publicUrl: String = "",
    /** The app's own address, which a sign-in with a provider ends at. */
    val appRedirect: String = "dk.frankbille.kortopia:/signed-in",
    /** Can cards, prices and pictures be read without signing in? */
    val publicCatalog: Boolean = false,
    val signUp: Boolean = false,
    /** Believe the X-Forwarded headers. Only right when nobody can reach the server except through the proxy. */
    val trustProxy: Boolean = false,
    /** Fetch exchange rates once a day? The only thing the server fetches by itself. */
    val exchangeRates: Boolean = true,
    /** Where from. Another address than the European Central Bank's is for trying things out. */
    val exchangeRatesUrl: String = "",
    val sessionDays: Long = 180,
    /** Where a provider's group decides who may use the app: how long until somebody has to sign in with the provider again. */
    val groupDays: Long = 30,
    val oidc: Map<String, Provider> = emptyMap(),
) {
    data class Db(val url: String = "", val user: String = "", val password: String = "")

    data class Admin(val username: String = "", val email: String = "", val password: String = "")

    data class Provider(
        val name: String = "", val issuer: String = "", val clientId: String = "", val clientSecret: String = "",
        /** Who may use the app, and who may use the backoffice. Not set: no group decides, and there is no backoffice. */
        val usersGroup: String = "", val adminsGroup: String = "",
        /** Where the groups come from. The claim has the same name as the scope, if nothing else is set. */
        val groupsScope: String = "", val groupsClaim: String = "",
    ) {
        val asksForGroups get() = usersGroup.isNotBlank() || adminsGroup.isNotBlank()
        val scopeOfGroups get() = groupsScope.ifBlank { "groups" }
        val claimOfGroups get() = groupsClaim.ifBlank { scopeOfGroups }
    }

    /** Those that are filled in. */
    val providers: Map<String, Provider> get() = oidc.filterValues { it.issuer.isNotBlank() }

    /** Those with a group for administrators. Without any, there is no backoffice. */
    val backofficeProviders: Map<String, Provider> get() = providers.filterValues { it.adminsGroup.isNotBlank() }

    /** Only http on the same machine, to try things out, is without https. */
    val isHttps: Boolean get() = publicUrl.startsWith("https:")

    /** Stops the server from starting with settings that are missing or unsafe. The text is shown without the values. */
    fun check() {
        val problems = buildList {
            if (db.url.isNotBlank()) {
                if (!db.url.startsWith("jdbc:postgresql:")) add("KORTOPIA_DB_URL must begin with jdbc:postgresql: (leave it out to use SQLite)")
                if (db.user.isBlank()) add("KORTOPIA_DB_USER is missing")
                if (db.password.length < 12 || Passwords.isCommon(db.password)) {
                    add("KORTOPIA_DB_PASSWORD is missing or unsafe: use at least 12 random characters, such as from: openssl rand -hex 24")
                }
                if ("password=" in db.url) add("KORTOPIA_DB_URL must not contain a password: use KORTOPIA_DB_PASSWORD")
            }
            if (sessionDays !in 1..3650) add("KORTOPIA_SESSION_DAYS must be from 1 to 3650")
            if (groupDays !in 1..3650) add("KORTOPIA_GROUP_DAYS must be from 1 to 3650")
            if (providers.isNotEmpty() && !isSafe(publicUrl)) {
                add("KORTOPIA_PUBLIC_URL must be the server's https address when there is a provider to sign in with")
            }
            for ((id, provider) in providers) {
                if (!id.matches(Regex("[a-z0-9]{1,30}"))) add("The name of the provider '$id' may only have a-z and 0-9")
                if (provider.clientId.isBlank()) add("KORTOPIA_OIDC_${id.uppercase()}_CLIENTID is missing")
                if (!isSafe(provider.issuer)) add("KORTOPIA_OIDC_${id.uppercase()}_ISSUER must be an https address")
                if (!provider.asksForGroups) continue
                if (!provider.scopeOfGroups.matches(Regex("[\\x21\\x23-\\x5B\\x5D-\\x7E]+"))) add("KORTOPIA_OIDC_${id.uppercase()}_GROUPSSCOPE must be one scope")
                if (provider.claimOfGroups in setOf("openid", "email", "profile")) {
                    add("KORTOPIA_OIDC_${id.uppercase()}_GROUPSCLAIM is missing: the name of the claim that has the groups")
                }
            }
            // Otherwise the one without a group would be a way around the other.
            if (providers.values.groupBy { it.issuer }.values.any { same -> same.map { it.usersGroup to it.adminsGroup }.distinct().size > 1 }) {
                add("Two providers with the same ISSUER must have the same USERSGROUP and ADMINSGROUP")
            }
            if (signUp && providers.values.any { it.usersGroup.isNotBlank() }) {
                add("KORTOPIA_SIGN_UP must be false when a USERSGROUP decides who may use the app: anybody could make a user with a password")
            }
            if (exchangeRatesUrl.isNotBlank() && !isSafe(exchangeRatesUrl)) add("KORTOPIA_EXCHANGE_RATES_URL must be an https address")
            if (runCatching { URI(appRedirect).isAbsolute }.getOrDefault(false).not() || appRedirect.contains('#')) {
                add("KORTOPIA_APP_REDIRECT must be an address")
            }
        }
        if (problems.isNotEmpty()) throw UnsafeSettings(problems)
    }

    /** Plain http is only for trying things out on the same machine. */
    private fun isSafe(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.host != null && uri.query == null && uri.fragment == null &&
            (uri.scheme == "https" || (uri.scheme == "http" && uri.host in setOf("localhost", "127.0.0.1")))
    }.getOrDefault(false)
}

class UnsafeSettings(val problems: List<String>) : RuntimeException("The server can't start with these settings:\n" + problems.joinToString("\n") { "  - $it" })
