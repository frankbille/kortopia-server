package dk.frankbille.kortopia.server.delivery

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity

/** `Delivery` in the contract. */
data class DeliveryResponse(
    val saved: Boolean,
    val code: String?,
    val added: Int,
    val changed: Int,
    val unchanged: Int,
    val removed: Int,
    val refusedCount: Int,
    val refused: List<RefusedLineResponse>,
) {

    constructor(result: DeliveryResult) : this(
        saved = result.isSaved,
        code = result.objection?.code,
        added = result.added,
        changed = result.changed,
        unchanged = result.unchanged,
        removed = result.removed,
        refusedCount = result.refusedCount,
        refused = result.refusedLines.map(::RefusedLineResponse),
    )

    companion object {

        fun answer(result: DeliveryResult): ResponseEntity<DeliveryResponse> =
            ResponseEntity
                .status(if (result.isSaved) HttpStatus.OK else HttpStatus.UNPROCESSABLE_CONTENT)
                .body(DeliveryResponse(result))
    }
}
