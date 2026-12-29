package dk.frankbille.kortopia.server.backoffice

/** Where prices come from, and what they are in. Two of these are never added together. */
data class Origin(
    val source: String,
    val currency: String,
) {

    val key
        get() = "$source-$currency"

    val title
        get() = "$source, $currency"
}
