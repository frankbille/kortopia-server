package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** The server keeps an administrator, and one with a password. */
class LastAdministratorAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `the only administrator stays one`() {
        val keeper = server.administrator()

        val answer = keeper.patch("/admin/users/${id(keeper)}", mapOf("administrator" to false))

        kept.compare("administration/last-administrator", answer)
    }

    @Test
    fun `the only one with a password stays`() {
        val keeperId = id(server.administrator())
        val other = server.newUser("sif", administrator = true)
        server.database.update("UPDATE app_user SET password_hash = NULL WHERE id = ?", id(other))

        val disabled = other.patch("/admin/users/$keeperId", mapOf("disabled" to true))
        val deleted = other.delete("/admin/users/$keeperId")

        // Before the other test looks, there is only the keeper again.
        server.database.update("DELETE FROM app_user WHERE username = 'sif'")
        kept.compare("administration/last-administrator-with-password", disabled)
        kept.compare("administration/delete-last-administrator", deleted)
    }

    private fun id(phone: Client): String =
        phone.get("/me").text("id")
}
