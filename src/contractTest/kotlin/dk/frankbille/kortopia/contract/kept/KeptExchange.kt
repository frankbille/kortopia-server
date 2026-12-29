package dk.frankbille.kortopia.contract.kept

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.relativeTo

/** A kept answer read again: what was asked, and what came. */
class KeptExchange(
    val name: String,
    text: String,
) {

    val request = text.lines().first()
    val status = text.lines()[2].toInt()

    /** Of the error, or of what was refused in an answer that isn't one. */
    val codes: Set<String> = CODE.findAll(text).map { it.groupValues[1] }.toSet()

    companion object {

        private val CODE = Regex(""""code": "([a-z_]+)"""")
        private val folder: Path = KeptFile.FOLDER.resolve("answers")

        fun all(): List<KeptExchange> =
            Files.walk(folder).use { files ->
                files.filter { it.extension == "txt" }
                    .sorted()
                    .map { KeptExchange(it.relativeTo(folder).toString().removeSuffix(".txt"), Files.readString(it)) }
                    .toList()
            }
    }
}
