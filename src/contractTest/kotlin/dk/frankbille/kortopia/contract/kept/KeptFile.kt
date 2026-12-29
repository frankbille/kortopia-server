package dk.frankbille.kortopia.contract.kept

import org.opentest4j.AssertionFailedError
import java.nio.file.Files
import java.nio.file.Path

/**
 * A text in `src/contractTest/kept` that what the server does has to be equal to. `./gradlew writeKeptAnswers` writes
 * all of them again instead of comparing, and what it changes is then a change to the contract.
 *
 * @param name the path of the file, without `.txt`. Write it out in the test: [KeptFilesTest] looks for it there
 */
class KeptFile(
    private val name: String,
) {

    private val path = FOLDER.resolve("$name.txt")

    fun compare(actual: String) {
        val text = actual.trimEnd() + "\n"
        if (System.getProperty("contract.write") == "true") {
            Files.createDirectories(path.parent)
            Files.writeString(path, text)
            return
        }
        if (!Files.exists(path)) {
            throw AssertionFailedError("There is no $path to compare with. $HOW_TO_WRITE", "", text)
        }
        val kept = Files.readString(path)
        if (text != kept) {
            throw AssertionFailedError(
                "The server doesn't do what $path says.\n${difference(kept, text)}\n$HOW_TO_WRITE",
                kept,
                text,
            )
        }
    }

    /** From the first line that is another to the last. */
    private fun difference(
        kept: String,
        actual: String,
    ): String {
        val before = kept.lines()
        val now = actual.lines()
        val same = before.zip(now).takeWhile { (a, b) -> a == b }.size
        val sameAtTheEnd = before.drop(same).reversed()
            .zip(now.drop(same).reversed())
            .takeWhile { (a, b) -> a == b }
            .size
        val wanted = before.subList(same, before.size - sameAtTheEnd).map { "- $it" }
        val got = now.subList(same, now.size - sameAtTheEnd).map { "+ $it" }
        return "From line ${same + 1}, what is kept (-) and what came (+):\n" +
            (wanted.take(MOST_LINES) + got.take(MOST_LINES)).joinToString("\n")
    }

    companion object {

        val FOLDER: Path = Path.of("src", "contractTest", "kept")

        private const val MOST_LINES = 40
        private const val HOW_TO_WRITE =
            "Is the change meant? Then write the kept files again with ./gradlew writeKeptAnswers, " +
                "and explain it in the pull request."
    }
}
