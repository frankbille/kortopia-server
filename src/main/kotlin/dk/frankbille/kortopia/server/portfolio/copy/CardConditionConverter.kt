package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** Empty text in the database is a condition that isn't set. */
@Converter(autoApply = true)
class CardConditionConverter : AttributeConverter<CardCondition?, String> {

    override fun convertToDatabaseColumn(condition: CardCondition?): String = condition.toText()

    override fun convertToEntityAttribute(text: String): CardCondition? =
        if (text.isEmpty()) {
            null
        } else {
            // The database refuses other text.
            checkNotNull(CardCondition.find(text)) { "There is no such condition" }
        }
}
