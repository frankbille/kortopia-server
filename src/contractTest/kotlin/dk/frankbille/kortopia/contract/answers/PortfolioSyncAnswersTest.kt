package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** A phone sends its changes and gets those of others. Each test has a user of its own. */
class PortfolioSyncAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Saving {

        @Test
        fun `a new user has nothing`() {
            val phone = newPhone("aase", "Aase")

            kept.compare("portfolio/sync-empty", PhoneChanges.sync(phone))
        }

        @Test
        fun `a copy with everything and one with little`() {
            val phone = newPhone("bine", "Bine")

            val answer = PhoneChanges.sync(phone, addWithEverything(), PhoneChanges.add(change = 2, copy = 2))

            kept.compare("portfolio/sync-add", answer)
        }

        @Test
        fun `a copy is changed`() {
            val phone = newPhone("cilla", "Cilla")
            val cursor = cursorWithOneCopy(phone)

            val answer = PhoneChanges.syncFrom(
                phone,
                cursor,
                PhoneChanges.change(2, 1, "version" to "reverse", "condition" to "near-mint"),
            )

            kept.compare("portfolio/sync-change", answer)
        }

        @Test
        fun `a copy is removed and restored`() {
            val phone = newPhone("ditte", "Ditte")
            val cursor = cursorWithOneCopy(phone)

            val removed = PhoneChanges.syncFrom(phone, cursor, PhoneChanges.remove(change = 2, copy = 1))
            val restored = PhoneChanges.syncFrom(
                phone,
                removed.text("cursor"),
                PhoneChanges.restore(change = 3, copy = 1),
            )

            kept.compare("portfolio/sync-remove", removed)
            kept.compare("portfolio/sync-restore", restored)
        }

        @Test
        fun `a removed copy does not come the first time`() {
            val phone = newPhone("elna", "Elna")
            cursorWithOneCopy(phone)
            PhoneChanges.sync(phone, PhoneChanges.remove(change = 2, copy = 1)).expect(200)

            kept.compare("portfolio/sync-first-time-after-removal", PhoneChanges.sync(phone))
        }

        @Test
        fun `the same change sent again does nothing`() {
            val phone = newPhone("frigg", "Frigg")
            val add = PhoneChanges.add(change = 1, copy = 1)
            PhoneChanges.sync(phone, add).expect(200)
            val removed = PhoneChanges.sync(phone, PhoneChanges.remove(change = 2, copy = 1)).text("cursor")

            val answer = PhoneChanges.syncFrom(phone, removed, add, PhoneChanges.remove(change = 2, copy = 1))

            kept.compare("portfolio/sync-sent-again", answer)
        }

        @Test
        fun `adding a removed copy says that it is removed`() {
            val phone = newPhone("gunna", "Gunna")
            cursorWithOneCopy(phone)
            val cursor = PhoneChanges.sync(phone, PhoneChanges.remove(change = 2, copy = 1)).text("cursor")

            val answer = PhoneChanges.syncFrom(phone, cursor, PhoneChanges.add(change = 3, copy = 1))

            kept.compare("portfolio/sync-add-removed", answer)
        }

        @Test
        fun `upper case ids come back in lower case`() {
            val phone = newPhone("hilde", "Hilde")
            val add = PhoneChanges.add(change = 1, copy = 1) + mapOf(
                "id" to "ABCDEF00-0000-1000-9000-00000000000A",
                "copy" to "ABCDEF00-0000-1000-8000-00000000000B",
            )

            kept.compare("portfolio/sync-upper-case", PhoneChanges.sync(phone, add))
        }

        @Test
        fun `a time in the future is saved as now`() {
            val phone = newPhone("inger", "Inger")

            val answer = PhoneChanges.sync(phone, PhoneChanges.add(change = 1, copy = 1, at = 4_000_000_000_000))

            kept.compare("portfolio/sync-future", answer)
            assertThat(answer.json.get("copies").single().get("addedAt").asLong())
                .isLessThanOrEqualTo(System.currentTimeMillis())
        }

        @Test
        fun `two users can have copies with the same id`() {
            val first = newPhone("jette", "Jette")
            val second = newPhone("kirsten", "Kirsten")
            PhoneChanges.sync(first, PhoneChanges.add(change = 1, copy = 1)).expect(200)
            PhoneChanges.sync(second, PhoneChanges.add(change = 1, copy = 1, version = "reverse")).expect(200)
            PhoneChanges.sync(second, PhoneChanges.remove(change = 2, copy = 1)).expect(200)

            kept.compare("portfolio/sync-same-id", PhoneChanges.sync(first))
        }
    }

    @Nested
    inner class Paging {

        @Test
        fun `more says that there is another page`() {
            val phone = newPhone("lilje", "Lilje")
            PhoneChanges.sync(
                phone,
                PhoneChanges.add(change = 1, copy = 1),
                PhoneChanges.add(change = 2, copy = 2),
                PhoneChanges.add(change = 3, copy = 3),
            ).expect(200)

            val first = phone.post("/portfolio/sync", mapOf("limit" to 2, "changes" to emptyList<Any>()))
            val second = PhoneChanges.syncFrom(phone, first.text("cursor"))

            kept.compare("portfolio/sync-first-page", first)
            kept.compare("portfolio/sync-last-page", second)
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

    private fun cursorWithOneCopy(phone: Client): String =
        PhoneChanges.sync(phone, PhoneChanges.add(change = 1, copy = 1)).expect(200).text("cursor")

    private fun addWithEverything(): Map<String, Any> =
        PhoneChanges.add(change = 1, copy = 1) + mapOf(
            "condition" to "mint",
            "card" to PhoneChanges.card() + ("image" to "3f9a"),
        )
}
