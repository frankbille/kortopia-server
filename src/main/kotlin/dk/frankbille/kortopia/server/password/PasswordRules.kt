package dk.frankbille.kortopia.server.password

private const val FEWEST_DIFFERENT_CHARACTERS = 5
private const val FEWEST_CHARACTERS_BESIDES_A_COMMON_WORD = 6
private const val LONGEST_USERNAME_TO_OVERLOOK = 3

private val LETTERS_WRITTEN_AS =
    mapOf(
        '0' to 'o',
        '1' to 'i',
        '3' to 'e',
        '4' to 'a',
        '@' to 'a',
        '5' to 's',
        '$' to 's',
    )

private val COMMON_WORDS =
    listOf(
        "password",
        "passwort",
        "kodeord",
        "adgangskode",
        "kortopia",
        "postgres",
        "changeme",
        "change-me",
        "change_me",
        "letmein",
        "welcome",
        "velkommen",
        "secret",
        "hemmelig",
        "administrator",
        "admin",
        "default",
        "example",
        "qwerty",
        "iloveyou",
        "dragon",
        "football",
        "fodbold",
        "pokemon",
        "master",
        "monkey",
        "sunshine",
        "princess",
    )

private val SEQUENCES =
    listOf(
        "0123456789012345678901234567890",
        "9876543210987654321098765432",
        "abcdefghijklmnopqrstuvwxyzabcdefgh",
        "qwertyuiopasdfghjklzxcvbnm",
        "1234567890qwertyuiop",
        "1q2w3e4r5t6y7u8i9o0p",
        "qwertyuiopåasdfghjklæøzxcvbnm",
    )

/** What a new password must be like. Length counts, not odd characters. */
object PasswordRules {

    const val SHORTEST = 10
    const val LONGEST = 200

    /** What is wrong with a new password, or null. */
    fun findProblem(
        password: String,
        username: String,
        shortest: Int = SHORTEST,
    ): String? =
        when {
            password.length < shortest -> {
                "The password must have at least $shortest characters"
            }

            password.length > LONGEST -> {
                "The password may have at most $LONGEST characters"
            }

            password.toSet().size < FEWEST_DIFFERENT_CHARACTERS -> {
                "The password needs more different characters"
            }

            username.length > LONGEST_USERNAME_TO_OVERLOOK && password.contains(username, ignoreCase = true) -> {
                "The password must not contain the username"
            }

            isCommon(password) -> {
                "The password is one of the first that would be guessed"
            }

            else -> {
                null
            }
        }

    /** Built from a word that everyone tries, and little else. */
    fun isCommon(password: String): Boolean {
        val plain =
            password
                .lowercase()
                .map { LETTERS_WRITTEN_AS[it] ?: it }
                .joinToString("")
        val rest = COMMON_WORDS.fold(plain) { text, word -> text.replace(word, "") }
        val isACommonWord = rest.length < plain.length && rest.length < FEWEST_CHARACTERS_BESIDES_A_COMMON_WORD
        return isACommonWord || SEQUENCES.any { password.lowercase() in it }
    }
}
