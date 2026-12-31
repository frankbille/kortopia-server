package dk.frankbille.kortopia.server.card.correction

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType.CARD_CORRECTED
import dk.frankbille.kortopia.server.card.CORRECTABLE_FIELDS
import dk.frankbille.kortopia.server.card.CardCorrection
import dk.frankbille.kortopia.server.card.CardCorrectionRepository
import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.card.CardNotFoundException
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CorrectedFields
import dk.frankbille.kortopia.server.card.LONGEST_NAME
import dk.frankbille.kortopia.server.card.LONGEST_NUMBER
import dk.frankbille.kortopia.server.card.LONGEST_PRINTED
import dk.frankbille.kortopia.server.card.LONGEST_RARITY
import dk.frankbille.kortopia.server.card.MOST_VERSIONS
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.delivery.LineRefusedException
import dk.frankbille.kortopia.server.delivery.checkOptionalText
import dk.frankbille.kortopia.server.delivery.checkText
import dk.frankbille.kortopia.server.delivery.checkVersion
import dk.frankbille.kortopia.server.exceptions.ErrorCode.INVALID
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.session.ActingAdministrator
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import java.time.Clock

/**
 * Corrects a single card for an administrator, and takes a correction back. The correction is kept beside what was
 * delivered, field by field, so that a delivery never undoes it: `card.body` stays what the source delivered, and the
 * correction is applied when the card is given out.
 *
 * Everything goes through [FeedService.write], as any other change to a card: the lock is taken before the card is
 * read, so a correction and a delivery at the same moment cannot undo each other. One administrator acts at a time,
 * and a form that was opened before another administrator saved is refused, so that nothing is overwritten unseen.
 */
