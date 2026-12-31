package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice

/** Which pairs of cards are shown. The names are in the address. */
enum class MixedUpKind(
    val key: String?,
    val title: String,
    /** Null for both. */
    val isSamePicture: Boolean?,
) {

    ALL(null, "All", null),
    DIFFERENT("different", "Different pictures", false),
    SAME("same", "The same picture", true),
    ;

    companion object {

        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ALL

        fun buildChoices(
            here: MixedUpKind,
            buildAddress: (MixedUpKind) -> String,
        ) = entries.map { Choice(it.title, buildAddress(it), it == here) }
    }
}
