package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.db.Database
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Asks the provider now and then whether somebody who uses the app may still do so. Whoever uses it stays signed in, and whoever is taken out of the group, or
 * turned off at the provider, is out soon after.
 *
 * It happens beside the request that shows that the app is in use, which never waits for it. Only a clear no ends anything. When the provider is away, the session
 * goes on until its days are over, see [Membership].
 *
 * A token can be used once, and the answer has the next one. So only one asks at a time ([take]), and what comes back is saved before anything else.
 */
@Component
class Refreshes(
    private val db: Database, private val clock: Clock, private val providers: Providers, private val membership: Membership, private val backoffice: BackofficeSessions,
) {
    private val jdbc = db.jdbc
    private val threads = Executors.newVirtualThreadPerTaskExecutor()
    private val room = Semaphore(MOST_AT_ONCE)
    private val busy = ConcurrentHashMap.newKeySet<String>()
    private val stopping = CountDownLatch(1)

    /**
     * Before each try. If an answer is lost on the way, the provider may have used the token up. Pocket ID takes it again for one minute, so all tries are
     * within that. Only another number in tests.
     */
    internal var pauses: List<Duration> = listOf(Duration.ZERO, Duration.ofSeconds(5), Duration.ofSeconds(20))

    /** Somebody uses the app, with this [key]. Costs nothing but a look at the time, unless there is something to ask. */
    fun inUse(who: SignedIn, key: String) {
        if (who.askAt == null || who.askAt > clock.millis() || !busy.add(who.sessionId)) return
        // When there are too many already, or we are stopping, the next request tries again.
        val hasRoom = room.tryAcquire()
        val began = hasRoom && beside {
            try {
                ask(who.sessionId, key)
            } finally {
                if (busy.remove(who.sessionId)) room.release()
            }
        }
        if (!began && busy.remove(who.sessionId) && hasRoom) room.release()
    }

    /** What ends the session it is done in. The provider is told afterwards. */
    fun <T> leaving(who: SignedIn, key: String, work: () -> T): T {
        val (open, done) = db.write {
            jdbc.update("UPDATE session SET device = device WHERE id = ?", who.sessionId) // so that no other token is saved in the meantime
            open(who.sessionId, key) to work()
        }
        if (open != null) giveBack(open.provider, open.token)
        return done
    }

    /** A token that isn't needed. */
    fun giveBack(provider: String, token: Secret) {
        beside { providers.revoke(provider, token) }
    }

    /** True while something is being asked. For tests. */
    internal val isBusy get() = busy.isNotEmpty()

    private class Open(
        val session: String, val provider: String, val issuer: String, val subject: String, val identity: String, val confirmedAt: Long, val sealed: String,
        val key: ByteArray, val token: Secret,
    )

    private fun ask(session: String, key: String) {
        val open = take(session, key) ?: return
        var answer: Again = Again.Nothing
        for (pause in pauses) {
            val last = stopping.await(pause.toMillis(), TimeUnit.MILLISECONDS) // the server is stopping: once more, and without waiting
            answer = providers.askAgain(open.provider, open.issuer, open.subject, open.token)
            if (answer != Again.Nothing || last) break
        }
        when (answer) {
            is Again.Nothing -> later(open)
            is Again.No -> end(open, answer.everywhere)
            is Again.Answered -> answered(open, answer)
        }
    }

    /** The token, if this is the one to use it. Nobody else gets it until [LEASE] is over, which is long after this one is done. */
    private fun take(session: String, key: String): Open? = open(session, key)?.takeIf {
        val now = clock.millis()
        jdbc.update("UPDATE session SET ask_at = ? WHERE id = ? AND refresh_token = ? AND ask_at <= ?", now + LEASE.toMillis(), session, it.sealed, now) == 1
    }

    private fun open(session: String, key: String): Open? {
        val hash = Keys.hash(key)
        return jdbc.query(
            """SELECT s.token_provider, s.confirmed_at, s.refresh_token, CASE WHEN s.key_hash = ? THEN s.token_key ELSE s.next_token_key END, i.issuer, i.subject, i.id
               FROM session s JOIN identity i ON i.id = s.identity_id WHERE s.id = ? AND (s.key_hash = ? OR s.next_hash = ?) AND s.refresh_token IS NOT NULL""",
            { rs, _ ->
                val sealed = rs.getString(3)
                val tokenKey = rs.getString(4)?.let { SealedTokens.open(it, SealedTokens.keyFrom(key), session) }
                val token = tokenKey?.let { SealedTokens.open(sealed, it, session) }
                if (token == null) cannotOpen(session, sealed)
                token?.let { Open(session, rs.getString(1), rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(2), sealed, tokenKey, Secret(String(it))) }
            },
            hash, session, hash, hash,
        ).firstOrNull()
    }

    /** As after going back to an older version, which renews keys and knows nothing of tokens. No other way leads here. */
    private fun cannotOpen(session: String, sealed: String) {
        log.warn("The provider can't be asked about a session: its token can't be opened. It ends when its days are over")
        jdbc.update("UPDATE session SET ask_at = ? WHERE id = ? AND refresh_token = ?", clock.millis() + EVERY.toMillis(), session, sealed)
    }

    private fun answered(open: Open, answer: Again.Answered) {
        val now = clock.millis()
        val sealed = answer.next?.let { SealedTokens.seal(it.value.toByteArray(), open.key, open.session) } ?: open.sealed
        val confirmed = if (answer.inUsersGroup == true) now else open.confirmedAt
        val saved = insist {
            jdbc.update(
                "UPDATE session SET refresh_token = ?, confirmed_at = ?, ask_at = ? WHERE id = ? AND refresh_token = ?",
                sealed, confirmed, now + EVERY.toMillis(), open.session, open.sealed,
            )
        }
        if (answer.inAdminsGroup == false) backoffice.endAll(open.issuer, open.subject)
        if (answer.inUsersGroup == false) endEverywhere(open)
        // Also when they signed out while we asked: then nobody else knows of the new one.
        if (saved == 0 || answer.inUsersGroup == false) providers.revoke(open.provider, answer.next ?: open.token)
    }

    /** The old token is used up, so without this the person would be out. The database can be busy with a big delivery, or start again. */
    private fun insist(save: () -> Int): Int {
        val end = System.nanoTime() + INSIST.toNanos()
        while (true) {
            try {
                return save()
            } catch (failure: DataAccessException) {
                if (System.nanoTime() > end || stopping.await(1, TimeUnit.SECONDS)) throw failure
            }
        }
    }

    private fun end(open: Open, everywhere: Boolean) {
        log.info("{} said that somebody may not go on", open.provider)
        if (everywhere) {
            backoffice.endAll(open.issuer, open.subject)
            endEverywhere(open)
            return
        }
        db.write {
            // They have signed out while we asked, and that is why it says no.
            if (!endThis(open, open.sealed)) return@write
            // It can be about the token, or about the person. What has no token of its own ends too, unless they have signed in there since the last good answer.
            jdbc.update("UPDATE identity SET confirmed_at = NULL WHERE id = ? AND confirmed_at <= ?", open.identity, open.confirmedAt)
            // And the others are asked about the next time they are used, unless that is going on.
            val now = clock.millis()
            jdbc.update("UPDATE session SET ask_at = ? WHERE identity_id = ? AND ask_at > ?", now, open.identity, now + LEASE.toMillis())
            Unit
        }
    }

    private fun endEverywhere(open: Open) {
        membership.refuse(open.issuer, open.subject)
        endThis(open, null)
    }

    /** An administrator with a password stays signed in, as no group decides about them. There is just nothing to ask with any more. False if it was gone. */
    private fun endThis(open: Open, sealed: String?): Boolean {
        val which = "id = ? AND refresh_token = COALESCE(?, refresh_token)"
        val exempt = "EXISTS (SELECT 1 FROM app_user u WHERE u.id = session.user_id AND ${Membership.EXEMPT})"
        return jdbc.update("UPDATE session SET ${Sessions.WITHOUT_TOKEN} WHERE $which AND $exempt", open.session, sealed) +
            jdbc.update("DELETE FROM session WHERE $which", open.session, sealed) > 0
    }

    private fun later(open: Open) {
        jdbc.update("UPDATE session SET ask_at = ? WHERE id = ? AND refresh_token = ?", clock.millis() + EVERY.toMillis(), open.session, open.sealed)
    }

    private fun beside(work: () -> Unit): Boolean = try {
        threads.execute {
            try {
                work()
            } catch (failure: Exception) {
                log.warn("Asking a provider went wrong: {}", failure.javaClass.simpleName)
            }
        }
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    /** What has been asked gets its answer saved, before the database is closed. */
    @PreDestroy
    fun stop() {
        stopping.countDown()
        threads.shutdown()
        threads.awaitTermination(8, TimeUnit.SECONDS)
    }

    companion object {
        private val log = LoggerFactory.getLogger(Refreshes::class.java)!!

        /** So soon is somebody out who uses the app. */
        val EVERY: Duration = Duration.ofHours(1)
        private val LEASE: Duration = Duration.ofMinutes(5)
        private val INSIST: Duration = Duration.ofMinutes(3)
        private const val MOST_AT_ONCE = 50
    }
}
