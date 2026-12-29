package dk.frankbille.kortopia.server.password

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder
import org.springframework.stereotype.Service
import java.util.concurrent.Semaphore

private const val SALT_BYTES = 16
private const val HASH_BYTES = 32
private const val LANES = 1
private const val MEMORY_IN_KILOBYTES = 19 * 1024
private const val ROUNDS = 2

/** Argon2id with what OWASP recommends: 19 MB of memory, 2 rounds, 1 lane. */
@Service
class PasswordService {

    private val encoder = Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, LANES, MEMORY_IN_KILOBYTES, ROUNDS)

    /** Each one takes 19 MB, so only a few at a time: signing in must not be a way to use up the memory. */
    private val turns = Semaphore(2)
    private val hashOfNobody = hash("nobody has this password")

    fun hash(password: String): String = inTurn { encoder.encode(password)!! }

    /** Takes just as long without a user or a password, so that the time doesn't tell whether there is one. */
    fun matches(
        password: String,
        hash: String?,
    ): Boolean {
        val matches = inTurn { encoder.matches(password, hash ?: hashOfNobody) }
        return matches && hash != null
    }

    private fun <T> inTurn(work: () -> T): T {
        turns.acquire()
        try {
            return work()
        } finally {
            turns.release()
        }
    }
}
