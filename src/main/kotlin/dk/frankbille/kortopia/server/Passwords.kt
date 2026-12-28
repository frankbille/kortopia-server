package dk.frankbille.kortopia.server

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder
import org.springframework.stereotype.Component
import java.util.concurrent.Semaphore

/** Argon2id with what OWASP recommends: 19 MB of memory, 2 rounds, 1 lane. */
@Component
class Passwords {
    private val encoder = Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2)

    /** Each one takes 19 MB, so only a few at a time: signing in must not be a way to use up the memory. */
    private val turns = Semaphore(2)
    private val nobody = hash("nobody has this password")

    fun hash(password: String): String = inTurn { encoder.encode(password)!! }

    /** Takes just as long without a user or a password, so that the time doesn't tell whether there is one. */
    fun matches(password: String, hash: String?): Boolean = inTurn { encoder.matches(password, hash ?: nobody) } && hash != null

    private fun <T> inTurn(work: () -> T): T {
        turns.acquire()
        try {
            return work()
        } finally {
            turns.release()
        }
    }

    companion object {
        const val SHORTEST = 10
        const val LONGEST = 200

        /** What is wrong with a new password, or null. Length counts, not odd characters. */
        fun problem(password: String, username: String, shortest: Int = SHORTEST): String? = when {
            password.length < shortest -> "The password must have at least $shortest characters"
            password.length > LONGEST -> "The password may have at most $LONGEST characters"
            password.toSet().size < 5 -> "The password needs more different characters"
            username.length > 3 && password.contains(username, ignoreCase = true) -> "The password must not contain the username"
            isCommon(password) -> "The password is one of the first that would be guessed"
            else -> null
        }

        /** Built from a word that everyone tries, and little else. */
        fun isCommon(password: String): Boolean {
            val plain = password.lowercase().replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a')
                .replace('@', 'a').replace('5', 's').replace('$', 's')
            val left = COMMON.fold(plain) { text, word -> text.replace(word, "") }
            return left.length < plain.length && left.length < 6 || SEQUENCES.any { password.lowercase() in it }
        }

        private val COMMON = listOf(
            "password", "passwort", "kodeord", "adgangskode", "kortopia", "postgres", "changeme", "change-me", "change_me", "letmein", "welcome",
            "velkommen", "secret", "hemmelig", "administrator", "admin", "default", "example", "qwerty", "iloveyou", "dragon", "football",
            "fodbold", "pokemon", "master", "monkey", "sunshine", "princess",
        )
        private val SEQUENCES = listOf(
            "0123456789012345678901234567890", "9876543210987654321098765432", "abcdefghijklmnopqrstuvwxyzabcdefgh", "qwertyuiopasdfghjklzxcvbnm",
            "1234567890qwertyuiop", "1q2w3e4r5t6y7u8i9o0p", "qwertyuiopåasdfghjklæøzxcvbnm",
        )
    }
}
