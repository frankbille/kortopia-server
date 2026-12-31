package dk.frankbille.kortopia.server.settings

import dk.frankbille.kortopia.server.Application
import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.nio.file.Files

/** The server refuses to start rather than run unsafely. */
@ExtendWith(OutputCaptureExtension::class)
class SettingsRulesTest {

    private val good = DatabaseProperties("jdbc:postgresql://db/kortopia", "kortopia", "f3a9c17be2d84460")

    private fun findProblems(settings: KortopiaProperties): List<String> =
        try {
            SettingsRules.check(settings)
            emptyList()
        } catch (error: UnsafeSettingsException) {
            error.problems
        }

    @Test
    fun `starts with what is needed and nothing more`() {
        assertThat(findProblems(KortopiaProperties(db = good))).isEmpty()
    }

    @Test
    fun `needs a database, and says so without a stack trace`(output: CapturedOutput) {
        assertThat(findProblems(KortopiaProperties()))
            .singleElement()
            .asString()
            .contains("KORTOPIA_DB_URL is missing")
        assertThatThrownBy {
            startServer(
                "--kortopia.admin.username=keeper",
                "--kortopia.admin.password=seven green teapots",
                database = emptyArray(),
            )
        }.hasStackTraceContaining("KORTOPIA_DB_URL is missing")
        assertThat(output.all)
            .contains("APPLICATION FAILED TO START")
            .contains("KORTOPIA_DB_URL is missing")
            .contains("README.md")
            .doesNotContain("seven green teapots")
            .doesNotContain("at dk.frankbille")
            .doesNotContain("at org.")
    }

    @Test
    fun `refuses an unsafe database password, and doesn't repeat it`() {
        for (password in listOf("", "postgres", "kortopia", "changeme1234", "password1234", "short")) {
            val found = findProblems(KortopiaProperties(db = good.copy(password = password)))
            assertThat(found).describedAs(password).hasSize(1)
            if (password.length > 5 && password != "kortopia" && password != "postgres") {
                assertThat(found.single()).doesNotContain(password)
            }
        }
        assertThat(findProblems(KortopiaProperties(db = good.copy(url = "jdbc:postgresql://db/kortopia?password=x"))))
            .hasSize(1)
        assertThat(findProblems(KortopiaProperties(db = good.copy(url = "jdbc:mysql://db/kortopia")))).hasSize(1)
    }

    @Test
    fun `a provider needs https and an id`() {
        val provider = ProviderProperties("Home", "https://id.example.org", "app", "")
        val overHttps =
            findProblems(
                KortopiaProperties(
                    db = good,
                    publicUrl = "https://cards.example.org",
                    oidc = mapOf("home" to provider),
                ),
            )
        assertThat(overHttps).isEmpty()
        val overHttp =
            findProblems(
                KortopiaProperties(db = good, publicUrl = "http://cards.example.org", oidc = mapOf("home" to provider)),
            )
        assertThat(overHttp).hasSize(1)
        assertThat(findProblems(KortopiaProperties(db = good, oidc = mapOf("home" to provider)))).hasSize(1)
        val badProvider =
            findProblems(
                KortopiaProperties(
                    db = good,
                    publicUrl = "https://cards.example.org",
                    oidc = mapOf("home" to provider.copy(issuer = "http://id.example.org", clientId = "")),
                ),
            )
        assertThat(badProvider).hasSize(2)
        assertThat(findProblems(KortopiaProperties(db = good, oidc = mapOf("home" to ProviderProperties()))))
            .describedAs("empty is not set")
            .isEmpty()
    }

