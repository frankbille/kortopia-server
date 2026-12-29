package dk.frankbille.kortopia.server.catalog.images

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.stereotype.Component
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * The files with the pictures, and the only code that touches them. A file is named after the checksum of its content, which the server
 * has worked out itself, so nothing that is sent in ever becomes part of a path.
 */
@Component
internal class ImageStore(settings: KortopiaProperties) {
    private val folder = settings.dataDir.resolve("images")

    /** Puts the file there whole or not at all, and on the disk before it is mentioned anywhere. */
    fun write(sha256: String, content: ByteArray) {
        val path = path(sha256)
        if (Files.exists(path)) return
        Files.createDirectories(path.parent)
        val temporary = Files.createTempFile(path.parent, "new-", null)
        try {
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(content)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    /** A backup can have been restored without its pictures, so a row isn't proof that the file is there. */
    fun exists(sha256: String): Boolean = Files.exists(path(sha256))

    fun open(sha256: String): InputStream? = try {
        Files.newInputStream(path(sha256))
    } catch (e: NoSuchFileException) {
        null
    }

    fun delete(sha256: String) {
        Files.deleteIfExists(path(sha256))
    }

    private fun path(sha256: String): Path {
        require(sha256.length == 64 && sha256.all { it in "0123456789abcdef" })
        return folder.resolve(sha256.take(2)).resolve(sha256)
    }
}
