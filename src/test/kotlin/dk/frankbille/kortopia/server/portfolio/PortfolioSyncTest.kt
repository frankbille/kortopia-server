package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode

class PortfolioSyncTest {
    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(device: String = "one", user: String = "anna") = Phone(server.signedIn(user, device))

    private fun codes(refused: List<JsonNode>) = refused.map { it.get("code").asString() }

    @Test
    fun `cards added on two phones while offline are all on both afterwards`() {
        val one = phone("one")
        val two = phone("two")
        val first = add()
        val second = add()
        one.sync(first)
        two.sync(second)
        one.sync()
        assertThat(one.copies.keys).containsExactlyInAnyOrder(first.copyId, second.copyId)
        assertThat(two.copies).isEqualTo(one.copies)
    }

    @Test
    fun `a copy that both phones remove is removed once, and the others stay`() {
        val one = phone("one")
        val two = phone("two")
        val gone = add()
        val stays = add()
        one.sync(gone, stays)
        two.sync()
        assertThat(one.sync(remove(gone.copyId))).isEmpty()
        val cursor = one.cursor
        assertThat(two.sync(remove(gone.copyId))).isEmpty()
        assertThat(one.fresh().keys).containsExactly(stays.copyId)
        assertThat(two.copies.keys).containsExactly(stays.copyId)
        one.cursor = cursor
        assertThat(one.send()["removed"].toList()).describedAs("the second removal writes nothing").isEmpty()
    }

    @Test
    fun `a copy stays removed when the other phone changes its condition, and the condition is kept`() {
        val one = phone("one")
        val two = phone("two")
        val copy = add()
        one.sync(copy)
        two.sync()
        one.sync(remove(copy.copyId))
        assertThat(two.sync(alter(copy.copyId, condition = "worn"))).isEmpty()
        assertThat(two.copies).isEmpty()
        assertThat(one.fresh()).isEmpty()
        one.sync(restore(copy.copyId))
        assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("worn")
    }

    @Test
    fun `the last to arrive wins for the same field, and different fields are both kept`() {
        val one = phone("one")
        val two = phone("two")
        val copy = add()
        one.sync(copy)
        two.sync()
        one.sync(alter(copy.copyId, condition = "mint"))
        two.sync(alter(copy.copyId, condition = "worn"))
        one.sync(alter(copy.copyId, version = "reverse"))
        two.sync()
        assertThat(one.copies[copy.copyId]).isEqualTo(Local("en/moss-1", "reverse", "worn"))
        assertThat(two.copies).isEqualTo(one.copies)
    }

    @Test
    fun `a request that is sent again does nothing, also when another phone has changed the copy in between`() {
        val one = phone("one")
        val two = phone("two")
        val copy = add()
        val other = add()
        one.sync(copy, other)
        val changes = arrayOf(alter(copy.copyId, condition = "mint"), remove(other.copyId))
        one.sync(*changes)
        two.sync()
        two.sync(alter(copy.copyId, condition = "worn"), restore(other.copyId))
        // The answer to the first phone was lost.
        assertThat(one.sync(*changes)).isEmpty()
        assertThat(one.fresh()).isEqualTo(two.fresh())
        assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("worn")
        assertThat(one.copies.keys).containsExactlyInAnyOrder(copy.copyId, other.copyId)
    }

    @Test
    fun `a change id that comes twice in one request counts once`() {
        val one = phone()
        val copy = add()
        val id = newId()
        assertThat(one.sync(copy, alter(copy.copyId, condition = "mint", id = id), alter(copy.copyId, condition = "worn", id = id.uppercase()))).isEmpty()
        assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("mint")
    }

    @Test
    fun `adding a copy that is there does nothing, and says so when it is removed`() {
        val one = phone()
        val copy = add()
        one.sync(copy)
        one.sync(add(copy.copyId, version = "reverse"))
        assertThat(one.fresh()[copy.copyId]!!.version).isEqualTo("normal")
        one.sync(remove(copy.copyId))
        val answer = one.send(listOf(add(copy.copyId)))
        assertThat(answer["refused"].toList()).isEmpty()
        assertThat(answer["removed"].toList().map { it.asString() }).containsExactly(copy.copyId)
        assertThat(one.fresh()).isEmpty()
    }

    @Test
    fun `changes in one request are taken in order, and a removed copy can be restored`() {
        val one = phone()
        val copy = add()
        val id = copy.copyId
        one.sync(copy, alter(id, version = "reverse"), remove(id), restore(id), alter(id, condition = "mint"))
        assertThat(one.copies).containsExactly(java.util.Map.entry(id, Local("en/moss-1", "reverse", "mint")))
        one.sync(remove(id), restore(id), remove(id))
        assertThat(one.fresh()).isEmpty()
        one.sync(restore(id), restore(id))
        assertThat(one.fresh()).containsOnlyKeys(id)
    }