    @Test
    fun `groups need names that can work`() {
        fun findProblemsWith(vararg providers: ProviderProperties) =
            findProblems(
                KortopiaProperties(
                    db = good,
                    publicUrl = "https://cards.example.org",
                    oidc =
                        providers.withIndex().associate { "p${it.index}" to it.value },
                ),
            )
        val provider =
            ProviderProperties(
                "Home",
                "https://id.example.org",
                "app",
                "",
                usersGroup = "users",
                adminsGroup = "admins",
            )

        assertThat(findProblemsWith(provider)).isEmpty()
        assertThat(provider.groupsScopeOrDefault to provider.groupsClaimOrDefault).isEqualTo("groups" to "groups")
        assertThat(provider.copy(groupsScope = "client_groups").groupsClaimOrDefault).isEqualTo("client_groups")
        assertThat(findProblemsWith(provider.copy(groupsScope = "two scopes"))).hasSize(1)
        assertThat(findProblemsWith(provider.copy(groupsScope = "openid")))
            .describedAs("the claim has to have a name")
            .hasSize(1)
        assertThat(findProblemsWith(provider.copy(groupsScope = "openid", groupsClaim = "roles"))).isEmpty()
        assertThat(findProblemsWith(provider, provider.copy(clientId = "another", usersGroup = "")))
            .describedAs("a way around the group")
            .hasSize(1)
        assertThat(findProblemsWith(provider, provider.copy(clientId = "another", adminsGroup = "others"))).hasSize(1)
        val withSignUp =
            findProblems(
                KortopiaProperties(
                    db = good,
                    publicUrl = "https://cards.example.org",
                    signUp = true,
                    oidc = mapOf("home" to provider),
                ),
            )
        assertThat(withSignUp).describedAs("another way around it").hasSize(1)
        assertThat(findProblems(KortopiaProperties(db = good, groupDays = 0))).hasSize(1)
    }

    @Test
    fun `scans are kept a number of days, and a number of them`() {
        for (days in listOf(0L, 3651L)) {
            assertThat(findProblems(KortopiaProperties(db = good, scanDays = days)))
                .singleElement()
                .asString()
                .contains("KORTOPIA_SCAN_DAYS")
        }
        for (most in listOf(0L, 100_001L)) {
            assertThat(findProblems(KortopiaProperties(db = good, scansPerUser = most)))
                .singleElement()
                .asString()
                .contains("KORTOPIA_SCANS_PER_USER")
        }
        assertThat(findProblems(KortopiaProperties(db = good, scanDays = 3650, scansPerUser = 100_000))).isEmpty()
        assertThat(findProblems(KortopiaProperties(db = good, scanDays = 1, scansPerUser = 1))).isEmpty()
    }

    @Test
    fun `exchange rates are fetched unless turned off, and from an https address`() {
        assertThat(KortopiaProperties().exchangeRates).isTrue()

        for (url in listOf(
            "",
            "https://rates.example.org/daily.xml",
            "http://localhost:8000/daily.xml",
            "http://127.0.0.1:8000/daily.xml",
        )) {
            assertThat(findProblems(KortopiaProperties(db = good, exchangeRatesUrl = url)))
                .describedAs(url)
                .isEmpty()
        }
        for (url in listOf(
            "http://rates.example.org/daily.xml",
            "ftp://rates.example.org/daily.xml",
            "file:///etc/hosts",
            "rates.example.org",
            "not an address",
        )) {
            assertThat(findProblems(KortopiaProperties(db = good, exchangeRatesUrl = url)))
                .describedAs(url)
                .singleElement()
                .asString()
                .contains("KORTOPIA_EXCHANGE_RATES_URL")
        }
    }

    private fun startServer(
        vararg settings: String,
        database: Array<String> = Server.newDatabase(),
    ) = SpringApplicationBuilder(Application::class.java)
        .run(
            "--server.port=0",
            "--kortopia.data-dir=${Files.createTempDirectory("kortopia-test")}",
            *database,
            *settings,
        ).close()

    @Test
    fun `needs a first administrator with a safe password, and says so without a stack trace`(output: CapturedOutput) {
        assertThatThrownBy { startServer() }.hasStackTraceContaining("KORTOPIA_ADMIN_USERNAME")
        assertThatThrownBy {
            startServer("--kortopia.admin.username=keeper", "--kortopia.admin.password=changeme1234")
        }.hasStackTraceContaining("first administrator can't be made")
        assertThatThrownBy {
            startServer("--kortopia.admin.username=keeper", "--kortopia.admin.password=teapots 77")
        }.hasStackTraceContaining("at least 12")

        startServer("--kortopia.admin.username=keeper", "--kortopia.admin.password=seven green teapots")
        assertThat(output.all)
            .contains("APPLICATION FAILED TO START")
            .contains("KORTOPIA_ADMIN_USERNAME")
            .doesNotContain("seven green teapots")
            .doesNotContain("changeme1234")
            .doesNotContain("Using generated security password")
            .doesNotContain("at dk.frankbille")
    }
}
