package dk.frankbille.kortopia.server.exceptions

import jakarta.validation.ConstraintViolation
import jakarta.validation.ConstraintViolationException

/**
 * An answer names one thing that is wrong, and always the same one: the first in the order the fields are declared.
 * Jakarta validation finds them in any order.
 */
fun ConstraintViolationException.firstMessage(): String = constraintViolations.minBy { it.placeInItsClass() }.message

private fun ConstraintViolation<*>.placeInItsClass(): Int {
    val field = propertyPath.last().name
    return leafBean.javaClass.declaredFields.indexOfFirst { it.name == field }
}