    @Test
    fun `a change that changes nothing isn't heard of`() {
        val one = phone()
        val copy = add(condition = "mint")
        one.sync(copy)
        val cursor = one.cursor
        one.sync(alter(copy.copyId, condition = "mint"), restore(copy.copyId))
        one.cursor = cursor
        val answer = one.send()
        assertThat(answer["copies"].toList()).isEmpty()
        assertThat(answer["cursor"].asString()).isEqualTo(cursor)
    }

    @Test
    fun `the card is given back as it was sent, also one the server has never heard of`() {
        val one = phone()
        val card = pebblit(7) + mapOf("id" to "ja/unheard-of-%3F", "image" to "https://pictures.invalid/pebblit.webp")
        val answer = one.send(listOf(add(card = card, version = "")))
        val copy = answer["copies"].single()
        assertThat(copy.get("card")).isEqualTo(Answer.mapper.valueToTree(card))
        assertThat(copy.get("version").asString()).isEmpty()
        assertThat(copy.get("condition").asString()).isEmpty()
        assertThat(copy.get("addedAt").asLong()).isEqualTo(AT)
    }

    @Test
    fun `ids in upper case are the same, and answers have lower case`() {
        val one = phone()
        val id = newId()
        one.sync(add(id.uppercase()))
        assertThat(one.copies).containsOnlyKeys(id)
        assertThat(one.sync(alter(id.uppercase(), condition = "mint"))).isEmpty()
        assertThat(one.copies[id]!!.condition).isEqualTo("mint")
    }

    @Test
    fun `a bad change is refused by itself and the others are saved`() {
        val one = phone()
        val good = add()
        val zero = 0.toChar().toString()
        val bad = listOf(
            change("add", newId(), "no uuid", "card" to pebblit(), "version" to "normal", "at" to AT),
            add("no uuid"),
            add() - "card",
            add() - "version",
            add() - "at",
            add() + ("at" to 0),
            add() + ("at" to 32_503_680_000_000L),
            add(version = "x".repeat(101)),
            add(condition = "x".repeat(41)),
            add(condition = "a${zero}b"),
            add(card = pebblit() - "name"),
            add(card = pebblit() + ("name" to "x".repeat(201))),
            add(card = pebblit() + ("id" to "Moss Hollow")),
            add(card = pebblit() + ("versions" to listOf("normal", null))),
            add(card = pebblit() + ("versions" to List(60) { "v".repeat(100 - it % 2) })),
            add() + ("type" to "burn"),
            add() - "type",
            alter(good.copyId),
            remove(good.copyId) - "at",
        )
        val refused = one.syncAll(listOf(good) + bad, wrong = true)
        assertThat(codes(refused)).hasSize(bad.size).containsOnly("invalid")
        assertThat(refused.map { it.get("id").asString() }).isEqualTo(bad.map { it["id"] })
        assertThat(one.fresh()).containsOnlyKeys(good.copyId)
    }

    @Test
    fun `half of a pair of characters is refused`() {
        val one = phone()
        // Written as an escape in the JSON: a lone half can't be sent as it is.
        val change = Answer.mapper.writeValueAsString(add(version = "HALF")).replace("HALF", "\\ud800")
        val answer = one.client.post("/portfolio/sync", """{"changes":[$change]}""", wrong = true)
        assertThat(codes(answer["refused"].toList())).containsExactly("invalid")
    }

    @Test
    fun `a change to a copy that isn't there is refused, and is tried again when it is sent again`() {
        val one = phone()
        val id = newId()
        val early = alter(id, condition = "mint")
        assertThat(codes(one.sync(early, remove(id), restore(id)))).containsExactly("unknown_copy", "unknown_copy", "unknown_copy")
        one.sync(add(id))
        assertThat(one.sync(early)).isEmpty()
        assertThat(one.copies[id]!!.condition).isEqualTo("mint")
    }

