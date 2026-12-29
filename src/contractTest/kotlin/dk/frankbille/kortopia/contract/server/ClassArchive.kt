package dk.frankbille.kortopia.contract.server

import dk.frankbille.kortopia.contract.world.MossHollow
import java.nio.file.Files

/**
 * Java can save the classes it has read, and begin with them the next time. The tests start a great many servers, and
 * each takes a tenth of the work in this way. It changes nothing in what the server does.
 */
object ClassArchive {

    /** Starts the program once to make the archive, and gives the program that uses it. */
    fun of(program: ServerProgram): ServerProgram {
        val folder = Files.createTempDirectory("kortopia-contract-classes")
        Runtime.getRuntime().addShutdownHook(Thread { folder.toFile().deleteRecursively() })
        val archive = folder.resolve("classes.jsa")
        TestServer(ServerProgram(program.jar, listOf("-XX:ArchiveClassesAtExit=$archive"))).use { server ->
            val deliverer = server.newDeliverer()
            MossHollow.deliverCards(deliverer)
            MossHollow.deliverPrices(deliverer)
            server.administrator().get("/changes/cards").expect(200)
        }
        return ServerProgram(program.jar, listOf("-XX:SharedArchiveFile=$archive"))
    }
}
