package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** What is remembered of what administrators do through the API. */
class AdministratorActionsTest {

    private val server = TestServer()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `everything that changes something is remembered and nothing else`() {
        val before = System.currentTimeMillis()
        val keeper = server.administrator()

        changeAUser(keeper)
        useKeys(keeper)
        actAsAnotherAdministrator()
        tryWhatIsRefused(keeper)

        val actions = server.database.rows("SELECT * FROM administrator_action ORDER BY number")
        KeptFile("stored/administrator-actions").compare(
            actions.joinToString("\n") {
                "${it["number"]} ${it["who"]} ${it["way"]} ${it["what"]} ${it["about"]}"
            },
        )
        assertThat(actions).allSatisfy {
            assertThat(it.getValue("at") as Long).isBetween(before, System.currentTimeMillis())
        }
    }

    private fun changeAUser(keeper: Client) {
        val id = keeper.post("/admin/users", mapOf("username" to "Unna")).expect(201).text("id")
        val address = "/admin/users/$id"
        keeper.patch(address, mapOf("email" to "unna@example.org")).expect(200)
        keeper.patch(address, mapOf("email" to "")).expect(200)
        keeper.patch(address, mapOf("password" to TestServer.PASSWORD)).expect(200)
        keeper.patch(address, mapOf("disabled" to true)).expect(200)
        // What is so already isn't written again.
        keeper.patch(address, mapOf("disabled" to true, "administrator" to false)).expect(200)
        keeper.patch(address, mapOf("disabled" to false)).expect(200)
        keeper.patch(address, mapOf("administrator" to true)).expect(200)
        keeper.patch(address, mapOf("administrator" to false)).expect(200)
        keeper.delete("$address/identities").expect(204)
        keeper.delete(address).expect(204)
    }

    private fun useKeys(keeper: Client) {
        val key = keeper.post("/admin/sync-keys", mapOf("name" to "Moss delivery")).expect(201)
        keeper.delete("/admin/sync-keys/${key.text("id")}").expect(204)
        keeper.post("/admin/expire-cursors").expect(204)
    }

    private fun actAsAnotherAdministrator() {
        val other = server.newUser("Vigga", administrator = true)
        other.post(
            "/admin/users",
            mapOf("username" to "ylva", "password" to TestServer.PASSWORD, "administrator" to true),
        ).expect(201)
    }

    private fun tryWhatIsRefused(keeper: Client) {
        val own = keeper.get("/me").text("id")
        keeper.delete("/admin/users/$own").expect(409)
        keeper.patch("/admin/users/$own", mapOf("disabled" to true)).expect(409)
        keeper.post("/admin/users", mapOf("username" to "ylva")).expect(409)
        keeper.get("/admin/users").expect(200)
    }
}
