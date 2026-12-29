package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.core.io.ClassPathResource

private const val LENGTH_OF_VERSION = 12

/**
 * Our own style, the only file the pages use. The checksum in its address makes the browser fetch it again when it is
 * another.
 */
object Style {

    val content: ByteArray =
        ClassPathResource("backoffice/style.css")
            .inputStream
            .use { it.readBytes() }
    val version =
        Keys
            .hash(String(content))
            .take(LENGTH_OF_VERSION)
    val address = "$BACKOFFICE/style.css?v=$version"
}
