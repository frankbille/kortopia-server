package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.exceptions.InvalidInputException

/** What the one who delivers asks for, so that a mistake can't remove much. */
class DeliveryRules(
    /** Nothing is saved if a single line is refused. */
    val isStrict: Boolean,
    /** Nothing is saved if more than this would be removed. */
    val allowedRemovals: Int = 0,
) {

    init {
        if (allowedRemovals < 0) {
            throw InvalidInputException("allowRemovals can't be less than 0")
        }
    }
}
