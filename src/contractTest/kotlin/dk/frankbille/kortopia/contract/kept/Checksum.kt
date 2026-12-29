package dk.frankbille.kortopia.contract.kept

import java.security.MessageDigest
import java.util.Base64

/** SHA-256 as base64url without padding: how the server saves keys, and how an app makes its challenge. */
object Checksum {

    fun of(text: String): String =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
}
