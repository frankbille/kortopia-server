package dk.frankbille.kortopia.contract.server

import org.assertj.core.api.Assertions.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * An image from the registry. Its program is copied out and started directly, as the one from the checkout is: so both can reach a pretend
 * provider on this machine, which the server only accepts at the address 127.0.0.1.
 */
class PublishedImage(
    private val name: String,
) {

    fun program(): ServerProgram {
        val folder = Path.of("build", "contract-tests", "images", checksum(name)).toAbsolutePath()
        // An image without a checksum in its name can be another one tomorrow, so it is copied each time.
        if ("@sha256:" !in name || !Files.exists(folder.resolve("app/server.jar"))) {
            copyTo(folder)
        }
        return ServerProgram(folder.resolve("app/server.jar"))
    }

    private fun copyTo(folder: Path) {
        folder.toFile().deleteRecursively()
        Files.createDirectories(folder.parent)
        val unfinished = Files.createTempDirectory(folder.parent, "unfinished")
        val container = "kortopia-contract-${ProcessHandle.current().pid()}-${checksum(name)}"
        docker("create", "--name", container, name)
        try {
            docker("cp", "$container:/app", unfinished.resolve("app").toString())
        } finally {
            docker("rm", container)
        }
        Files.move(unfinished, folder)
    }

    private fun docker(vararg arguments: String) {
        val process = ProcessBuilder("docker", *arguments)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertThat(process.waitFor())
            .describedAs("docker ${arguments.joinToString(" ")}: $output")
            .isZero()
    }

    private fun checksum(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .toHexString()
            .take(16)
}
