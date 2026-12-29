package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.exceptions.ErrorCode.NO_RATES
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.web.CatalogResponses
import dk.frankbille.kortopia.server.web.weakEntityTag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")

@RestController
@RequestMapping("/api/v1/rates")
class ExchangeRateController(
    private val exchangeRateService: ExchangeRateService,
    private val catalogResponses: CatalogResponses,
) {

    @GetMapping
    fun getLatestRates(request: HttpServletRequest): ResponseEntity<ExchangeRatesResponse> {
        val latest = exchangeRateService.findLatest() ?: throw NoExchangeRatesException()
        val entityTag = weakEntityTag(latest.date, latest.rates)
        // Made here: the architecture rules let no function of a controller, also a lambda, take an entity.
        val body = ExchangeRatesResponse(latest)
        return catalogResponses.jsonUnlessKnown(request, entityTag) { body }
    }

    @GetMapping("/history")
    fun getRateHistory(
        @RequestParam("from") from: String?,
        @RequestParam("to") to: String?,
        request: HttpServletRequest,
    ): ResponseEntity<ExchangeRateHistoryResponse> {
        val days =
            exchangeRateService
                .findBetween(from?.let(::parseDay), to?.let(::parseDay))
                .map(::ExchangeRateDayResponse)
        val entityTagParts = days.map { it.describeForEntityTag() }
        return catalogResponses.jsonUnlessKnown(request, weakEntityTag(*entityTagParts.toTypedArray())) {
            ExchangeRateHistoryResponse(BASE_CURRENCY, RATE_SOURCE, days)
        }
    }

    /** Only four digits for the year: [LocalDate.parse] takes more, with a sign. */
    private fun parseDay(text: String): LocalDate =
        text
            .takeIf(DAY::matches)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: throw InvalidInputException("A day is such as 2026-12-28")
}

class NoExchangeRatesException :
    ErrorCodeException("This server has no exchange rates yet", NO_RATES, HttpStatus.NOT_FOUND)
