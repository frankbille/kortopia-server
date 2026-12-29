package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** Changes that are refused by themselves, while the others in the request are saved. */
class PortfolioRefusedChangeAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `each bad change is refused and the good ones are saved`() {
        val phone = newPhone("malou", "Malou")
        val changes = listOf(PhoneChanges.add(change = 1, copy = 1)) +
            badChanges() +
            PhoneChanges.add(change = 2, copy = 2)

        val answer = PhoneChanges.sync(phone, *changes.toTypedArray())

        kept.compare("portfolio/sync-refused", answer)
        assertThat(answer.json.get("refused").size()).isEqualTo(badChanges().size)
        assertThat(answer.json.get("copies").size()).isEqualTo(2)
    }

    @Test
    fun `half of a pair of characters can not be saved`() {
        val phone = newPhone("nille", "Nille")
        val body =
            """{"changes": [{"id": "${PhoneChanges.changeId(1)}", "type": "add",""" +
                """ "copy": "${PhoneChanges.copyId(1)}",""" +
                """ "version": "\ud800", "at": 1718000000000, "card": {"id": "en/moss1-001", "name": "Pebblit",""" +
                """ "number": "001", "setID": "moss1", "setName": "Moss Hollow", "versions": []}}]}"""

        kept.compare("portfolio/sync-half-a-character", phone.post("/portfolio/sync", body))
    }

    @Test
    fun `a portfolio has at most 200000 copies with the removed ones`() {
        val phone = newPhone("oline", "Oline")
        fill(phone.get("/me").text("id"), copies = 199_999)

        val answer = PhoneChanges.sync(
            phone,
            PhoneChanges.add(change = 1, copy = 1),
            PhoneChanges.add(change = 2, copy = 2),
        )

        kept.compare("portfolio/sync-too-many", answer)
    }

    /** One for each way a change can be wrong. Each has a number of its own, so that the answer says which it is. */
    private fun badChanges(): List<Map<String, Any?>> {
        val wrongAdds: List<Map<String, Any?>> = listOf(
            mapOf("id" to "not a UUID"),
            mapOf("id" to null),
            mapOf("copy" to "not a UUID"),
            mapOf("copy" to null),
            mapOf("type" to null),
            mapOf("type" to "swap"),
            mapOf("card" to null),
            card("id", null),
            card("id", "en/" + "x".repeat(118)),
            card("id", "moss1-001"),
            card("versions", null),
            card("versions", List(101) { "normal" }),
            card("versions", listOf("normal", null)),
            card("versions", listOf("v".repeat(101))),
            card("name", null),
            card("name", "n".repeat(201)),
            card("name", "Peb\u0000blit"),
            card("number", null),
            card("number", "1".repeat(41)),
            card("setID", null),
            card("setID", "s".repeat(121)),
            card("setName", null),
            card("setName", "s".repeat(201)),
            card("image", "i".repeat(501)),
            card("versions", List(20) { "v".repeat(100) }),
            mapOf("version" to null),
            mapOf("version" to "v".repeat(101)),
            mapOf("condition" to "c".repeat(41)),
            mapOf("at" to null),
            mapOf("at" to 0),
            mapOf("at" to 32_503_680_000_000),
        )
        val adds = wrongAdds.mapIndexed { index, wrong -> PhoneChanges.add(change = 100 + index, copy = 9) + wrong }
        return adds + listOf(
            PhoneChanges.change(200, 1),
            PhoneChanges.change(201, 1, "version" to "v".repeat(101)),
            PhoneChanges.change(202, 1, "condition" to "c".repeat(41)),
            PhoneChanges.change(203, 9, "condition" to "mint"),
            PhoneChanges.change(204, 1, "copy" to "not a UUID", "condition" to "mint"),
            PhoneChanges.remove(change = 205, copy = 1, at = 0),
            PhoneChanges.remove(change = 206, copy = 9),
            PhoneChanges.restore(change = 207, copy = 9),
        )
    }

    private fun card(
        field: String,
        value: Any?,
    ): Map<String, Any?> =
        mapOf("card" to PhoneChanges.card() + (field to value))

    private fun newPhone(
        username: String,
        name: String,
    ): Client {
        val phone = server.newUser(username)
        kept.callUser(phone.get("/me").text("id"), name)
        return phone
    }

    /** Removed ones, so that they don't come back in the answer. */
    private fun fill(
        userId: String,
        copies: Int,
    ) {
        server.database.update(
            """
            INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, added_at, removed_at, rev)
            SELECT ?, 'filled-' || number, 'en/moss1-001', '{}', 'normal', '', 1718000000000, 1718000000000, 0
            FROM generate_series(1, $copies) AS number
            """.trimIndent(),
            userId,
        )
    }
}