@Service
class CardCorrectionWriteService(
    private val administrationService: AdministrationService,
    private val cardRepository: CardRepository,
    private val cardCorrectionRepository: CardCorrectionRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val cardIndexService: CardIndexService,
    private val feedService: FeedService,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
    private val transaction: TransactionOperations,
) {

    /** Saves what the form says. True when anything changed; false when the card already was as the form says. */
    fun correct(
        administrator: ActingAdministrator,
        cardId: String,
        input: CorrectionInput,
    ): Boolean =
        transaction.execute {
            administrationService.requireAdministrator(administrator)
            feedService.write(FeedName.CARDS) { change ->
                val deliveredBody = cardRepository.findBodyById(cardId) ?: throw CardNotFoundException()
                val current = cardCorrectionRepository.findByIdOrNull(cardId)
                if ((current?.revision ?: 0L) != input.seen) {
                    throw CorrectionOverwrittenException()
                }
                val delivered = objectMapper.readTree(deliveredBody) as ObjectNode
                val who = administrationService.publicNameOf(administrator)
                val now = clock.millis()
                val result = buildFields(current, delivered, input, who, now)
                val before = current?.let { objectMapper.readTree(it.fields) as ObjectNode }
                if ((before == null && result.isEmpty) || (before != null && result == before)) {
                    // Nothing was changed: no number is asked for, and no phone hears of anything.
                    return@write false
                }
                val json = objectMapper.writeValueAsString(result)
                if (current == null) {
                    cardCorrectionRepository.save(CardCorrection(cardId, json, change.revision, now))
                } else if (result.isEmpty) {
                    cardCorrectionRepository.delete(current)
                } else {
                    current.change(json, change.revision, now)
                }
                cardRepository.raiseRevision(cardId, change.revision, now)
                cardIndexService.saveCards(
                    mapOf(cardId to cardCorrectionService.effectiveBody(deliveredBody, CorrectedFields(result))),
                )
                administrationService.recordAction(
                    administrator,
                    CARD_CORRECTED,
                    "$cardId: ${touchedFields(before, result).joinToString(", ")}",
                )
                true
            }
        }

    /** Takes one correction back: a field, or one added version. */
    fun takeBack(
        administrator: ActingAdministrator,
        cardId: String,
        field: String,
        version: String?,
        seen: Long,
    ) {
        transaction.executeWithoutResult {
            administrationService.requireAdministrator(administrator)
            feedService.write(FeedName.CARDS) { change ->
                val deliveredBody = cardRepository.findBodyById(cardId) ?: throw CardNotFoundException()
                val current = cardCorrectionRepository.findByIdOrNull(cardId)
                if ((current?.revision ?: 0L) != seen) {
                    throw CorrectionOverwrittenException()
                }
                if (current == null) {
                    throw CorrectionRefusedException("There is no correction to take back")
                }
                val result = objectMapper.readTree(current.fields) as ObjectNode
                if (field == "versions") {
                    val added = result.get("versions") as? ArrayNode
                    var removed = false
                    if (added != null) {
                        for (index in added.size() - 1 downTo 0) {
                            if ((added.get(index) as ObjectNode).get("version")?.asString() == version) {
                                added.remove(index)
                                removed = true
                            }
                        }
                    }
                    if (!removed) {
                        throw CorrectionRefusedException("That version is not added")
                    }
                    if (added?.isEmpty == true) {
                        result.remove("versions")
                    }
                } else {
                    if (field !in CORRECTABLE_FIELDS) {
                        throw CorrectionRefusedException("There is no field called '$field'")
                    }
                    if (!result.has(field)) {
                        throw CorrectionRefusedException("That field is not corrected")
                    }
                    result.remove(field)
                }
                val now = clock.millis()
                if (result.isEmpty) {
                    cardCorrectionRepository.delete(current)
                } else {
                    current.change(objectMapper.writeValueAsString(result), change.revision, now)
                }
                cardRepository.raiseRevision(cardId, change.revision, now)
                cardIndexService.saveCards(
                    mapOf(cardId to cardCorrectionService.effectiveBody(deliveredBody, CorrectedFields(result))),
                )
                val what = if (field == "versions") "version $version" else field
                administrationService.recordAction(administrator, CARD_CORRECTED, "$cardId: $what taken back")
            }
        }
    }

    /**
     * The corrections as the form wants them. A field that was not touched keeps its correction, if any, and follows
     * the deliveries otherwise, so that a delivery that came in while the page was open is not undone by a stale
     * value. A touched field whose value is the one delivered has no correction; one that differs has the submitted
     * value. A correction that is already there and unchanged keeps who made it and when.
     */
    private fun buildFields(
        current: CardCorrection?,
        delivered: ObjectNode,
        input: CorrectionInput,
        who: String,
        now: Long,
    ): ObjectNode {
        val result = current?.let { objectMapper.readTree(it.fields) as ObjectNode } ?: objectMapper.createObjectNode()
        for (field in CORRECTABLE_FIELDS) {
            val submitted = input.field(field)
            if (submitted.submitted == submitted.original) {
                continue
            }
            val value = checkedValue(field, submitted.submitted)
            val deliveredValue = delivered.get(field)?.takeIf { !it.isNull }?.asString()
            val existing = result.get(field) as? ObjectNode
            when {
                value == deliveredValue -> result.remove(field)
                existing != null && existing.get("value")?.takeIf { !it.isNull }?.asString() == value -> Unit
                else -> result.set(field, fieldEntry(value, who, now))
            }
        }
        val addVersion = input.addVersion.ifEmpty { null }
        if (addVersion != null) {
            checked { checkVersion(addVersion) }
            val deliveredVersions = (delivered.get("versions") as? ArrayNode)?.values()?.map { it.asString() }.orEmpty()
            val added = result.get("versions") as? ArrayNode
            val isAlreadyThere =
                addVersion in deliveredVersions ||
                    added?.any { (it as ObjectNode).get("version")?.asString() == addVersion } == true
            if (isAlreadyThere) {
                throw CorrectionRefusedException("That version is there already")
            }
            if (deliveredVersions.size + (added?.size() ?: 0) + 1 > MOST_VERSIONS) {
                throw CorrectionRefusedException("'versions' may have at most $MOST_VERSIONS")
            }
            val array = added ?: result.putArray("versions")
            array.add(versionEntry(addVersion, who, now))
        }
        return result
    }

    /** The same rules as a delivery has for the field. Null means that the field is to be empty. */
    private fun checkedValue(
        field: String,
        raw: String,
    ): String? =
        checked {
            when (field) {
                "name" -> checkText(field, raw, LONGEST_NAME, shortest = 1)
                "number" -> checkText(field, raw, LONGEST_NUMBER, shortest = 1)
                "printed" -> checkOptionalText(field, raw, LONGEST_PRINTED)
                "rarity" -> checkOptionalText(field, raw, LONGEST_RARITY)
                "illustrator" -> checkOptionalText(field, raw, LONGEST_NAME)
                "category" -> checkOptionalText(field, raw, LONGEST_RARITY)
                else -> throw CorrectionRefusedException("There is no field called '$field'")
            }
        }

    private fun <T> checked(block: () -> T): T =
        try {
            block()
        } catch (refused: LineRefusedException) {
            throw CorrectionRefusedException(refused.detail)
        }

    private fun fieldEntry(
        value: String?,
        who: String,
        at: Long,
    ): ObjectNode =
        objectMapper
            .createObjectNode()
            .put("value", value)
            .put("who", who)
            .put("at", at)

    private fun versionEntry(
        version: String,
        who: String,
        at: Long,
    ): ObjectNode =
        objectMapper
            .createObjectNode()
            .put("version", version)
            .put("who", who)
            .put("at", at)

    /** The fields that this action changed, for the list of what administrators did. */
    private fun touchedFields(
        before: ObjectNode?,
        after: ObjectNode,
    ): List<String> = (CORRECTABLE_FIELDS + "versions").filter { field -> before?.get(field) != after.get(field) }
}

class CorrectionRefusedException(
    detail: String,
) : ErrorCodeException(detail, INVALID, HttpStatus.BAD_REQUEST)

class CorrectionOverwrittenException :
    ErrorCodeException(
        "Nothing was saved: another administrator corrected this card meanwhile. " +
            "What they did is shown here; decide again.",
        INVALID,
        HttpStatus.CONFLICT,
    )
