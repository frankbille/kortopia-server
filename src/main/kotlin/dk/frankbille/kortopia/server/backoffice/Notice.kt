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
    WITHDRAWN("The key is withdrawn, and no longer works."),
    FETCH_AGAIN("All apps fetch everything again the next time they sync."),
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
