package dk.frankbille.kortopia.server.attemptlimit

import dk.frankbille.kortopia.server.exceptions.ErrorCode.TOO_MANY_ATTEMPTS
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.key.Keys
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

private const val MILLISECONDS_IN_A_SECOND = 1000
private const val SECONDS_IN_A_MINUTE = 60
private val TIME_TO_REMEMBER_A_PLACE = Duration.ofDays(60)

/**
 * Limits guessing. Kept in memory, because there is one server; a restart forgets it. An attempt counts before it is
 * tried, so that many at the same time don't slip through, and is given back if it was right.
 */
@Service
class AttemptLimitService(
    private val clock: Clock,
) {

    private class Count(
        val endsAt: Long,
        val tried: Int,
        val most: Int,
    )

    private val counts = ConcurrentHashMap<String, Count>()

    /** Where somebody has signed in from before, and until when that is remembered. */
    private val knownPlaces = ConcurrentHashMap<String, Long>()

    /**
     * Counts the attempt against each limit in order, and stops at the first that is used up. So those who are stopped
     * by the limit of their own address can't use up a user's, which would lock the user out, or fill the memory with
     * names.
     */
    fun beginAttempt(limits: List<AttemptLimit>) {
        val now = clock.millis()
        if (counts.size > MOST_KEYS) {
            deleteExpired()
        }
        for (limit in limits) {
            val count = counts.compute(limit.key) { _, count -> countOneMore(count, limit, now) }!!
            if (count.tried > limit.most) {
                throw TooManyAttemptsException(count.endsAt - now)
            }
        }
    }

    fun beginAttempt(limit: AttemptLimit) = beginAttempt(listOf(limit))

    private fun countOneMore(
        count: Count?,
        limit: AttemptLimit,
        now: Long,
    ): Count =
        if (count == null || count.endsAt <= now) {
            Count(now + limit.within.toMillis(), 1, limit.most)
        } else {
            Count(count.endsAt, count.tried + 1, limit.most)
        }

    /** It was right, so it doesn't count. */
    fun giveBackAttempt(limits: List<AttemptLimit>) {
        for (limit in limits) {
            counts.computeIfPresent(limit.key) { _, count ->
                if (count.tried <= 1) null else Count(count.endsAt, count.tried - 1, count.most)
            }
        }
    }

    fun giveBackAttempt(limit: AttemptLimit) = giveBackAttempt(listOf(limit))

    /**
     * The limits for signing in. The one for guessing from many places at once doesn't stop a user where they have
     * signed in before.
     */
    fun findSignInLimits(
        loginKey: String,
        clientAddress: String,
    ): List<AttemptLimit> {
        val loginHash = Keys.hash(loginKey)
        val limits =
            listOf(
                AttemptLimit.ofSignInsFrom(clientAddress),
                AttemptLimit.ofSignInsTo(loginHash, clientAddress),
            )
        val isKnownPlace = (knownPlaces["$loginHash $clientAddress"] ?: 0) > clock.millis()
        return if (isKnownPlace) limits else limits + AttemptLimit.ofSignInsTo(loginHash)
    }

    /** @param limits as they were when the attempt began */
    fun rememberSignIn(
        loginKey: String,
        clientAddress: String,
        limits: List<AttemptLimit>,
    ) {
        giveBackAttempt(limits)
        knownPlaces["${Keys.hash(loginKey)} $clientAddress"] = clock.millis() + TIME_TO_REMEMBER_A_PLACE.toMillis()
    }

    fun deleteExpired() {
        val now = clock.millis()
        knownPlaces.values.removeIf { it <= now }
        counts.values.removeIf { it.endsAt <= now }
        // Somebody with very many addresses. Limits that are used up stay as long as possible: they stop the guessing.
        if (counts.size > MOST_KEYS) {
            counts.values.removeIf { it.tried < it.most }
        }
        if (counts.size > MOST_KEYS) {
            counts.clear()
        }
    }

    /** For tests, which all come from the same address. */
    internal fun forgetAll() {
        counts.clear()
        knownPlaces.clear()
    }

    companion object {

        const val MOST_KEYS = 100_000
    }
}

class TooManyAttemptsException private constructor(
    secondsToWait: Long,
    minutesToWait: Long,
) : ErrorCodeException(
        "Too many attempts. Try again in $minutesToWait minutes",
        TOO_MANY_ATTEMPTS,
        HttpStatus.TOO_MANY_REQUESTS,
        mapOf("Retry-After" to "$secondsToWait"),
    ) {

    constructor(millisecondsToWait: Long) : this(
        secondsToWait = roundUp(millisecondsToWait, MILLISECONDS_IN_A_SECOND),
        minutesToWait = roundUp(roundUp(millisecondsToWait, MILLISECONDS_IN_A_SECOND), SECONDS_IN_A_MINUTE),
    )

    private companion object {

        fun roundUp(
            amount: Long,
            unit: Int,
        ): Long = (amount + unit - 1) / unit
    }
}
