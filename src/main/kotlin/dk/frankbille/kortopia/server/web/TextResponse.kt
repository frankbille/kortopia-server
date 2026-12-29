package dk.frankbille.kortopia.server.web

import jakarta.servlet.http.HttpServletResponse
import java.io.Writer

/** Writes an answer while it is made, so that a big one is never whole in memory. */
fun HttpServletResponse.writeText(
    mediaType: String,
    write: (Writer) -> Unit,
) {
    status = HttpServletResponse.SC_OK
    contentType = mediaType
    characterEncoding = Charsets.UTF_8.name()
    val writer = outputStream.writer(Charsets.UTF_8).buffered()
    write(writer)
    writer.flush()
}

/** JSON with an object on each line. */
fun HttpServletResponse.writeLines(lines: Sequence<String>) =
    writeText("application/x-ndjson") { writer ->
        for (line in lines) {
            writer.write(line)
            writer.write("\n")
        }
    }
