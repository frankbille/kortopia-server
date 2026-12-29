package dk.frankbille.kortopia.server.image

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

private const val LENGTH_OF_A_CHECKSUM = 64
private const val HEXADECIMAL_DIGITS = "0123456789abcdef"
private const val LENGTH_OF_A_FOLDER_NAME = 2

/**
 * The files with the pictures, and the only code that touches them. A file is named after the checksum of its content,
 * which the server has worked out itself, so nothing that is sent in ever becomes part of a path.
 */
@Component
class ImageStore(
    properties: KortopiaProperties,
) {

    private val folder = properties.dataDir.resolve("images")

    /** Puts the file there whole or not at all, and on the disk before it is mentioned anywhere. */
    fun write(
        sha256: String,
        content: ByteArray,
    ) {
        val path = pathOf(sha256)
        if (Files.exists(path)) {
            return
        }
        Files.createDirectories(path.parent)
        val temporaryPath = Files.createTempFile(path.parent, "new-", null)
        try {
            FileChannel.open(temporaryPath, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(content)
                while (buffer.hasRemaining()) {
                    channel.write(buffer)
                }
                channel.force(true)
            }
            Files.move(temporaryPath, path, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporaryPath)
        }
    }

    /** A backup can have been restored without its pictures, so a row isn't proof that the file is there. */
    fun exists(sha256: String): Boolean = Files.exists(pathOf(sha256))

    fun open(sha256: String): InputStream? =
        try {
            Files.newInputStream(pathOf(sha256))
        } catch (_: NoSuchFileException) {
            null
        }

    fun delete(sha256: String) {
        Files.deleteIfExists(pathOf(sha256))
    }

    private fun pathOf(sha256: String): Path {
        require(sha256.length == LENGTH_OF_A_CHECKSUM && sha256.all { it in HEXADECIMAL_DIGITS })
        return folder.resolve(sha256.take(LENGTH_OF_A_FOLDER_NAME)).resolve(sha256)
    }
}
