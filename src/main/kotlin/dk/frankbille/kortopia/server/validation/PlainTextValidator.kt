package dk.frankbille.kortopia.server.validation

import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext

class PlainTextValidator : ConstraintValidator<PlainText, String> {

    private var max = 0

    override fun initialize(constraintAnnotation: PlainText) {
        max = constraintAnnotation.max
    }

    override fun isValid(
        value: String?,
        context: ConstraintValidatorContext,
    ): Boolean =
        value == null ||
            (value.isNotBlank() && value.length <= max && isWholeText(value))

    /** Half a character doesn't come back the same from its bytes, and the database keeps bytes. */
    private fun isWholeText(text: String): Boolean = text.none(Char::isISOControl) && String(text.toByteArray()) == text
}
