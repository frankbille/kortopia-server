package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.RequestTooLargeException
import dk.frankbille.kortopia.server.web.safeText
import java.io.IOException
import java.sql.Types
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** A delivery that is being received. [kind] is as in `last_delivery`. */
class Arriving(val kind: String, val by: Deliverer) {
    /** What is in it, for a list. Only what has been checked. */
    var about: String? = null
    var isSaved = false
}

/**
 * Remembers each delivery, for the backoffice.
 *
 * One that is saved is written in its own transaction, so that it costs no other, and is there exactly when what it brought is. One where nothing is saved is
 * written afterwards.
 *
 * Pictures come one or a few in each request, and an import has tens of thousands. So a request with pictures is added to the row of the one before it, if that
 * was by the same key with the same outcome at most [PAUSE] ago, and the row isn't older than [LONGEST].
 */
@Component
class DeliveryLog(private val db: Database, private val clock: Clock) {
    private val jdbc = db.jdbc
    private val written = AtomicInteger()

    /** In the transaction of the delivery. */
    fun saved(arriving: Arriving, delivery: Delivery) = write(arriving, SAVED, null, delivery)

    /** After that. It never makes anything fail: the sender has to get the answer. */
    fun notSaved(arriving: Arriving, delivery: Delivery) = afterwards { write(arriving, delivery.code ?: "failed", null, delivery) }

    /** It couldn't be read, or something went wrong. */
    fun failed(arriving: Arriving, failure: Exception) = afterwards {
        val causes = generateSequence<Throwable>(failure) { it.cause }.take(10).toList()
        val refusal = causes.filterIsInstance<ApiException>().firstOrNull()
        val (outcome, note) = when {
            refusal != null -> refusal.code to refusal.detail
            causes.any { it is RequestTooLargeException } -> "too_large" to null
            causes.any { it is IOException } -> "interrupted" to null
            else -> "failed" to null
        }
        write(arriving, outcome, note, NOTHING)
    }

    private fun write(arriving: Arriving, outcome: String, note: String?, delivery: Delivery) {
        val now = clock.millis()
        val counts = with(delivery) { arrayOf(added, changed, unchanged, removed, refusedCount) }
        val (id, refusedBefore) = (if (arriving.kind == "images") addToTheLast(arriving, outcome, counts, now) else null) ?: run {
            val id = UUID.randomUUID().toString()
            jdbc.update(
                """INSERT INTO delivery (id, kind, about, key_id, key_name, began_at, ended_at, requests, outcome, note, added, changed, unchanged, removed, refused)
                   VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?)""",
                id, arriving.kind, arriving.about, arriving.by.syncKeyId, safeText(arriving.by.syncKeyName, 100), minOf(arriving.by.requestedAt, now), now,
                outcome, note?.let { safeText(it, 200) }, *counts,
            )
            if (written.incrementAndGet() % 500 == 0) forgetOld() // between the hours too: a program that has gone wrong can send very many
            id to 0
        }
        val refused = delivery.refused.take(MOST_REFUSED - refusedBefore.coerceAtMost(MOST_REFUSED))
        if (refused.isEmpty()) return
        jdbc.batchUpdate(
            "INSERT INTO delivery_refused (delivery_id, number, line, item, code, detail) VALUES (?, ?, ?, ?, ?, ?)",
            refused.mapIndexed { i, it -> arrayOf<Any?>(id, refusedBefore + i + 1, it.line, it.id?.let { id -> safeText(id, 120) }, it.code, detail(it.detail)) },
            intArrayOf(Types.VARCHAR, Types.INTEGER, Types.INTEGER, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR),
        )
    }

    /** The row and how many it had refused before. The update keeps the row until the transaction is over, so two requests can't take the same numbers. */
    private fun addToTheLast(arriving: Arriving, outcome: String, counts: Array<Int>, now: Long): Pair<String, Int>? = jdbc.query(
        """UPDATE delivery SET requests = requests + 1, ended_at = ?, added = added + ?, changed = changed + ?, unchanged = unchanged + ?, removed = removed + ?, refused = refused + ?
           WHERE id = (SELECT id FROM delivery WHERE began_at > ? AND kind = ? AND key_id = ? AND outcome = ? AND ended_at >= ? ORDER BY began_at DESC LIMIT 1)
           RETURNING id, refused""",
        { rs, _ -> rs.getString(1) to rs.getInt(2) - counts.last() },
        now, *counts, now - LONGEST.toMillis(), arriving.kind, arriving.by.syncKeyId, outcome, now - PAUSE.toMillis(),
    ).firstOrNull()

    /** A field's name can be in it, which is text from the line. Something long without spaces is no name, and may be a secret. */
    private fun detail(text: String) = safeText(text, 200).replace(LONG, "…")

    private fun afterwards(work: () -> Unit) = try {
        db.write(work)
    } catch (failure: Exception) {
        log.warn("A delivery where nothing was saved couldn't be remembered: {}", failure.javaClass.simpleName)
    }

    /** Those older than a year, and more than anybody has use for: a program that has gone wrong can send very many. */
    fun forgetOld() {
        jdbc.update("DELETE FROM delivery WHERE began_at < ?", clock.millis() - KEPT.toMillis())
        jdbc.update("DELETE FROM delivery WHERE began_at < (SELECT began_at FROM delivery ORDER BY began_at DESC, id DESC LIMIT 1 OFFSET ${MOST - 1})")
    }

    companion object {
        const val SAVED = "saved"
        const val MOST_REFUSED = 100
        const val MOST = 10_000
        val PAUSE: Duration = Duration.ofMinutes(10)
        val LONGEST: Duration = Duration.ofDays(1)
        val KEPT: Duration = Duration.ofDays(365)
        private val NOTHING = Delivery(false, null, 0, 0, 0, 0, 0, emptyList())
        private val LONG = Regex("[\\w+/=-]{24,}")
        private val log = LoggerFactory.getLogger(DeliveryLog::class.java)!!
    }
}
