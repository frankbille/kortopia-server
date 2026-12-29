package dk.frankbille.kortopia.server.card

import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext

private const val MOST_CARDS = 1000

class CardIdsValidator : ConstraintValidator<CardIds, List<String>> {

    override fun isValid(
        value: List<String>,
        context: ConstraintValidatorContext,
    ): Boolean = value.size <= MOST_CARDS && value.all(::isCatalogId)
}
