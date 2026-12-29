package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The portfolio a phone had before there was a server. */
class PortfolioImportAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Accepted {

        @Test
        fun `entries become copies with ids from the entry`() {
            val phone = newPhone("runa", "Runa")

            val answer = import(phone, entry(1, quantity = 2), entry(2))

            kept.compare("portfolio/import", answer)
            kept.compare("portfolio/import-copies", PhoneChanges.sync(phone))
        }

        @Test
        fun `the same entries again add nothing`() {
            val phone = newPhone("sanne", "Sanne")
            import(phone, entry(1, quantity = 2), entry(2)).expect(200)
            val before = copyIds(phone)

            val answer = import(phone, entry(1, quantity = 2), entry(2))

            kept.compare("portfolio/import-again", answer)
            assertThat(copyIds(phone)).isEqualTo(before)
        }

        @Test
        fun `an entry twice in a request is made once`() {
            val phone = newPhone("tea", "Tea")

            val answer = import(phone, entry(1, quantity = 2), entry(1, quantity = 2))

            kept.compare("portfolio/import-twice-in-a-request", answer)
            assertThat(copyIds(phone)).hasSize(2)
        }

        @Test
        fun `an entry id in capitals is the same as in lower case`() {
            val phone = newPhone("yrsa", "Yrsa")
            val inCapitals = entry(1, quantity = 2) + ("id" to "ABCDEF00-0000-1000-8000-00000000000B")
            val inLowerCase = entry(1, quantity = 2) + ("id" to "abcdef00-0000-1000-8000-00000000000b")

            val first = import(phone, inCapitals).expect(200)
            val again = import(phone, inCapitals).expect(200)
            val lower = import(phone, inLowerCase).expect(200)

            assertThat(first.text).isEqualTo("""{"added":2,"known":0}""")
            assertThat(again.text).isEqualTo("""{"added":0,"known":2}""")
            assertThat(lower.text).isEqualTo("""{"added":0,"known":2}""")
            assertThat(copyIds(phone)).hasSize(2)
        }

        @Test
        fun `a copy that has been changed stays changed when its entry is imported again`() {
            val phone = newPhone("asta", "Asta")
            import(phone, entry(1)).expect(200)
            val copy = copyIds(phone).single()
            val change = PhoneChanges.change(change = 1, copy = 1, "condition" to "played") + ("copy" to copy)
            val cursor = PhoneChanges.sync(phone, change).expect(200).text("cursor")

            val answer = import(phone, entry(1)).expect(200)

            assertThat(answer.text).isEqualTo("""{"added":0,"known":1}""")
            val after = PhoneChanges.syncFrom(phone, cursor).expect(200)
            assertThat(after.text("cursor")).isEqualTo(cursor)
            assertThat(after.json.get("copies")).isEmpty()
            val saved = PhoneChanges.sync(phone).expect(200).json.get("copies").single()
            assertThat(saved.get("condition").asString()).isEqualTo("played")
        }

        @Test
        fun `removed copies stay removed`() {
            val phone = newPhone("ursula", "Ursula")
            import(phone, entry(1)).expect(200)
            val copy = copyIds(phone).single()
            PhoneChanges.sync(
                phone,
                PhoneChanges.remove(change = 1, copy = 1) + ("copy" to copy),
            ).expect(200)

            val answer = import(phone, entry(1))

            kept.compare("portfolio/import-removed", answer)
            assertThat(copyIds(phone)).isEmpty()
        }
    }

    @Nested
    inner class Refused {

        @Test
        fun `a quantity of 0 is refused and nothing is saved`() {
            val phone = newPhone("vilma", "Vilma")

            val answer = import(phone, entry(1), entry(2, quantity = 0))

            kept.compare("portfolio/import-quantity-zero", answer)
            assertThat(copyIds(phone)).isEmpty()
        }

        @Test
        fun `a quantity of 1001 is refused`() {
            val phone = newPhone("wilma", "Wilma")

            val answer = import(phone, entry(1), entry(2, quantity = 1001))

            kept.compare("portfolio/import-quantity-too-high", answer)
        }

        @Test
        fun `at most 50000 copies come in one import`() {
            val phone = newPhone("ylfa", "Ylfa")
            val entries = Array(51) { entry(it + 1, quantity = 1000) }

            kept.compare("portfolio/import-too-many-copies", import(phone, *entries))
            assertThat(copyIds(phone)).isEmpty()
        }

        @Test
        fun `a full portfolio takes no more`() {
            val phone = newPhone("zenia", "Zenia")
            fill(phone.get("/me").text("id"), copies = 200_000)

            kept.compare("portfolio/import-full", import(phone, entry(1)))
        }

        @Test
        fun `a request over 8 MB is too large`() {
            val phone = newPhone("zita", "Zita")
            val body = """{"entries": [], "note": "${"m".repeat(8 * 1024 * 1024)}"}"""

            val answer = phone.post("/portfolio/import", body)

            kept.compare("portfolio/import-too-large", answer, hasSecurityHeaders = false)
        }
    }

    private fun newPhone(
        username: String,
        name: String,
    ): Client {
        val phone = server.newUser(username)
        kept.callUser(phone.get("/me").text("id"), name)
        return phone
    }

    private fun entry(
        number: Int,
        quantity: Int = 1,
    ): Map<String, Any> =
        mapOf(
            "id" to PhoneChanges.copyId(number),
            "card" to PhoneChanges.card(),
            "version" to "normal",
            "quantity" to quantity,
            "addedAt" to PhoneChanges.JUNE_FIRST,
        )

    private fun import(
        phone: Client,
        vararg entries: Map<String, Any>,
    ): Answer =
        phone.post("/portfolio/import", mapOf("entries" to entries.toList()))

    private fun copyIds(phone: Client): List<String> =
        PhoneChanges.sync(phone).expect(200).json.get("copies").values().map { it.get("id").asString() }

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
