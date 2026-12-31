package dk.frankbille.kortopia.server.scan

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** Ids or card numbers, one on each line. Neither can have a line feed in it. */
@Converter
class LinesConverter : AttributeConverter<List<String>, String> {

    override fun convertToDatabaseColumn(lines: List<String>): String = lines.joinToString("\n")

    override fun convertToEntityAttribute(text: String): List<String> = text.lines().filter { it.isNotEmpty() }
}
