package dk.frankbille.kortopia.server.price

import dk.frankbille.kortopia.server.card.CardIdsInput
import dk.frankbille.kortopia.server.card.ChangesQuestion
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.validation.parseDay
import dk.frankbille.kortopia.server.web.CatalogResponses
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@RestController
@RequestMapping("/api/v1")
class PriceController(
    private val priceService: PriceService,
    private val catalogResponses: CatalogResponses,
) {

    @GetMapping("/changes/prices")
    fun getChanges(
        @RequestParam cursor: String?,
        @RequestParam language: List<String>?,
        @RequestParam limit: Int?,
    ): ResponseEntity<PriceChangesResponse> {
        val question = ChangesQuestion.of(FeedName.PRICES, cursor, language, limit)
        return catalogResponses.json(PriceChangesResponse(priceService.findChanges(question)))
    }

    @PostMapping("/prices/lookup")
    fun lookUpPrices(
        @RequestBody input: CardIdsInput,
    ): ResponseEntity<PricesResponse> = answer(priceService.findPrices(input).map(::PriceResponse))

    @GetMapping("/sets/{language}/{set}/prices")
    fun getPricesOfSet(
        @PathVariable language: String,
        @PathVariable set: String,
    ): ResponseEntity<PricesResponse> = answer(priceService.findPricesOfSet(language, set).map(::PriceResponse))

    @GetMapping("/cards/{language}/{card}/prices")
    fun getPricesOfCard(
        @PathVariable language: String,
        @PathVariable card: String,
    ): ResponseEntity<PricesResponse> = answer(priceService.findPricesOfCard(language, card).map(::PriceResponse))

    @GetMapping("/cards/{language}/{card}/prices/history")
    fun getHistory(
        @PathVariable language: String,
        @PathVariable card: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
    ): PriceHistoryResponse =
        PriceHistoryResponse(
            priceService.findHistory(language, card, from?.let(::readDay), to?.let(::readDay)),
        )

    private fun answer(prices: List<PriceResponse>) = catalogResponses.json(PricesResponse(prices))

    private fun readDay(text: String): LocalDate =
        parseDay(text) ?: throw InvalidInputException("A day is such as 2026-12-28")
}
