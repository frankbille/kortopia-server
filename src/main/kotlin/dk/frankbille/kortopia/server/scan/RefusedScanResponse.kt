package dk.frankbille.kortopia.server.scan

data class RefusedScanResponse(
    val id: String,
    val code: String,
    val detail: String,
) {

    constructor(refused: RefusedScan) : this(
        id = refused.id,
        code = refused.code,
        detail = refused.detail,
    )
}
