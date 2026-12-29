package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** The list of users, on a server where only these are. */
class UserListAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `users come by name whatever the letter case`() {
        val administrator = server.administrator()
        for (username in listOf("solveig", "Asta", "Øjvind", "bente", "Tyra")) {
            administrator.post("/admin/users", mapOf("username" to username)).expect(201)
        }

        kept.compare("administration/users", administrator.get("/admin/users"))
    }
}
