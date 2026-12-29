package dk.frankbille.kortopia.contract.running

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** A setting that is new in README.md needs a test here that says what it does. */
class SettingsAreTestedTest {

    @Test
    fun `every setting in README is in the sources of the contract tests`() {
        val sources = Files.walk(Path.of("src", "contractTest", "kotlin")).use { paths ->
            paths.filter(Files::isRegularFile).toList().joinToString("\n", transform = Files::readString)
        }

        val missing = settings().filterNot { Regex("$it(?![A-Z_])").containsMatchIn(sources) }

        assertThat(settings()).contains("KORTOPIA_DATA_DIR", "KORTOPIA_OIDC_MAIN_CLIENTSECRET")
        assertThat(missing).isEmpty()
    }

    /** The first column of the table. `..._NAME` there is short for the name before it with another last word. */
    private fun settings(): List<String> {
        val names = mutableListOf<String>()
        val rows = Files.readString(Path.of("README.md"))
            .substringAfter("## Settings")
            .substringBefore("For more providers")
            .lines()
            .filter { it.startsWith("| `") }
        for (row in rows) {
            for (name in Regex("`([^`]+)`").findAll(row.split('|')[1]).map { it.groupValues[1] }) {
                names += if (name.startsWith("...")) names.last().substringBeforeLast('_') + name.drop(3) else name
            }
        }
        // These two are only for the compose files.
        return names.filter { it.startsWith("KORTOPIA_") } - setOf("KORTOPIA_VERSION", "KORTOPIA_PORT")
    }
}
