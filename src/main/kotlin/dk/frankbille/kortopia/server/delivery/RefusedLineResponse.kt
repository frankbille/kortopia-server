package dk.frankbille.kortopia.server.delivery

data class RefusedLineResponse(
    val line: Int,
    val id: String?,
    val code: String,
    val detail: String,
) {

    constructor(refusedLine: RefusedLine) : this(
        line = refusedLine.lineNumber,
        id = refusedLine.itemId,
        code = refusedLine.errorCode.code,
        detail = refusedLine.detail,
    )
}
