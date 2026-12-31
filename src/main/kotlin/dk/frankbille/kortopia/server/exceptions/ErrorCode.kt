package dk.frankbille.kortopia.server.exceptions

/** What went wrong, for programs. The names in small letters are part of the contract. */
enum class ErrorCode {
    BAD_CODE,
    BAD_PASSWORD,
    CURSOR_EXPIRED,
    FAILED,
    INVALID,
    LAST_ADMINISTRATOR,
    LAST_WAY_IN,
    METHOD_NOT_ALLOWED,
    NO_RATES,
    NO_USER,
    NOT_ALLOWED,
    NOT_FOUND,
    NOT_IN_GROUP,
    NOT_SIGNED_IN,
    PROVIDER_DECIDES,
    PROVIDER_UNAVAILABLE,
    SCANS_DELETED,
    SCANS_OFF,
    SIGN_IN_AGAIN,
    SIGN_UP_OFF,
    TAKEN,
    TOO_LARGE,
    TOO_MANY,
    TOO_MANY_ATTEMPTS,
    TOO_OLD,
    UNAVAILABLE,
    UNKNOWN_CARD,
    UNKNOWN_COPY,
    UNKNOWN_SCAN,
    USE_PROVIDER,
    WRONG_LOGIN,
    WRONG_PASSWORD,
    YOURSELF,
    ;

    val code: String = name.lowercase()
}
