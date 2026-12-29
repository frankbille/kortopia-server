package dk.frankbille.kortopia.contract.kept

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.relativeTo

@DisabledIfSystemProperty(named = "contract.write", matches = "true", disabledReason = "The files are being written")
class KeptFilesTest {

    /** A file that nothing is compared with looks as if it held something still. */
    @Test
    fun `every kept file is used by a test`() {
        val tests = files(Path.of("src", "contractTest", "kotlin"), "kt")
            .joinToString("\n", transform = Files::readString)

        val unused = files(KeptFile.FOLDER, "txt")
            .map { it.relativeTo(KeptFile.FOLDER).toString().removeSuffix(".txt").removePrefix("answers/") }
            .filterNot { "\"$it\"" in tests }

        assertThat(unused).isEmpty()
    }

    private fun files(
        folder: Path,
        extension: String,
    ): List<Path> =
        Files.walk(folder).use { files ->
            files.filter { it.extension == extension }.sorted().toList()
        }
}
