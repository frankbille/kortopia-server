package dk.frankbille.kortopia.server.delivery

import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/**
 * One line isn't taken in, and the others are. Very many can be refused, so it doesn't remember where it was thrown.
 *
 * @param detail is for people
 */
class LineRefusedException(
    val errorCode: LineErrorCode,
    val detail: String,
) : RuntimeException(null, null, false, false)

/** Refuses the line as invalid when it isn't so. */
@OptIn(ExperimentalContracts::class)
inline fun requireInLine(
    isRight: Boolean,
    makeDetail: () -> String,
) {
    contract { returns() implies isRight }
    if (!isRight) {
        throw LineRefusedException(LineErrorCode.INVALID, makeDetail())
    }
}
