package dk.frankbille.kortopia.contract.server

import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

/** The server, running as a program of its own. All it is told is in [environment], as when it runs in a container. */
class ServerProcess(
    program: ServerProgram,
    environment: Map<String, String>,
) {

    val port = freePort()
    private val folder: Path = Files.createTempDirectory("kortopia-contract")
    private val log: Path = folder.resolve("log.txt")

    /** Where it puts what it receives until it is done with it. */
    val temporaryFiles: Path = Files.createDirectory(folder.resolve("temporary"))

    private val process: Process = ProcessBuilder(command(program))
        .directory(folder.toFile())
        .redirectErrorStream(true)
        .redirectOutput(log.toFile())
        .apply {
            // Nothing from the machine the tests run on may matter. These are as in the image.
            environment().clear()
            environment()["LANG"] = "en_US.UTF-8"
            environment()["LC_ALL"] = "en_US.UTF-8"
            environment()["TZ"] = "UTC"
            environment()["SERVER_PORT"] = port.toString()
            environment().putAll(environment)
        }
        .start()

    init {
        // When all tests are done, or stopped.
        Runtime.getRuntime().addShutdownHook(
            Thread {
                process.destroyForcibly().waitFor()
                folder.toFile().deleteRecursively()
            },
        )
    }

    val isRunning: Boolean
        get() = process.isAlive

    /** Does the address that Docker asks say that it is well? */
    fun isReady(): Boolean {
        val health = URI("http://127.0.0.1:$port/actuator/health").toURL().openConnection() as HttpURLConnection
        return runCatching { health.responseCode }.getOrNull() == 200
    }

    /** The files in [temporaryFiles] now. The server may remove one while they are listed: `File` puts up with it. */
    fun temporaryFileNames(): List<String> =
        temporaryFiles.toFile()
            .walk()
            .filter { it.isFile }
            .map { it.name }
            .toList()

    /** All it has written so far. */
    fun output(): String =
        Files.readString(log)

    /** Asks it to stop, as `docker stop` does, and gives what it ends with. */
    fun stop(): Int {
        process.destroy()
        return exitCode()
    }

    /** Waits until it stops by itself. */
    fun exitCode(): Int {
        if (!process.waitFor(STOPS_WITHIN.toSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("The server didn't stop within $STOPS_WITHIN:\n${output()}")
        }
        return process.exitValue()
    }

    private fun command(program: ServerProgram): List<String> =
        listOf(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            // The memory it has in the image.
            "-Xmx256m",
            "-XX:+UseSerialGC",
            "-XX:+ExitOnOutOfMemoryError",
            "--enable-native-access=ALL-UNNAMED",
            // Quick to start rather than fast in the long run.
            "-XX:TieredStopAtLevel=1",
            "-Djava.io.tmpdir=$temporaryFiles",
        ) + program.options + listOf("-jar", program.jar.toString())

    private fun freePort(): Int =
        ServerSocket(0).use { it.localPort }

    private companion object {

        /** Far longer than it takes, for when the machine has much else to do. */
        val STOPS_WITHIN: Duration = Duration.ofMinutes(3)
    }
}
