package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.web.ApiException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.net.InetAddress
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Limits guessing. Kept in memory, because there is one server; a restart forgets it.
 * An attempt counts before it is tried, so that many at the same time don't slip through, and is given back if it was right.
 */
@Component
class Attempts(private val clock: Clock) {
    data class Limit(val key: String, val most: Int, val within: Duration)

    private class Count(val until: Long, val tried: Int, val most: Int)

    private val counts = ConcurrentHashMap<String, Count>()

    /** Where somebody has signed in from before, and until when that is remembered. */
    private val known = ConcurrentHashMap<String, Long>()

    /**
     * Counts the attempt against each limit in order, and stops at the first that is used up. So those who are stopped by the limit of
     * their own address can't use up a user's, which would lock the user out, or fill the memory with names.
     */
    fun begin(vararg limits: Limit) {
        val now = clock.millis()
        if (counts.size > MOST_KEYS) forgetOld()
        for (limit in limits) {
            val count = counts.compute(limit.key) { _, old ->
                if (old == null || old.until <= now) Count(now + limit.within.toMillis(), 1, limit.most) else Count(old.until, old.tried + 1, limit.most)
            }!!
            if (count.tried > limit.most) throw tooMany(count.until - now)
        }
    }

    private fun tooMany(wait: Long): ApiException {
        val seconds = (wait + 999) / 1000
        return ApiException(
            HttpStatus.TOO_MANY_REQUESTS, "too_many_attempts", "Too many attempts. Try again in ${(seconds + 59) / 60} minutes",
            mapOf("Retry-After" to "$seconds"),
        )
    }

    /** The limits for signing in. The one for guessing from many places at once doesn't stop a user where they have signed in before. */
    fun signIn(login: String, address: String): Array<Limit> {
        // The checksum has the same short length, whatever was sent.
        val user = Keys.hash(login)
        val limits = arrayOf(
            Limit("sign-in from $address", 50, Duration.ofMinutes(15)),
            Limit("sign-in $user $address", 10, Duration.ofMinutes(15)),
        )
        val isKnown = (known["$user $address"] ?: 0) > clock.millis()
        return if (isKnown) limits else limits + Limit("sign-in $user", 100, Duration.ofHours(1))
    }

    fun signedIn(login: String, address: String, limits: Array<Limit>) {
        succeeded(*limits)
        known["${Keys.hash(login)} $address"] = clock.millis() + Duration.ofDays(60).toMillis()
    }

    fun succeeded(vararg limits: Limit) {
        for (limit in limits) counts.computeIfPresent(limit.key) { _, old -> if (old.tried <= 1) null else Count(old.until, old.tried - 1, old.most) }
    }

    fun forgetOld() {
        val now = clock.millis()
        known.values.removeIf { it <= now }
        counts.values.removeIf { it.until <= now }
        // Somebody with very many addresses. Limits that are used up stay as long as possible: they are what stops the guessing.
        if (counts.size > MOST_KEYS) counts.values.removeIf { it.tried < it.most }
        if (counts.size > MOST_KEYS) counts.clear()
    }

    fun forgetAll() {
        counts.clear()
        known.clear()
    }

    companion object {
        const val MOST_KEYS = 100_000

        fun signUp(address: String) = Limit("sign-up from $address", 10, Duration.ofHours(1))
        fun provider(address: String) = Limit("provider from $address", 60, Duration.ofMinutes(15))
        /** Not together with the app's, which another site can use up by sending the browser there. */
        fun backoffice(address: String) = Limit("backoffice from $address", 60, Duration.ofMinutes(15))
        fun password(user: String) = Limit("password of $user", 10, Duration.ofMinutes(15))
    }
}

/** Who is asking, for limits. A home with IPv6 has a whole /64, so that is what counts. */
fun HttpServletRequest.address(): String {
    val bytes = runCatching { InetAddress.ofLiteral(remoteAddr).address }.getOrElse { return remoteAddr }
    return if (bytes.size == 16) bytes.take(8).joinToString("") { "%02x".format(it) } else remoteAddr
}
