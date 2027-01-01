package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

/** The graded parts of a day as they are stored, and as the app gets them. */
@Service
class GradedPartJsonService(
    private val objectMapper: ObjectMapper,
) {

    fun write(parts: List<GradedPart>): String = objectMapper.writeValueAsString(parts)

    fun read(json: String): List<GradedPart> = objectMapper.readValue(json, Array<GradedPart>::class.java).toList()
}
