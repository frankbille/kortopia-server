package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The keys of the program that delivers. */
class SyncKeyAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class TheList {

        @Test
        fun `it says which have been used and never has a key`() {
            val administrator = server.administrator()
            val used = administrator.post("/admin/sync-keys", mapOf("name" to "Used delivery")).expect(201)
            administrator.post("/admin/sync-keys", mapOf("name" to "Idle delivery")).expect(201)
            server.anonymous().withKey(used.text("key")).deliver("/ingest/sets", MossHollow.sets).expect(200)
            // Two that are made in the same millisecond would come in a random order.
            server.database.update("UPDATE sync_key SET created_at = 1718000000000 WHERE name = 'Used delivery'")
            server.database.update("UPDATE sync_key SET created_at = 1718000001000 WHERE name = 'Idle delivery'")
            server.database.update("DELETE FROM sync_key WHERE name NOT IN ('Used delivery', 'Idle delivery')")

            val answer = administrator.get("/admin/sync-keys")

            kept.compare("administration/sync-keys", answer)
            assertThat(answer.text).doesNotContain("kpk_")
        }
    }

    @Nested
    inner class MakingAndDeleting {

        @Test
        fun `the key is shown when it is made`() {
            val answer = server.administrator().post("/admin/sync-keys", mapOf("name" to "Fern delivery"))

            kept.compare("administration/sync-key-made", answer)
            server.database.update("DELETE FROM sync_key WHERE name = 'Fern delivery'")
        }

        @Test
        fun `it needs a name`() {
            val answer = server.administrator().post("/admin/sync-keys", mapOf("name" to " "))

            kept.compare("administration/sync-key-without-name", answer)
        }

        @Test
        fun `a deleted key stops working at once`() {
            val administrator = server.administrator()
            val key = administrator.post("/admin/sync-keys", mapOf("name" to "Short delivery")).expect(201)
            val deliverer = server.anonymous().withKey(key.text("key"))
            deliverer.deliver("/ingest/sets", MossHollow.sets).expect(200)

            val answer = administrator.delete("/admin/sync-keys/${key.text("id")}")

            kept.compare("administration/sync-key-deleted", answer)
            kept.compare("administration/sync-key-refused", deliverer.deliver("/ingest/sets", MossHollow.sets))
        }

        @Test
        fun `a key that does not exist`() {
            val answer = server.administrator().delete("/admin/sync-keys/00000000-0000-1000-8000-000000000001")

            kept.compare("administration/sync-key-not-found", answer)
        }
    }
}
