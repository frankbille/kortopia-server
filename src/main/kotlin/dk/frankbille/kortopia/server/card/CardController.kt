package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.web.CatalogResponses
import dk.frankbille.kortopia.server.web.StoredJson
import dk.frankbille.kortopia.server.web.weakEntityTag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1")
class CardController(
    private val cardService: CardService,
    private val catalogResponses: CatalogResponses,
) {

    @GetMapping("/changes/cards")
    fun getChanges(
        @RequestParam cursor: String?,
        @RequestParam language: List<String>?,
        @RequestParam limit: Int?,
    ): ResponseEntity<CardChangesResponse> {
        val question = ChangesQuestion.of(FeedName.CARDS, cursor, language, limit)
        return catalogResponses.json(CardChangesResponse(cardService.findChanges(question)))
    }

    @GetMapping("/sets")
    fun getSets(
        @RequestParam language: List<String>?,
        request: HttpServletRequest,
    ): ResponseEntity<CardSetsResponse> {
        val languages = sortLanguages(language)
        val entityTag = weakEntityTag(languages.joinToString(","), cardService.findVersionOfSets(languages))
        return catalogResponses.jsonUnlessKnown(request, entityTag) {
            CardSetsResponse(cardService.findSets(languages))
        }
    }

    @GetMapping("/sets/{language}/{set}")
    fun getSet(
        @PathVariable language: String,
        @PathVariable set: String,
        request: HttpServletRequest,
    ): ResponseEntity<CardSetResponse> {
        val cardSet = cardService.getSet(language, set)
        val setId = cardSet.id
        val body = StoredJson(cardSet.body)
        val entityTag =
            weakEntityTag(
                setId,
                "${cardSet.revision}.${cardSet.updatedAt}",
                cardService.findVersionOfCardsIn(setId),
            )
        return catalogResponses.jsonUnlessKnown(request, entityTag) {
            CardSetResponse(body, cardService.findCardsIn(setId).map { it.toJson() })
        }
    }

    @GetMapping("/cards/{language}/{card}")
    fun getCard(
        @PathVariable language: String,
        @PathVariable card: String,
    ): ResponseEntity<CardResponse> = catalogResponses.json(CardResponse(cardService.getCard(language, card)))

    @PostMapping("/cards/lookup")
    fun lookUpCards(
        @RequestBody input: CardIdsInput,
    ): ResponseEntity<CardsResponse> =
        catalogResponses.json(CardsResponse(cardService.findCards(input).map { it.toJson() }))
}
