package dk.frankbille.kortopia.server.settings

import dk.frankbille.kortopia.server.password.PasswordRules
import java.net.URI

private const val SHORTEST_DATABASE_PASSWORD = 12
private const val MOST_DAYS = 3650
private const val MOST_SCANS = 100_000
private val PROVIDER_ID = Regex("[a-z0-9]{1,30}")
private val SCOPE = Regex("[\\x21\\x23-\\x5B\\x5D-\\x7E]+")
private val CLAIMS_WITH_ANOTHER_MEANING = setOf("openid", "email", "profile")
private val THIS_MACHINE = setOf("localhost", "127.0.0.1")

/** Stops the server from starting with settings that are missing or unsafe. */
object SettingsRules {

    fun check(properties: KortopiaProperties) {
        val problems =
            databaseProblems(properties.db) +
                dayProblems(properties) +
                scanProblems(properties) +
                providerProblems(properties) +
                addressProblems(properties)
        if (problems.isNotEmpty()) {
            throw UnsafeSettingsException(problems)
        }
    }

    private fun databaseProblems(database: DatabaseProperties): List<String> {
        if (database.url.isBlank()) {
            return listOf(
                "KORTOPIA_DB_URL is missing: the address of a PostgreSQL database, " +
                    "such as jdbc:postgresql://db:5432/kortopia",
            )
        }
        return buildList {
            if (!database.url.startsWith("jdbc:postgresql:")) {
                add("KORTOPIA_DB_URL must begin with jdbc:postgresql:")
            }
            if (database.user.isBlank()) {
                add("KORTOPIA_DB_USER is missing")
            }
            if (database.password.length < SHORTEST_DATABASE_PASSWORD || PasswordRules.isCommon(database.password)) {
                add(
                    "KORTOPIA_DB_PASSWORD is missing or unsafe: use at least 12 random characters, " +
                        "such as from: openssl rand -hex 24",
                )
            }
            if ("password=" in database.url) {
                add("KORTOPIA_DB_URL must not contain a password: use KORTOPIA_DB_PASSWORD")
            }
        }
    }

    private fun dayProblems(properties: KortopiaProperties): List<String> =
        buildList {
            if (properties.sessionDays !in 1..MOST_DAYS) {
                add("KORTOPIA_SESSION_DAYS must be from 1 to 3650")
            }
            if (properties.groupDays !in 1..MOST_DAYS) {
                add("KORTOPIA_GROUP_DAYS must be from 1 to 3650")
            }
            if (properties.scanDays !in 1..MOST_DAYS) {
                add("KORTOPIA_SCAN_DAYS must be from 1 to 3650")
            }
        }

    private fun scanProblems(properties: KortopiaProperties): List<String> =
        buildList {
            if (properties.scansPerUser !in 1..MOST_SCANS) {
                add("KORTOPIA_SCANS_PER_USER must be from 1 to 100000")
            }
        }

    private fun providerProblems(properties: KortopiaProperties): List<String> =
        buildList {
            val providers = properties.providers
            if (providers.isNotEmpty() && !isSafe(properties.publicUrl)) {
                add("KORTOPIA_PUBLIC_URL must be the server's https address when there is a provider to sign in with")
            }
            providers.forEach { (id, provider) -> addAll(providerProblems(id, provider)) }
            if (haveOneIssuerWithDifferentGroups(providers.values)) {
                add("Two providers with the same ISSUER must have the same USERSGROUP and ADMINSGROUP")
            }
            if (properties.signUp && providers.values.any { it.usersGroup.isNotBlank() }) {
                add(
                    "KORTOPIA_SIGN_UP must be false when a USERSGROUP decides who may use the app: " +
                        "anybody could make a user with a password",
                )
            }
        }

    private fun providerProblems(
        id: String,
        provider: ProviderProperties,
    ): List<String> =
        buildList {
            val prefix = "KORTOPIA_OIDC_${id.uppercase()}"
            if (!id.matches(PROVIDER_ID)) {
                add("The name of the provider '$id' may only have a-z and 0-9")
            }
            if (provider.clientId.isBlank()) {
                add("${prefix}_CLIENTID is missing")
            }
            if (!isSafe(provider.issuer)) {
                add("${prefix}_ISSUER must be an https address")
            }
            if (provider.asksForGroups && !provider.groupsScopeOrDefault.matches(SCOPE)) {
                add("${prefix}_GROUPSSCOPE must be one scope")
            }
            if (provider.asksForGroups && provider.groupsClaimOrDefault in CLAIMS_WITH_ANOTHER_MEANING) {
                add("${prefix}_GROUPSCLAIM is missing: the name of the claim that has the groups")
            }
        }

    /** The one without a group would be a way around the other. */
    private fun haveOneIssuerWithDifferentGroups(providers: Collection<ProviderProperties>): Boolean =
        providers
            .groupBy { it.issuer }
            .values
            .any { sameIssuer ->
                sameIssuer.any {
                    it.usersGroup != sameIssuer.first().usersGroup || it.adminsGroup != sameIssuer.first().adminsGroup
                }
            }

    private fun addressProblems(properties: KortopiaProperties): List<String> =
        buildList {
            if (properties.exchangeRatesUrl.isNotBlank() && !isSafe(properties.exchangeRatesUrl)) {
                add("KORTOPIA_EXCHANGE_RATES_URL must be an https address")
            }
            if (!isAbsolute(properties.appRedirect) || '#' in properties.appRedirect) {
                add("KORTOPIA_APP_REDIRECT must be an address")
            }
        }

    private fun isAbsolute(address: String): Boolean = runCatching { URI(address).isAbsolute }.getOrDefault(false)

    /** Plain http is only for trying things out on the same machine. */
    private fun isSafe(address: String): Boolean =
        runCatching {
            val uri = URI(address)
            val isEncrypted = uri.scheme == "https" || (uri.scheme == "http" && uri.host in THIS_MACHINE)
            uri.host != null && uri.query == null && uri.fragment == null && isEncrypted
        }.getOrDefault(false)
}

/** The problems are shown without the values. */
class UnsafeSettingsException(
    val problems: List<String>,
) : RuntimeException(
        "The server can't start with these settings:\n" + problems.joinToString("\n") { "  - $it" },
    )
