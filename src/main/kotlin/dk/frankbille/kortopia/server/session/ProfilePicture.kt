package dk.frankbille.kortopia.server.session

import java.net.URI
import java.net.URISyntaxException

private const val LONGEST_ADDRESS = 2000

/**
 * What a provider said about a person's picture.
 *
 * @property address where it is, or null when they have none. It is personal: only the user may see it, and it is never
 * logged
 */
class ProfilePicture private constructor(
    val address: String?,
) {

    companion object {

        /** Only an https address that isn't too long. Anything else is no picture, and never a problem. */
        fun of(claim: Any?): ProfilePicture = ProfilePicture((claim as? String)?.let(::readAddress))

        private fun readAddress(text: String): String? {
            if (text.length > LONGEST_ADDRESS) {
                return null
            }
            return try {
                URI(text)
                    .takeIf { it.scheme.equals("https", ignoreCase = true) && it.host != null }
                    ?.toASCIIString()
                    ?.takeIf { it.length <= LONGEST_ADDRESS }
            } catch (_: URISyntaxException) {
                null
            }
        }
    }
}
