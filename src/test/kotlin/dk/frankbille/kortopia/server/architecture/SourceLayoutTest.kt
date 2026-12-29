package dk.frankbille.kortopia.server.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.File

/** What ktlint has no rule for. The rest is checked by `./gradlew ktlintCheck`, and `ktlintFormat` puts it right. */
class SourceLayoutTest {

    @Test
    fun `a class begins with an empty line`() {
        assertThat(finishedFiles.flatMap(::classesWithoutAnEmptyLine))
            .describedAs("Put an empty line after the line where the class begins. See SyncKeyService.kt")
            .isEmpty()
    }

    private fun classesWithoutAnEmptyLine(file: File): List<String> {
        val lines = file.readLines()
        return lines.indices
            .filter { isStartOfClass(lines, it) }
            .filter { lines[it + 1].isNotBlank() && lines[it + 1].trim() != "}" }
            .map { "${file.path}:${it + 1}" }
    }

    /** The line with the "{", which can be some lines after the one with the name. */
    private fun isStartOfClass(
        lines: List<String>,
        index: Int,
    ): Boolean {
        val line = lines[index]
        if (!line.endsWith("{")) {
            return false
        }
        val indent = line.takeWhile { it == ' ' }
        val declaration =
            if (line.trim().startsWith(")")) {
                lines
                    .subList(0, index)
                    .last { it.startsWith(indent) && it.trimEnd().endsWith("(") && !it.startsWith("$indent ") }
            } else {
                line
            }
        return DECLARATION.containsMatchIn(declaration)
    }

    private companion object {

        val DECLARATION = Regex("""^\s*(?!enum )([a-z]+ )*(class|interface|object)\b""")

        /** Not rewritten yet. This list only gets shorter. */
        val UNFINISHED =
            Regex(
                "server/(Housekeeping|backoffice/(" +
                    "CardPages|CardPrices|Catalog|DeliveryPages|Missing|MissingPages|OverviewPage|" +
                    "PriceChanges|PricePages|PriceTotals|ServerStatus|SignInPages" +
                    ")\\.kt|catalog/|database/Database.kt|portfolio/[A-Za-z]+\\.kt|web/Legacy)",
            )

        val finishedFiles =
            File("src/main/kotlin")
                .walk()
                .filter { it.extension == "kt" && !UNFINISHED.containsMatchIn(it.path) }
                .toList()
    }
}
