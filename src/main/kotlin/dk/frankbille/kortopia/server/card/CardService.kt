package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.feed.UnknownCursorException
import dk.frankbille.kortopia.server.web.StoredJson
import jakarta.validation.Valid
import org.springframework.data.domain.Limit
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.validation.annotation.Validated
import tools.jackson.databind.ObjectMapper

private const val SETS_COME_FIRST = "0"
private const val CARDS_COME_LAST = "1"
private const val NO_CHARACTER = '\u0000'

@Service
@Validated
class CardService(
    private val cardSetRepository: CardSetRepository,
    private val cardRepository: CardRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val feedService: FeedService,
    private val cursorService: CursorService,
    private val objectMapper: ObjectMapper,
) {

    /** Within one change all sets come first, then all cards. The key of a position says which of the two, and the id. */
    fun findChanges(question: ChangesQuestion): CatalogChanges {
        val lastRevision = feedService.findLastRevision(FeedName.CARDS)
        val position = cursorService.read(question.scope, question.cursor, lastRevision)
        val isPastSets = position.key.startsWith(CARDS_COME_LAST)
        val isRightKey = position.key.isEmpty() || isPastSets || position.key.startsWith(SETS_COME_FIRST)
        if (!isRightKey || NO_CHARACTER in position.key) {
            throw UnknownCursorException()
        }
        val afterId = position.key.drop(1)
        // A phone that begins has nothing to remove.
        val isWithRemoved = !question.cursor.isNullOrEmpty()
        // One more than asked for, to know whether there is more.
        val limit = Limit.of(question.limit + 1)

        val sets =
            cardSetRepository.findChanges(
                revision = if (isPastSets) position.revision + 1 else position.revision,
                afterId = if (isPastSets) "" else afterId,
                lastRevision = lastRevision,
                isWithRemoved = isWithRemoved,
                isAnyLanguage = question.languages.isEmpty(),
                languages = question.languages,
                limit = limit,
            )
        val changedCards =
            cardRepository.findChanges(
                revision = position.revision,
                afterId = if (isPastSets) afterId else "",
                lastRevision = lastRevision,
                isWithRemoved = isWithRemoved,
                isAnyLanguage = question.languages.isEmpty(),
                languages = question.languages,
                limit = limit,
            )
        val corrections = cardCorrectionService.findFor(changedCards.map { it.id }.toTypedArray())
        val cards =
            changedCards.map { card ->
                val body = cardCorrectionService.effectiveBody(card.id, card.body, corrections)
                val json = if (card.isRemoved) null else StoredJson(cardJson(body, card.smallImage, card.largeImage))
                CatalogChange(card.revision, isCard = true, card.id, json)
            }

        // Both are in order already, and a stable sort keeps the order of the ids as the database has it.
        val changes = (sets + cards).sortedWith(compareBy<CatalogChange> { it.revision }.thenBy { it.isCard })
        val page = changes.take(question.limit)
        val hasMore = changes.size > page.size
        val nextPosition = if (hasMore) positionOf(page.last()) else Position.after(lastRevision)
        return CatalogChanges(cursorService.write(question.scope, nextPosition), hasMore, page)
    }

    private fun positionOf(change: CatalogChange) =
        Position(change.revision, (if (change.isCard) CARDS_COME_LAST else SETS_COME_FIRST) + change.id)

    fun findVersionOfSets(languages: List<String>): ContentVersion =
        cardSetRepository.findVersion(languages.isEmpty(), languages)

    /** The newest first. */
    fun findSets(languages: List<String>): List<StoredJson> {
        val sets = cardSetRepository.findPresent(languages.isEmpty(), languages)
        val releaseDates = sets.associate { it.id to releaseDateOf(it) }
        return sets
            .sortedWith(compareByDescending<CardSet> { releaseDates[it.id] }.thenBy { it.id })
            .map { StoredJson(it.body) }
    }

    private fun releaseDateOf(cardSet: CardSet): String =
        objectMapper
            .readTree(cardSet.body)
            .get("releaseDate")
            ?.asString()
            .orEmpty()

    fun getSet(
        language: String,
        part: String,
    ): CardSet =
        joinCatalogId(language, part)
            ?.let(cardSetRepository::findByIdAndIsRemovedFalse)
            ?: throw CardSetNotFoundException()

    fun findVersionOfCardsIn(setId: String): ContentVersion = cardRepository.findVersionOfSet(setId)

    fun findCardsIn(setId: String): List<CardContent> = withCorrections(cardRepository.findContentOfSet(setId))

    /** The card as the app gets it: what was delivered, with the corrections applied. */
    fun getCard(
        language: String,
        part: String,
    ): String {
        val card =
            joinCatalogId(language, part)
                ?.let(cardRepository::findByIdAndIsRemovedFalse)
                ?: throw CardNotFoundException()
        val corrections = cardCorrectionService.findFor(arrayOf(card.id))
        val body = cardCorrectionService.effectiveBody(card.id, card.body, corrections)
        return cardJson(body, card.smallImage, card.largeImage, card.details)
    }

    fun findCards(
        @Valid input: CardIdsInput,
    ): List<CardContent> = withCorrections(cardRepository.findContent(input.ids.distinct().toTypedArray()))

    /** The contents with the corrections applied, so that the app and the pages see what an administrator corrected. */
    private fun withCorrections(contents: List<CardContent>): List<CardContent> {
        if (contents.isEmpty()) {
            return contents
        }
        val corrections = cardCorrectionService.findFor(contents.map { it.id }.toTypedArray())
        return contents.map { content ->
            content.withBody(cardCorrectionService.effectiveBody(content.id, content.body, corrections))
        }
    }

    /** The id of a set that is there. */
    fun requireSet(
        language: String,
        part: String,
    ): String =
        joinCatalogId(language, part)
            ?.takeIf(cardSetRepository::existsByIdAndIsRemovedFalse)
            ?: throw CardSetNotFoundException()

    /** The id of a card that is there. */
    fun requireCard(
        language: String,
        part: String,
    ): String =
        joinCatalogId(language, part)
            ?.takeIf(cardRepository::existsByIdAndIsRemovedFalse)
            ?: throw CardNotFoundException()
}

class CardSetNotFoundException : ErrorCodeException("There is no such set", NOT_FOUND, HttpStatus.NOT_FOUND)

class CardNotFoundException : ErrorCodeException("There is no such card", NOT_FOUND, HttpStatus.NOT_FOUND)
