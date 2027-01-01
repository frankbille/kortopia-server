package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.web.writeLines
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper

/** For the program that delivers prices. */
@RestController
@RequestMapping("/api/v1/ingest/graded-cards")
class GradedCardController(
    private val gradedCardService: GradedCardService,
    private val objectMapper: ObjectMapper,
) {

    @GetMapping
    fun getGradedCards(response: HttpServletResponse) =
        response.writeLines(
            gradedCardService
                .findCards()
                .asSequence()
                .map(objectMapper::writeValueAsString),
        )
}
