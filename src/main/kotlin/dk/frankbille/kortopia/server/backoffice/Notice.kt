package dk.frankbille.kortopia.server.backoffice

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import java.net.URI

/** What was just done, said on the page one is sent to. Its name is in the address, and nothing else is. */
enum class Notice(
    val text: String,
) {
    TURNED_OFF("The user is turned off, and signed out everywhere."),
    TURNED_ON("The user is turned on again. They have to sign in."),
    SIGNED_OUT("The user is signed out everywhere."),
    DEVICE_SIGNED_OUT("The user is signed out on that device."),
    DELETED("The user is deleted, with their portfolio."),
    PORTFOLIO_MOVED(
        "The cards are moved to this user, and the apps of both follow the next time they sync. To undo it, move the " +
            "cards back from here. That is possible for as long as the user who had them has no other cards.",
    ),
    WITHDRAWN("The key is withdrawn, and no longer works."),
    FETCH_AGAIN("All apps fetch everything again the next time they sync."),
    CARD_CORRECTED("The corrections are saved. The apps get the card as it is now, the next time they sync."),
    CORRECTIONS_KEPT(
        "The corrections are kept as they are. The card doesn't change, so the apps hear of nothing.",
    ),
    CORRECTION_TAKEN_BACK(
        "The correction is taken back. The apps get the card as the source has it now, the next time they sync.",
    ),
    TAKEN_BACK_UNCHANGED(
        "The correction is taken back. The card was as the source has it already, so the apps hear of nothing.",
    ),
    NOTHING_CHANGED("Nothing was changed, and the apps hear of nothing."),
    ;

    private val parameter = name.lowercase().replace('_', '-')

    /** After something was done, so that loading the page again doesn't do it again. */
    fun redirectTo(path: String): ResponseEntity<Unit> =
        ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .location(URI("$path?done=$parameter"))
            .build()

    companion object {

        /** Null when the address has none, or one that somebody made up. */
        fun findText(parameter: String?): String? = entries.firstOrNull { it.parameter == parameter }?.text
    }
}
