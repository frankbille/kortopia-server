package dk.frankbille.kortopia.server.portfolio.sync

data class RefusedChangeResponse(
    val id: String,
    val code: String,
    val detail: String,
) {

    constructor(refused: RefusedChange) : this(
        id = refused.id,
        code = refused.code,
        detail = refused.detail,
    )
}
