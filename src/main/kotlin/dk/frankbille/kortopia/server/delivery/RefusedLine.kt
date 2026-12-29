package dk.frankbille.kortopia.server.delivery

data class RefusedLine(
    val lineNumber: Int,
    /** What the line is about, if that could be read. */
    val itemId: String?,
    val errorCode: LineErrorCode,
    val detail: String,
)
