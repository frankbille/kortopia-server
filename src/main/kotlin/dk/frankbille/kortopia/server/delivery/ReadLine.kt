package dk.frankbille.kortopia.server.delivery

/** A line that could be read, and what it says. */
class ReadLine<T>(
    val number: Int,
    val itemId: String,
    val item: T,
) {

    fun refuse(
        errorCode: LineErrorCode,
        detail: String,
    ) = RefusedLine(number, itemId, errorCode, detail)
}
