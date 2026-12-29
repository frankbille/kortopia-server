package dk.frankbille.kortopia.contract.server

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * These tests have to go on working when all of the server's code is another. The build gives them nothing of
 * `src/main`, and this fails if it ever does.
 */
class KnowsNothingOfTheServerTest {

    @Test
    fun `nothing of the server can be reached from the tests`() {
        val folder = Path.of("src", "main", "kotlin")
        val files = Files.walk(folder).use { files ->
            files.map { folder.relativize(it).toString() }
                .filter { it.endsWith(".kt") }
                .toList()
        }
        val classes = files.map { it.removeSuffix(".kt") }.flatMap { listOf("$it.class", "${it}Kt.class") }

        val found = (classes + listOf("application.yaml", "application.yml", "db/migration"))
            .filter { javaClass.classLoader.getResource(it) != null }

        assertThat(files).isNotEmpty()
        assertThat(found).isEmpty()
    }
}
