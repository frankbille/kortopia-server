package dk.frankbille.kortopia.server

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.junit.jupiter.api.extension.ExtendWith
import java.nio.file.Files

/** The server refuses to start rather than run unsafely. */
@ExtendWith(OutputCaptureExtension::class)
class SettingsTest {
    private val good = Settings.Db("jdbc:postgresql://db/kortopia", "kortopia", "f3a9c17be2d84460")

    private fun problems(settings: Settings): List<String> = try {
        settings.check()
        emptyList()
    } catch (error: UnsafeSettings) {
        error.problems
    }

    @Test
    fun `starts with what is needed and nothing more`() {
        assertThat(problems(Settings())).isEmpty()
        assertThat(problems(Settings(db = good))).isEmpty()
    }

    @Test
    fun `refuses an unsafe database password, and doesn't repeat it`() {
        for (password in listOf("", "postgres", "kortopia", "changeme1234", "password1234", "short")) {
            val found = problems(Settings(db = good.copy(password = password)))
            assertThat(found).describedAs(password).hasSize(1)
            if (password.length > 5 && password != "kortopia" && password != "postgres") assertThat(found.single()).doesNotContain(password)
        }
        assertThat(problems(Settings(db = good.copy(url = "jdbc:postgresql://db/kortopia?password=x")))).hasSize(1)
        assertThat(problems(Settings(db = good.copy(url = "jdbc:mysql://db/kortopia")))).hasSize(1)
    }

    @Test
    fun `a provider needs https and an id`() {
        val provider = Settings.Provider("Home", "https://id.example.org", "app", "")
        assertThat(problems(Settings(publicUrl = "https://cards.example.org", oidc = mapOf("home" to provider)))).isEmpty()
        assertThat(problems(Settings(publicUrl = "http://cards.example.org", oidc = mapOf("home" to provider)))).hasSize(1)
        assertThat(problems(Settings(oidc = mapOf("home" to provider)))).hasSize(1)
        assertThat(problems(Settings(publicUrl = "https://cards.example.org", oidc = mapOf("home" to provider.copy(issuer = "http://id.example.org", clientId = ""))))).hasSize(2)
        assertThat(problems(Settings(oidc = mapOf("home" to Settings.Provider())))).describedAs("empty is not set").isEmpty()
    }

    @Test
    fun `groups need names that can work`() {
        fun with(vararg providers: Settings.Provider) =
            problems(Settings(publicUrl = "https://cards.example.org", oidc = providers.withIndex().associate { "p${it.index}" to it.value }))
        val provider = Settings.Provider("Home", "https://id.example.org", "app", "", usersGroup = "users", adminsGroup = "admins")
        assertThat(with(provider)).isEmpty()
        assertThat(provider.scopeOfGroups to provider.claimOfGroups).isEqualTo("groups" to "groups")
        assertThat(provider.copy(groupsScope = "client_groups").claimOfGroups).isEqualTo("client_groups")
        assertThat(with(provider.copy(groupsScope = "two scopes"))).hasSize(1)
        assertThat(with(provider.copy(groupsScope = "openid"))).describedAs("the claim has to have a name").hasSize(1)
        assertThat(with(provider.copy(groupsScope = "openid", groupsClaim = "roles"))).isEmpty()
        assertThat(with(provider, provider.copy(clientId = "another", usersGroup = ""))).describedAs("a way around the group").hasSize(1)
        assertThat(with(provider, provider.copy(clientId = "another", adminsGroup = "others"))).hasSize(1)
        assertThat(problems(Settings(publicUrl = "https://cards.example.org", signUp = true, oidc = mapOf("home" to provider)))).describedAs("another way around it").hasSize(1)
        assertThat(problems(Settings(groupDays = 0))).hasSize(1)
    }

    @Test
    fun `exchange rates are fetched unless turned off, and from an https address`() {
        assertThat(Settings().exchangeRates).isTrue()
        for (url in listOf("", "https://rates.example.org/daily.xml", "http://localhost:8000/daily.xml", "http://127.0.0.1:8000/daily.xml")) {
            assertThat(problems(Settings(exchangeRatesUrl = url))).describedAs(url).isEmpty()
        }
        for (url in listOf("http://rates.example.org/daily.xml", "ftp://rates.example.org/daily.xml", "file:///etc/hosts", "rates.example.org", "not an address")) {
            assertThat(problems(Settings(exchangeRatesUrl = url))).describedAs(url).singleElement().asString().contains("KORTOPIA_EXCHANGE_RATES_URL")
        }
    }

    private fun start(vararg settings: String) = SpringApplicationBuilder(Application::class.java)
        .run("--server.port=0", "--kortopia.data-dir=${Files.createTempDirectory("kortopia-test")}", *settings).close()

    @Test
    fun `needs a first administrator with a safe password, and says so without a stack trace`(output: CapturedOutput) {
        assertThatThrownBy { start() }.hasStackTraceContaining("KORTOPIA_ADMIN_USERNAME")
        assertThatThrownBy { start("--kortopia.admin.username=keeper", "--kortopia.admin.password=changeme1234") }.hasStackTraceContaining("first administrator can't be made")
        assertThatThrownBy { start("--kortopia.admin.username=keeper", "--kortopia.admin.password=teapots 77") }.hasStackTraceContaining("at least 12")
        start("--kortopia.admin.username=keeper", "--kortopia.admin.password=seven green teapots")
        assertThat(output.all).contains("APPLICATION FAILED TO START").contains("KORTOPIA_ADMIN_USERNAME")
            .doesNotContain("seven green teapots").doesNotContain("changeme1234").doesNotContain("Using generated security password").doesNotContain("at dk.frankbille")
    }
}
