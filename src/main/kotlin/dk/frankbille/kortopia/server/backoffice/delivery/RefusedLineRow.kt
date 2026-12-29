package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.delivery.RefusedLineRecord

data class RefusedLineRow(
    val line: Long,
    val item: String?,
    val code: String,
    val detail: String,
) {

    constructor(record: RefusedLineRecord) : this(
        line = record.line.toLong(),
        item = record.item,
        code = record.code,
        detail = record.detail,
    )
}