    @Test
    fun `a request that can't be read saves nothing`() {
        val one = phone()
        val good = add()
        for (body in listOf(
            "{", "{}", """{"changes":null}""", """{"changes":[null]}""", """{"changes":[],"limit":0}""", """{"changes":[],"limit":2001}""",
            """{"changes":[],"user":"b"}""",
        )) {
            val answer = one.client.post("/portfolio/sync", body, wrong = true)
            assertThat(answer.status).describedAs(body).isEqualTo(400)
        }
        assertThat(one.send(listOf(good, add() + ("owner" to "b")), wrong = true).status).isEqualTo(400)
        assertThat(one.send(listOf(good, add(card = pebblit() + ("price" to 1))), wrong = true).status).isEqualTo(400)
        assertThat(one.send(List(5001) { add() }, wrong = true).status).isEqualTo(400)
        assertThat(one.fresh()).isEmpty()
    }

    @Test
    fun `a first upload of 5000 changes is saved and read back in pages`() {
        val one = phone()
        val changes = List(5000) { add() }
        assertThat(one.syncAll(changes, limit = 1999)).isEmpty()
        assertThat(one.copies).hasSize(5000)
        assertThat(one.syncAll(changes)).isEmpty()
        assertThat(one.fresh()).hasSize(5000)
    }

    @Test
    fun `pages give every copy once, and removed copies only to who may have them`() {
        val one = phone()
        val copies = List(7) { add() }
        one.sync(*copies.toTypedArray())
        val reader = phone("two")
        reader.sync(limit = 3)
        assertThat(reader.copies).hasSize(7)
        one.sync(remove(copies[0].copyId), remove(copies[1].copyId), remove(copies[2].copyId), alter(copies[3].copyId, condition = "worn"))

        val first = reader.send(limit = 3)
        assertThat(first["more"].asBoolean()).isTrue()
        assertThat(first["copies"].size() + first["removed"].size()).isEqualTo(3)
        reader.take(first)
        reader.sync(limit = 1)
        assertThat(reader.copies).isEqualTo(one.fresh()).hasSize(4)

        val fresh = phone("three")
        val page = fresh.send(limit = 4)
        assertThat(page["removed"].toList()).isEmpty()
        assertThat(page["more"].asBoolean()).isFalse()
    }

    @Test
    fun `a portfolio has at most 200000 copies, and removed ones count too`() {
        val one = phone()
        val kept = add()
        val removed = add()
        one.sync(kept, removed, remove(removed.copyId))
        val user = server.db.jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'anna'", String::class.java)!!
        server.db.jdbc.update(
            """WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 199998)
               INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, added_at, removed_at, rev)
               SELECT ?, 'filler-' || CAST(i AS TEXT), 'en/moss-1', '{}', '', '', 1, NULL, 0 FROM n""",
            user,
        )
        val over = add()
        val answer = one.send(listOf(over, restore(removed.copyId)))
        assertThat(codes(answer["refused"].toList())).containsExactly("too_many")
        assertThat(answer["refused"].first().get("id").asString()).isEqualTo(over["id"])
        val imported = one.client.post("/portfolio/import", mapOf("entries" to listOf(entry())))
        assertThat(imported.status).isEqualTo(400)
        assertThat(imported["code"].asString()).isEqualTo("too_many")
        assertThat(codes(one.send(listOf(remove(kept.copyId), over))["refused"].toList())).containsExactly("too_many")
    }

    @Test
    fun `an expired cursor saves nothing, and sending the copies again loses and doubles nothing`() {
        val one = phone("one")
        val two = phone("two")
        val kept = add(condition = "mint")
        val removedElsewhere = add()
        one.sync(kept, removedElsewhere)
        two.sync()
        two.sync(remove(removedElsewhere.copyId))
        assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

        val queued = add()
        val refused = one.send(listOf(queued))
        assertThat(refused.status).isEqualTo(410)
        assertThat(refused["code"].asString()).isEqualTo("cursor_expired")
        assertThat(two.fresh()).containsOnlyKeys(kept.copyId)

        // As the contract says: everything without a cursor, then every copy that didn't come, with new change ids.
        val local = listOf(kept.copyId, removedElsewhere.copyId, queued.copyId)
        one.cursor = null
        one.copies.clear()
        one.sync()
        val missing = local.filter { it !in one.copies }
        assertThat(one.syncAll(missing.map { add(it) })).isEmpty()
        assertThat(one.copies).containsOnlyKeys(kept.copyId, queued.copyId)
        assertThat(one.copies[kept.copyId]!!.condition).isEqualTo("mint")
        assertThat(one.fresh()).isEqualTo(one.copies)
    }

    @Test
    fun `a cursor that isn't one saves nothing`() {
        val one = phone()
        for (cursor in listOf("nonsense", "eA")) {
            one.cursor = cursor
            val answer = one.send(listOf(add()))
            assertThat(answer.status).isEqualTo(400)
        }
        one.cursor = null
        assertThat(one.fresh()).isEmpty()
    }
}
