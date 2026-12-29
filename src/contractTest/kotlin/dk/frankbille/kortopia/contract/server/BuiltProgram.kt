package dk.frankbille.kortopia.contract.server

import org.assertj.core.api.Assertions.assertThat
import java.nio.file.Files
import java.nio.file.Path

/** The jar file that was just built from the checkout. */
class BuiltProgram(
    private val jar: Path,
) {

    /** Unpacked in the same way as in the `Dockerfile`. It also starts faster than from the one file. */
    fun unpacked(): ServerProgram {
        val folder = Files.createTempDirectory("kortopia-contract-program")
        val process = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Djarmode=tools",
            "-jar",
            jar.toString(),
            "extract",
            "--destination",
            folder.toString(),
            "--force",
            "--application-filename",
            "server.jar",
        )
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertThat(process.waitFor()).describedAs(output).isZero()
        Runtime.getRuntime().addShutdownHook(Thread { folder.toFile().deleteRecursively() })
        return ServerProgram(folder.resolve("server.jar"))
    }
}
