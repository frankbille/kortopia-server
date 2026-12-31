package dk.frankbille.kortopia.server.settings

import org.springframework.boot.context.properties.ConfigurationProperties
import java.nio.file.Path

/**
 * Everything that can be set, as `kortopia.data-dir` or `KORTOPIA_DATA_DIR`. Explained in README.md. Empty is the same
 * as not set.
 */
@ConfigurationProperties("kortopia")
data class KortopiaProperties(
    val dataDir: Path = Path.of("data"),
    val db: DatabaseProperties = DatabaseProperties(),
    val admin: FirstAdministratorProperties = FirstAdministratorProperties(),
    /** Where the server is seen from outside. Only needed for signing in with a provider. */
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
    /** Another address than the European Central Bank's is for trying things out. */
    val exchangeRatesUrl: String = "",
    val sessionDays: Long = 180,
    /** Where a provider's group decides who may use the app: how long until somebody has to sign in there again. */
    val groupDays: Long = 30,
    /** Take what came of scans from the app? */
    val scanResults: Boolean = true,
    /** How long after it was made a scan is deleted. */
    val scanDays: Long = 365,
    /** The most scans that a user can have, and as many replays of them. The oldest go first. */
    val scansPerUser: Long = 10_000,
    val oidc: Map<String, ProviderProperties> = emptyMap(),
) {

    /** Those that are filled in, by the name they have in the settings. */
    val providers: Map<String, ProviderProperties>
        get() = oidc.filterValues { it.issuer.isNotBlank() }

    /** Those with a group for administrators. Without any, there is no backoffice. */
    val backofficeProviders: Map<String, ProviderProperties>
        get() = providers.filterValues { it.adminsGroup.isNotBlank() }

    /** Only http on the same machine, to try things out, is without https. */
    val isHttps: Boolean
        get() = publicUrl.startsWith("https:")
}
