package dk.frankbille.kortopia.server.price

import dk.frankbille.kortopia.server.card.CardIdsInput
import dk.frankbille.kortopia.server.card.CardService
import dk.frankbille.kortopia.server.card.ChangesQuestion
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.feed.UnknownCursorException
import jakarta.validation.Valid
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.validation.annotation.Validated
import java.time.Clock
import java.time.LocalDate

@Service
@Validated
class PriceService(
    private val priceSeriesRepository: PriceSeriesRepository,
    private val pricePointRepository: PricePointRepository,
    private val priceSourceRepository: PriceSourceRepository,
    private val cardService: CardService,
    private val feedService: FeedService,
    private val cursorService: CursorService,
    private val clock: Clock,
) {

    /** The key of a position is the number of the series. */
    fun findChanges(question: ChangesQuestion): PriceChanges {
        val lastRevision = feedService.findLastRevision(FeedName.PRICES)
        val position = cursorService.read(question.scope, question.cursor, lastRevision)
        val rows =
            priceSeriesRepository.findChanges(
                revision = position.revision,
                afterId = seriesIdOf(position),
                lastRevision = lastRevision,
                isAnyLanguage = question.languages.isEmpty(),
                languages = question.languages,
                // One more than asked for, to know whether there is more.
                limit = Limit.of(question.limit + 1),
            )
        val page = rows.take(question.limit)
        val hasMore = rows.size > page.size
        val nextPosition =
            if (hasMore) {
                page.last().let { Position(it.revision, it.id.toString()) }
            } else {
                Position.after(lastRevision)
            }
        return PriceChanges(
            cursor = cursorService.write(question.scope, nextPosition),
            hasMore = hasMore,
            sources = priceSourceRepository.findAllByOrderByIdSourceAscIdCurrencyAsc(),
            prices = page,
        )
    }

    private fun seriesIdOf(position: Position): Int {
        if (position.key.isEmpty()) {
            return 0
        }
        val number = position.key.toLongOrNull() ?: throw UnknownCursorException()
        return number.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    fun findPrices(
        @Valid input: CardIdsInput,
    ): List<PriceSeries> = priceSeriesRepository.findOfCards(input.ids.distinct().toTypedArray())

    fun findPricesOfSet(
        language: String,
        part: String,
    ): List<PriceSeries> = priceSeriesRepository.findOfSet(cardService.requireSet(language, part))

    fun findPricesOfCard(
        language: String,
        part: String,
    ): List<PriceSeries> = priceSeriesRepository.findOfCards(arrayOf(cardService.requireCard(language, part)))

    /** A year back, unless something else is asked for. */
    fun findHistory(
        language: String,
        part: String,
        from: LocalDate?,
        to: LocalDate?,
    ): PriceHistory {
        val firstDate = from ?: LocalDate.now(clock).minusYears(1)
        if (to != null && firstDate > to) {
            throw InvalidInputException("'from' is after 'to'")
        }
        val cardId = cardService.requireCard(language, part)
        val prices =
            pricePointRepository.findHistory(
                cardId = cardId,
                firstDay = firstDate.toEpochDay().toInt(),
                lastDay = to?.toEpochDay()?.toInt() ?: Int.MAX_VALUE,
            )
        return PriceHistory(cardId, prices)
    }
}
