package dk.frankbille.kortopia.contract.answers

import java.util.Base64

/** What a cursor holds. The app never looks inside, but a later server has to understand the ones it has saved. */
data class CursorContent(
    val epoch: String,
    val scope: String,
    val change: String,
    val key: String,
) {

    /** As the server writes it. */
    fun written(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString("$epoch.$scope.$change.$key".toByteArray())

    companion object {

        fun of(cursor: String): CursorContent {
            val (epoch, scope, change, key) = String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = 4)
            return CursorContent(epoch, scope, change, key)
        }
    }
}
