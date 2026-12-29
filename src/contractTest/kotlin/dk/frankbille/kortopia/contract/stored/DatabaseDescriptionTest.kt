package dk.frankbille.kortopia.contract.stored

import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.Test

/** The tables, as they are when a server has started with an empty database. */
class DatabaseDescriptionTest {

    /**
     * Each migration is held by its checksum. One that is new makes this fail as well, so that it is written down here,
     * and is held from then on.
     */
    @Test
    fun `the database has the tables it had, made by the same migrations`() {
        TestServer().use { server ->
            KeptFile("database").compare(DatabaseDescription(server.database).text())
        }
    }
}
