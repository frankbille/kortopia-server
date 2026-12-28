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

    private class Count(val until: Long, val tried: Int)

    private val counts = ConcurrentHashMap<String, Count>()

    fun begin(vararg limits: Limit) {
        val now = clock.millis()
        if (counts.size > MOST_KEYS) forgetOld()
        var wait = 0L
        for (limit in limits) {
            val count = counts.compute(limit.key) { _, old ->
                if (old == null || old.until <= now) Count(now + limit.within.toMillis(), 1) else Count(old.until, old.tried + 1)
            }!!
            if (count.tried > limit.most) wait = maxOf(wait, count.until - now)
        }
        if (wait > 0) {
            val seconds = (wait + 999) / 1000
            throw ApiException(
                HttpStatus.TOO_MANY_REQUESTS, "too_many_attempts", "Too many attempts. Try again in ${(seconds + 59) / 60} minutes",
                mapOf("Retry-After" to "$seconds"),
            )
        }
    }

    fun succeeded(vararg limits: Limit) {
        for (limit in limits) counts.computeIfPresent(limit.key) { _, old -> if (old.tried <= 1) null else Count(old.until, old.tried - 1) }
    }

    fun forgetOld() {
        val now = clock.millis()
        counts.values.removeIf { it.until <= now }
        if (counts.size > MOST_KEYS) counts.clear() // somebody with very many addresses; better to start again than to run out of memory
    }

    fun forgetAll() = counts.clear()

    companion object {
        private const val MOST_KEYS = 100_000

        fun signIn(login: String, address: String) = arrayOf(
            Limit("sign-in $login $address", 10, Duration.ofMinutes(15)),
            Limit("sign-in from $address", 50, Duration.ofMinutes(15)),
            Limit("sign-in $login", 100, Duration.ofHours(1)), // from many places at once
        )

        fun signUp(address: String) = Limit("sign-up from $address", 10, Duration.ofHours(1))
        fun provider(address: String) = Limit("provider from $address", 60, Duration.ofMinutes(15))
        fun password(user: String) = Limit("password of $user", 10, Duration.ofMinutes(15))
    }
}

/** Who is asking, for limits. A home with IPv6 has a whole /64, so that is what counts. */
fun HttpServletRequest.address(): String {
    val bytes = runCatching { InetAddress.ofLiteral(remoteAddr).address }.getOrElse { return remoteAddr }
    return if (bytes.size == 16) bytes.take(8).joinToString("") { "%02x".format(it) } else remoteAddr
}
