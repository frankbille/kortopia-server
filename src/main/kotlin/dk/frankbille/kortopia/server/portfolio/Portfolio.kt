package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.sql.Types
import java.time.Clock
import java.util.UUID

data class PortfolioChanges(val cursor: String, val more: Boolean, val refused: List<Refused>, val copies: List<CopyAnswer>, val removed: List<String>)

data class Refused(val id: String, val code: String, val detail: String)

data class CopyAnswer(val id: String, val card: SavedCard, val version: String, val condition: String, val addedAt: Long)

data class PortfolioImported(val added: Int, val known: Int)

/** What can be changed about a copy. */
private data class State(val version: String, val condition: String, val removedAt: Long?)

/** What a copy was before a change, as in `portfolio_copy_past`. */
private class Past(val copy: String, val until: Long, val version: String, val condition: String)

/** What became of the changes, apart from what the rows themselves say. */
private class Taken(val refused: List<Refused>, val stillRemoved: List<String>)

private class NewCopy(val id: String, val card: SavedCard, val state: State, val addedAt: Long)

/**
 * The copies of one user. **Every statement is limited to that user's rows**: ids are made by phones, so two users may have the same,
 * and nobody must be able to tell.
 */
@Component
class Portfolio(
    private val db: Database, private val cursors: CursorService, private val json: ObjectMapper, private val values: Values, private val clock: Clock,
) {
    private val jdbc = db.jdbc

    fun sync(user: String, request: PortfolioSync): PortfolioChanges {
        val limit = request.limit ?: MOST_IN_AN_ANSWER
        if (limit !in 1..MOST_IN_AN_ANSWER) throw invalid("limit must be from 1 to $MOST_IN_AN_ANSWER")
        if (request.changes.size > MOST_AT_ONCE) throw invalid("At most $MOST_AT_ONCE changes in one request")
        val changes = request.changes.map { it ?: throw invalid("A change can't be null") }

        val scope = "portfolio $user"
        fun position(head: Long) = cursors.read(scope, request.cursor, head).also {
            if (it.key.isNotEmpty()) uuid(it.key, "The cursor's position")
        }

        var taken = Taken(emptyList(), emptyList())
        val after: Position
        val head: Long
        if (changes.isEmpty()) {
            // Only reading needs no turn to write.
            head = jdbc.query("SELECT portfolio_rev FROM app_user WHERE id = ?", { rs, _ -> rs.getLong(1) }, user).firstOrNull() ?: throw gone()
            after = position(head)
        } else {
            val saved = write(user) { change, last ->
                // Before anything is written: nothing may be saved for a cursor that is refused.
                val from = position(last)
                taken = apply(user, changes, change)
                from to if (change.isUsed) change.revision else last
            }
            after = saved.first
            head = saved.second
            values.wake()
        }

        val first = request.cursor.isNullOrEmpty()
        class Row(val id: String, val rev: Long, val removed: Boolean, val copy: CopyAnswer?)
        val rows = jdbc.query(
            """SELECT id, card, version, condition, added_at, removed_at, rev FROM portfolio_copy
               WHERE user_id = ? AND rev >= ? AND rev <= ? AND (rev > ? OR id > ?) ${if (first) "AND removed_at IS NULL" else ""}
               ORDER BY rev, id LIMIT ?""",
            { rs, _ ->
                val id = rs.getString("id")
                rs.getLong("removed_at")
                val removed = !rs.wasNull()
                val copy = if (removed) null else CopyAnswer(
                    id, json.readValue(rs.getString("card"), SavedCard::class.java), rs.getString("version"), rs.getString("condition"),
                    rs.getLong("added_at"),
                )
                Row(id, rs.getLong("rev"), removed, copy)
            },
            user, after.revision, head, after.revision, after.key, limit + 1,
        )
        val more = rows.size > limit
        val page = rows.take(limit)
        val next = if (more) Position(page.last().rev, page.last().id) else Position.after(head)
        val removed = (page.filter { it.removed }.map { it.id } + taken.stillRemoved).distinct()
        return PortfolioChanges(cursors.write(scope, next), more, taken.refused, page.mapNotNull { it.copy }, removed)
    }

    fun import(user: String, request: PortfolioImport): PortfolioImported {
        val now = clock.millis()
        if (request.entries.size > MOST_AT_ONCE) throw invalid("At most $MOST_AT_ONCE entries in one import")
        var total = 0
        // By the copy's id, so an entry that is in the request twice isn't made twice.
        val copies = LinkedHashMap<String, NewCopy>()
        request.entries.forEachIndexed { number, entry ->
            try {
                if (entry == null) throw invalid("is null")
                val id = uuid(entry.id, "id")
                val card = card(entry.card)
                val state = State(version(entry.version), "", null)
                val addedAt = minOf(time(entry.addedAt, "addedAt"), now)
                val quantity = entry.quantity?.takeIf { it in 1..1000 } ?: throw invalid("quantity must be from 1 to 1000")
                total += quantity
                if (total > MOST_IN_ONE_IMPORT) throw invalid("at most $MOST_IN_ONE_IMPORT copies in one import")
                repeat(quantity) { index ->
                    val copy = copyId(id, index)
                    copies.putIfAbsent(copy, NewCopy(copy, card, state, addedAt))
                }
            } catch (error: ApiException) {
                throw invalid("Entry ${number + 1}: ${error.detail}")
            }
        }
        return write(user) { change, _ ->
            val known = states(user, copies.keys)
            val new = copies.values.filter { it.id !in known }
            if (new.isNotEmpty() && count(user) + new.size > MOST_COPIES) throw ApiException(HttpStatus.BAD_REQUEST, "too_many", TOO_MANY)
            insert(user, new, change)
            if (new.isNotEmpty()) values.changed(user, new.minOf { dayOf(it.addedAt) })
            PortfolioImported(new.size, total - new.size)
        }.also { values.wake() }
    }

    /** One writer at a time for each user, and changes become visible in the order of their numbers, as with `feed`. */
    private fun <T : Any> write(user: String, work: (Change, Long) -> T): T = db.write {
        val last = jdbc.query("UPDATE app_user SET portfolio_rev = portfolio_rev WHERE id = ? RETURNING portfolio_rev", { rs, _ -> rs.getLong(1) }, user)
            .firstOrNull() ?: throw gone()
        val change = Change(last + 1)
        val result = work(change, last)
        if (change.isUsed) jdbc.update("UPDATE app_user SET portfolio_rev = ? WHERE id = ?", last + 1, user)
        result
    }

    /** Takes the changes in, in order: first in memory, then each row is written once. */
    private fun apply(user: String, changes: List<SentChange>, change: Change): Taken {
        val changeIds = changes.mapNotNull { sent -> runCatching { uuid(sent.id, "id") }.getOrNull() }
        val seen = jdbc.queryForList(
            "SELECT id FROM portfolio_change WHERE user_id = ? AND id ${db.among}", String::class.java, user, db.list(changeIds),
        ).toHashSet<String?>()
        val before = states(user, changes.mapNotNull { sent -> runCatching { uuid(sent.copy, "copy") }.getOrNull() })
        val now = clock.millis()
        val copies = Copies(before, if (changes.any { it.type == "add" }) count(user) else 0, now, lastChanges(user, changes))

        val accepted = mutableListOf<String>()
        val refused = mutableListOf<Refused>()
        for (sent in changes) {
            try {
                val id = uuid(sent.id, "id")
                if (!seen.add(id)) continue
                copies.apply(sent)
                accepted += id
            } catch (error: ApiException) {
                refused += Refused(sent.id ?: "", error.code, error.detail)
            }
        }

        insert(user, copies.added.values.map { NewCopy(it.id, it.card, copies.now.getValue(it.id), it.addedAt) }, change)
        val changed = before.keys.filter { copies.now[it] != before[it] }
        jdbc.batchUpdate(
            "UPDATE portfolio_copy SET version = ?, condition = ?, removed_at = ?, rev = ? WHERE user_id = ? AND id = ?",
            changed.map { id ->
                val state = copies.now.getValue(id)
                arrayOf<Any?>(state.version, state.condition, state.removedAt, change.revision, user, id)
            },
            intArrayOf(Types.VARCHAR, Types.VARCHAR, Types.BIGINT, Types.BIGINT, Types.VARCHAR, Types.VARCHAR),
        )
        // Two changes at the same moment: what the copy was before the first of them is what counts.
        jdbc.batchUpdate(
            "INSERT INTO portfolio_copy_past (user_id, copy_id, until_at, version, condition) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
            copies.past.distinctBy { it.copy to it.until }.map { arrayOf<Any?>(user, it.copy, it.until, it.version, it.condition) },
            intArrayOf(Types.VARCHAR, Types.VARCHAR, Types.BIGINT, Types.VARCHAR, Types.VARCHAR),
        )
        copies.changedFrom?.let { values.changed(user, dayOf(it)) }
        jdbc.batchUpdate(
            "INSERT INTO portfolio_change (user_id, id, received_at) VALUES (?, ?, ?)",
            accepted.map { arrayOf<Any?>(user, it, now) }, intArrayOf(Types.VARCHAR, Types.VARCHAR, Types.BIGINT),
        )
        return Taken(refused, copies.addedButRemoved.filter { copies.now.getValue(it).removedAt != null })
    }

    /**
     * The copies a request is about, as they become while its changes are taken in.
     *
     * @param received the time now. A phone whose clock is ahead can't do anything later than that
     * @param lastChanges when a copy that is saved became what it is
     */
    private class Copies(before: Map<String, State>, private var count: Int, private val received: Long, lastChanges: Map<String, Long>) {
        val now = HashMap(before)
        val added = LinkedHashMap<String, NewCopy>()

        /**
         * Copies that were added again although they are removed. The phone is told in this very answer: the removal may be older
         * than its cursor, as when it sends its copies again after `cursor_expired`, and it would keep them for ever.
         */
        val addedButRemoved = mutableListOf<String>()

        /** What copies were until now, and from when the portfolio is another one. For the value of each day. */
        val past = mutableListOf<Past>()
        var changedFrom: Long? = null
            private set
        private val lastChanges = HashMap(lastChanges)

        /** Throws what is wrong with the change, and then nothing is changed. */
        fun apply(sent: SentChange) {
            when (sent.type) {
                "add" -> {
                    val id = uuid(sent.copy, "copy")
                    val card = card(sent.card)
                    val state = State(version(sent.version), text(sent.condition ?: "", "condition", 40), null)
                    val at = minOf(time(sent.at, "at"), received)
                    val there = now[id]
                    if (there != null) { // whatever has happened to it since
                        if (there.removedAt != null) addedButRemoved += id
                        return
                    }
                    oneMore()
                    now[id] = state
                    added[id] = NewCopy(id, card, state, at)
                    lastChanges[id] = at
                    from(at)
                }
                "change" -> {
                    val id = uuid(sent.copy, "copy")
                    if (sent.version == null && sent.condition == null) throw invalid("version or condition is needed")
                    val version = sent.version?.let(::version)
                    val condition = sent.condition?.let { text(it, "condition", 40) }
                    val state = known(id)
                    val changed = state.copy(version = version ?: state.version, condition = condition ?: state.condition)
                    if (changed == state) return
                    now[id] = changed
                    // The last one to arrive wins, so it can't be from before the one that it replaces.
                    val at = maxOf(sent.at?.takeIf { it in 1..received } ?: received, lastChanges.getValue(id))
                    lastChanges[id] = at
                    past += Past(id, at, state.version, state.condition)
                    from(at)
                }
                "remove" -> {
                    val id = uuid(sent.copy, "copy")
                    val at = minOf(time(sent.at, "at"), received)
                    val state = known(id)
                    if (state.removedAt != null) return
                    now[id] = state.copy(removedAt = at)
                    from(at)
                }
                "restore" -> {
                    val id = uuid(sent.copy, "copy")
                    val state = known(id)
                    now[id] = state.copy(removedAt = null)
                    state.removedAt?.let(::from)
                }
                else -> throw invalid("type must be add, change, remove or restore")
            }
        }

        private fun from(time: Long) {
            changedFrom = minOf(time, changedFrom ?: time)
        }

        private fun known(id: String): State = now[id] ?: throw ApiException(HttpStatus.BAD_REQUEST, "unknown_copy", "There is no such copy")

        private fun oneMore() {
            if (count >= MOST_COPIES) throw ApiException(HttpStatus.BAD_REQUEST, "too_many", TOO_MANY)
            count++
        }
    }

    private fun states(user: String, ids: Collection<String>): Map<String, State> = buildMap {
        jdbc.query(
            "SELECT id, version, condition, removed_at FROM portfolio_copy WHERE user_id = ? AND id ${db.among}",
            { rs ->
                val removedAt = rs.getLong("removed_at").takeUnless { rs.wasNull() }
                put(rs.getString("id"), State(rs.getString("version"), rs.getString("condition"), removedAt))
            },
            user, db.list(ids),
        )
    }

    /** For the copies that are changed in this request. */
    private fun lastChanges(user: String, changes: List<SentChange>): Map<String, Long> = buildMap {
        val ids = changes.filter { it.type == "change" }.mapNotNull { sent -> runCatching { uuid(sent.copy, "copy") }.getOrNull() }
        if (ids.isEmpty()) return@buildMap
        jdbc.query(
            """SELECT c.id, COALESCE((SELECT MAX(p.until_at) FROM portfolio_copy_past p WHERE p.user_id = c.user_id AND p.copy_id = c.id), c.added_at)
               FROM portfolio_copy c WHERE c.user_id = ? AND c.id ${db.among}""",
            { rs -> put(rs.getString(1), rs.getLong(2)) }, user, db.list(ids),
        )
    }

    /** Removed ones count too: they are kept, and must not be a way to fill the disk. */
    private fun count(user: String): Int = jdbc.queryForObject<Int>("SELECT COUNT(*) FROM portfolio_copy WHERE user_id = ?", user)!!

    /** In parts: an import can be small and still become very many rows. */
    private fun insert(user: String, copies: List<NewCopy>, change: Change) = copies.chunked(1000).forEach { insertPart(user, it, change) }

    private fun insertPart(user: String, copies: List<NewCopy>, change: Change) {
        val rows = copies.map {
            arrayOf<Any?>(
                user, it.id, it.card.id, json.writeValueAsString(it.card), it.state.version, it.state.condition, it.addedAt, it.state.removedAt,
                change.revision,
            )
        }
        val text = Types.VARCHAR
        val number = Types.BIGINT
        jdbc.batchUpdate(
            """INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition, added_at, removed_at, rev)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            rows, intArrayOf(text, text, text, text, text, text, number, number, number),
        )
    }

    /** The same for the same entry, so a portfolio that is imported again isn't doubled. A UUID made from a name, version 5. */
    private fun copyId(entry: String, index: Int): String {
        val hash = MessageDigest.getInstance("SHA-1").digest("$IMPORT_NAMESPACE/$entry/$index".toByteArray())
        hash[6] = ((hash[6].toInt() and 0x0f) or 0x50).toByte()
        hash[8] = ((hash[8].toInt() and 0x3f) or 0x80).toByte()
        val bytes = ByteBuffer.wrap(hash)
        return UUID(bytes.long, bytes.long).toString()
    }

    /** The user was deleted while the request was on its way. */
    private fun gone() = ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")

    private companion object {
        const val MOST_AT_ONCE = 5000
        const val MOST_IN_AN_ANSWER = 2000
        const val MOST_IN_ONE_IMPORT = 50_000
        const val MOST_COPIES = 200_000
        const val TOO_MANY = "A portfolio has at most $MOST_COPIES copies, with those that were removed"

        /** Never to be changed: the ids of imported copies come from it. */
        const val IMPORT_NAMESPACE = "kortopia portfolio import"
    }
}
