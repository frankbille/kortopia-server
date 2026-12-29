package dk.frankbille.kortopia.server.delivery

/** One line of a delivery. [text] is missing when [isTooLong], or when it isn't UTF-8. */
class DeliveryLine(
    val number: Int,
    val text: String?,
    val isTooLong: Boolean,
)
