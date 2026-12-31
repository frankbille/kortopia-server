package dk.frankbille.kortopia.server.scan

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** A line for each: `en/moss1-001 8312`. No id has a blank in it. */
@Converter
class ConsideredCardsConverter : AttributeConverter<List<ConsideredCard>, String> {

    override fun convertToDatabaseColumn(cards: List<ConsideredCard>): String =
        cards.joinToString("\n") { "${it.cardId} ${it.similarity}" }

    override fun convertToEntityAttribute(text: String): List<ConsideredCard> =
        text
            .lines()
            .filter { it.isNotEmpty() }
            .map { ConsideredCard(it.substringBefore(' '), it.substringAfter(' ').toInt()) }
}
