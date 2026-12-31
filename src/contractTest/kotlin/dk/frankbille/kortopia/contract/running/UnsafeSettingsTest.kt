package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.server.ServerProcess
import dk.frankbille.kortopia.contract.server.ServerProgram
import dk.frankbille.kortopia.contract.server.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** Settings that the server refuses to start with, and what it says then. */
class UnsafeSettingsTest {

    private val database = TestDatabase()

    @AfterAll
    fun stop() {
        database.close()
    }

    @Test
    fun `all that is wrong is said at once`() {
        val tooLongName = "A".repeat(31)
        val environment = mapOf(
            "KORTOPIA_DB_URL" to "jdbc:mysql://127.0.0.1:1/moss?password=in-the-address",
            "KORTOPIA_DB_USER" to "",
            "KORTOPIA_DB_PASSWORD" to "too-short",
            "KORTOPIA_SESSION_DAYS" to "0",
            "KORTOPIA_GROUP_DAYS" to "3651",
            "KORTOPIA_SCAN_DAYS" to "0",
            "KORTOPIA_SCANS_PER_USER" to "100001",
            "KORTOPIA_SIGN_UP" to "true",
            "KORTOPIA_EXCHANGE_RATES_URL" to "http://rates.example.org/rates.xml",
            "KORTOPIA_APP_REDIRECT" to "not an address",
            "KORTOPIA_OIDC_${tooLongName}_ISSUER" to "http://provider.example.org",
            "KORTOPIA_OIDC_${tooLongName}_USERSGROUP" to "moss-friends",
            "KORTOPIA_OIDC_${tooLongName}_GROUPSSCOPE" to "two words",
            "KORTOPIA_OIDC_${tooLongName}_GROUPSCLAIM" to "email",
            "KORTOPIA_OIDC_OTHER_ISSUER" to "http://provider.example.org",
            "KORTOPIA_OIDC_OTHER_CLIENTID" to "moss",
        )

        val said = refusal(environment)

        assertThat(said).doesNotContain("in-the-address", "too-short")
        KeptFile("running/unsafe-settings").compare(said)
    }

    @Test
    fun `a server without users needs a first administrator`() {
        val said = refusal(working())

        KeptFile("running/unsafe-no-administrator").compare(said)
    }

    @Test
    fun `the first administrator needs a safe password`() {
        val administrator = mapOf(
            "KORTOPIA_ADMIN_USERNAME" to "keeper",
            "KORTOPIA_ADMIN_PASSWORD" to "elevenchars",
        )

        val said = refusal(working() + administrator)

        assertThat(said).doesNotContain("elevenchars")
        KeptFile("running/unsafe-administrator").compare(said)
    }

    private fun working(): Map<String, String> =
        mapOf(
            "KORTOPIA_DB_URL" to database.url,
            "KORTOPIA_DB_USER" to database.user,
            "KORTOPIA_DB_PASSWORD" to database.password,
            "KORTOPIA_EXCHANGE_RATES" to "false",
        )

    /** Starts the server, which has to end with 1, and gives what it says about the settings. */
    private fun refusal(environment: Map<String, String>): String {
        val process = ServerProcess(ServerProgram.underTest, environment)
        val exitCode = process.exitCode()
        val output = process.output()

        assertThat(exitCode).describedAs(output).isEqualTo(1)
        assertThat(output).contains(BEGINNING)
        val lines = (BEGINNING + output.substringAfterLast(BEGINNING)).trimEnd().lines()
        // The last time it is said is the report for a person. Which of the problems comes first doesn't matter.
        val problems = lines.filter { it.startsWith("  - ") }
            .map { it.replace(" (leave it out to use SQLite)", "") }
            .sorted()
        val rest = lines.filterNot { it.startsWith("  - ") }
        return (rest.take(1) + problems + rest.drop(1)).joinToString("\n")
    }

    private companion object {

        const val BEGINNING = "The server can't start with these settings:"
    }
}
