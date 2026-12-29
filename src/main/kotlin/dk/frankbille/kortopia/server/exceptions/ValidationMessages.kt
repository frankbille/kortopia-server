package dk.frankbille.kortopia.server.exceptions

import org.springframework.validation.Errors
import org.springframework.validation.FieldError
import org.springframework.validation.method.ParameterErrors
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.method.annotation.HandlerMethodValidationException

/*
 * An answer names one thing that is wrong, and always the same one: the first in the order the fields are declared.
 * Jakarta validation finds them in any order.
 */

fun MethodArgumentNotValidException.firstMessage(): String = bindingResult.firstMessage(bindingResult.target)

fun HandlerMethodValidationException.firstMessage(): String {
    val first = parameterValidationResults.minBy { it.methodParameter.parameterIndex }
    return if (first is ParameterErrors) {
        first.firstMessage(first.argument)
    } else {
        first.resolvableErrors.first().defaultMessage.orEmpty()
    }
}

private fun Errors.firstMessage(validated: Any?): String {
    val fields =
        validated
            ?.javaClass
            ?.declaredFields
            .orEmpty()
            .map { it.name }
    val first = allErrors.minBy { error -> (error as? FieldError)?.let { fields.indexOf(it.field) } ?: fields.size }
    return first.defaultMessage.orEmpty()
}
