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
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import java.time.Clock

private const val REMOVED_REFUSAL =
    "This card was removed, so its corrections can't be changed here. They are kept, and hold if the card is delivered again."

/**
 * Corrects a single card for an administrator, and takes a correction back. The correction is kept beside what was
 * delivered, field by field, so that a delivery never undoes it: `card.body` stays what the source delivered, and the
 * correction is applied when the card is given out.
 *
 * Everything goes through [FeedService.write], as any other change to a card: the lock is taken before the card is
 * read, so a correction and a delivery at the same moment cannot undo each other. One administrator acts at a time,
 * and a form that was opened before another administrator saved is refused, so that nothing is overwritten unseen. A
 * save that only keeps the corrections leaves the row's number as it is, so a page opened before that save can still
 * take a correction back; no corrected value is lost.
 *
 * A number in the feed is given out only when the card the phones get changes. Saving again without changing a value
 * keeps the corrections and takes what the page showed the source said as their new starting point, so that a change
 * since the page was opened still gives a notice, and taking back a correction that the source agrees with changes
 * nothing the phones get: then no number is asked for, and no phone hears of anything.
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

    /** Saves what the form says. */
    fun correct(
        administrator: ActingAdministrator,
        cardId: String,
        input: CorrectionInput,
    ): CorrectionOutcome =
        transaction.execute {
            administrationService.requireAdministrator(administrator)
            feedService.write(FeedName.CARDS) { change ->
                val delivered = cardRepository.findDeliveredBodyById(cardId) ?: throw CardNotFoundException()
                if (delivered.isRemoved) {
                    throw CorrectionRefusedException(REMOVED_REFUSAL)
                }
                val current = cardCorrectionRepository.findByIdOrNull(cardId)
                if ((current?.revision ?: 0L) != input.seen) {
                    throw CorrectionOverwrittenException()
                }
                val deliveredBody = objectMapper.readTree(delivered.body) as ObjectNode
                val who = administrationService.publicNameOf(administrator)
                val now = clock.millis()
                val before = current?.let { objectMapper.readTree(it.fields) as ObjectNode }
                val result = buildFields(current, deliveredBody, input, who, now)
                if ((before == null && result.isEmpty) || (before != null && result == before)) {
                    // Nothing was changed: nothing is written, no number is asked for, and no phone hears of anything.
                    return@write CorrectionOutcome.NOTHING_CHANGED
                }
                val cardChanged = effectiveTree(deliveredBody, before) != effectiveTree(deliveredBody, result)
                val json = objectMapper.writeValueAsString(result)
                if (cardChanged) {
                    if (current == null) {
                        cardCorrectionRepository.save(CardCorrection(cardId, json, change.revision, now))
                    } else if (result.isEmpty) {
                        cardCorrectionRepository.delete(current)
                    } else {
                        current.change(json, change.revision, now)
                    }
                    cardRepository.raiseRevision(cardId, change.revision, now)
                    cardIndexService.saveCards(
                        mapOf(cardId to cardCorrectionService.effectiveBody(delivered.body, CorrectedFields(result))),
                    )
                    administrationService.recordAction(
                        administrator,
                        CARD_CORRECTED,
                        "$cardId: ${touchedFields(before, result).joinToString(", ")}",
                    )
                } else {
                    // The card the phones get is as it was: only the starting points moved, or a correction the
                    // source agrees with was dropped. The row is written with the number it has, and none is asked
                    // for, so no phone hears of anything. A first correction always changes the card, so there is a
                    // row here.
                    val row = current!!
                    if (result.isEmpty) {
                        cardCorrectionRepository.delete(row)
                    } else {
                        row.change(json, row.revision, now)
                    }
                    administrationService.recordAction(
                        administrator,
                        CARD_CORRECTED,
                        "$cardId: ${changedEntries(before, result).joinToString(", ")}",
                    )
                }
                if (cardChanged) CorrectionOutcome.CARD_CHANGED else CorrectionOutcome.CARD_UNCHANGED
            }
        }

    /** Takes one correction back: a field, or one added version. */
    fun takeBack(
        administrator: ActingAdministrator,
        cardId: String,
        field: String,
        version: String?,
        seen: Long,
    ): CorrectionOutcome =
        transaction.execute {
            administrationService.requireAdministrator(administrator)
            feedService.write(FeedName.CARDS) { change ->
                val delivered = cardRepository.findDeliveredBodyById(cardId) ?: throw CardNotFoundException()
                if (delivered.isRemoved) {
                    throw CorrectionRefusedException(REMOVED_REFUSAL)
                }
                val current = cardCorrectionRepository.findByIdOrNull(cardId)
                if ((current?.revision ?: 0L) != seen) {
                    throw CorrectionOverwrittenException()
                }
                if (current == null) {
                    throw CorrectionRefusedException("There is no correction to take back")
                }
                val before = objectMapper.readTree(current.fields) as ObjectNode
                val result = before.deepCopy()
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
                val deliveredBody = objectMapper.readTree(delivered.body) as ObjectNode
                val cardChanged = effectiveTree(deliveredBody, before) != effectiveTree(deliveredBody, result)
                val now = clock.millis()
                val json = objectMapper.writeValueAsString(result)
                if (cardChanged) {
                    if (result.isEmpty) {
                        cardCorrectionRepository.delete(current)
                    } else {
                        current.change(json, change.revision, now)
                    }
                    cardRepository.raiseRevision(cardId, change.revision, now)
                    cardIndexService.saveCards(
                        mapOf(cardId to cardCorrectionService.effectiveBody(delivered.body, CorrectedFields(result))),
                    )
                } else {
                    // The source agrees with what is taken back: the card the phones get is as it was, so no number
                    // is asked for.
                    if (result.isEmpty) {
                        cardCorrectionRepository.delete(current)
                    } else {
                        current.change(json, current.revision, now)
                    }
                }
                val what = if (field == "versions") "version $version" else field
                administrationService.recordAction(administrator, CARD_CORRECTED, "$cardId: $what taken back")
                if (cardChanged) CorrectionOutcome.CARD_CHANGED else CorrectionOutcome.CARD_UNCHANGED
            }
        }

    /**
     * The corrections as the form wants them. A field that was not touched keeps its correction, if any, and follows
     * the deliveries otherwise, so that a delivery that came in while the page was open is not undone by a stale
     * value. A touched field whose value is the one delivered has no correction; one that differs has the submitted
     * value. A correction that is already there and unchanged keeps who made it and when. Every correction that is
     * kept or made takes what the page showed the source said as its starting point, not what the source says at the
     * moment of saving: a change that came in while the page was open is then still noticed, and saving the page as
     * it is shown says "keep it".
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
            val sourceSaid = checkedSourceValue(field, submitted.source)
            val existing = result.get(field) as? ObjectNode
            val deliveredValue = delivered.get(field)?.takeIf { !it.isNull }?.asString()
            if (submitted.submitted == submitted.original) {
                if (existing != null) {
                    existing.put("source", sourceSaid)
                }
                continue
            }
            val value = checkedValue(field, submitted.submitted)
            when {
                value == deliveredValue -> {
                    result.remove(field)
                }

                existing != null && existing.get("value")?.takeIf { !it.isNull }?.asString() == value -> {
                    existing.put("source", sourceSaid)
                }

                else -> {
                    result.set(field, fieldEntry(value, who, now, sourceSaid))
                }
            }
        }
        val deliveredVersions =
            (delivered.get("versions") as? ArrayNode)?.values()?.map { it.asString() }.orEmpty()
        val sourceVersions = checkedVersions(input.sourceVersions)
        val added = result.get("versions") as? ArrayNode
        if (added != null) {
            for (entry in added) {
                putVersionsBaseline(entry as ObjectNode, sourceVersions)
            }
        }
        val addVersion = input.addVersion.ifEmpty { null }
        if (addVersion != null) {
            checked { checkVersion(addVersion) }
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
            array.add(versionEntry(addVersion, who, now, sourceVersions))
        }
        return result
    }

    /** What the app gets with those corrections, to compare with what it got before. */
    private fun effectiveTree(
        delivered: ObjectNode,
        fields: ObjectNode?,
    ): ObjectNode {
        val body = delivered.deepCopy()
        if (fields != null && !fields.isEmpty) {
            CorrectedFields(fields).applyTo(body)
        }
        return body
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

    /**
     * What the page showed the source said for the field, with the same limit as the field itself. Empty means that
     * the source said nothing, which a delivery may also say for every field but the name.
     */
    private fun checkedSourceValue(
        field: String,
        raw: String,
    ): String? =
        checked {
            when (field) {
                "name" -> checkOptionalText(field, raw, LONGEST_NAME)
                "number" -> checkOptionalText(field, raw, LONGEST_NUMBER)
                "printed" -> checkOptionalText(field, raw, LONGEST_PRINTED)
                "rarity" -> checkOptionalText(field, raw, LONGEST_RARITY)
                "illustrator" -> checkOptionalText(field, raw, LONGEST_NAME)
                "category" -> checkOptionalText(field, raw, LONGEST_RARITY)
                else -> throw CorrectionRefusedException("There is no field called '$field'")
            }
        }

    /** The versions the page showed the source had, checked like a delivery checks them. */
    private fun checkedVersions(raw: String): List<String> {
        val node =
            try {
                objectMapper.readTree(raw)
            } catch (broken: JacksonException) {
                throw CorrectionRefusedException("The versions the page showed are not readable")
            }
        if (node !is ArrayNode || node.any { !it.isString }) {
            throw CorrectionRefusedException("The versions the page showed are not a list of names")
        }
        val versions = node.values().map { it.asString() }
        checked { versions.forEach { checkVersion(it) } }
        if (versions.size > MOST_VERSIONS) {
            throw CorrectionRefusedException("'versions' may have at most $MOST_VERSIONS")
        }
        return versions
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
        source: String?,
    ): ObjectNode =
        objectMapper
            .createObjectNode()
            .put("value", value)
            .put("who", who)
            .put("at", at)
            .put("source", source)

    private fun versionEntry(
        version: String,
        who: String,
        at: Long,
        source: List<String>,
    ): ObjectNode {
        val entry =
            objectMapper
                .createObjectNode()
                .put("version", version)
                .put("who", who)
                .put("at", at)
        putVersionsBaseline(entry, source)
        return entry
    }

    /** What the source had, as the new starting point of a correction that is kept. */
    private fun putVersionsBaseline(
        entry: ObjectNode,
        deliveredVersions: List<String>,
    ) {
        val baseline = entry.putArray("source")
        deliveredVersions.forEach(baseline::add)
    }

    /** The fields whose value this action changed, for the list of what administrators did. */
    private fun touchedFields(
        before: ObjectNode?,
        after: ObjectNode,
    ): List<String> =
        (CORRECTABLE_FIELDS + "versions").filter { field ->
            if (field == "versions") {
                addedVersionNames(before?.get("versions")) != addedVersionNames(after.get("versions"))
            } else {
                before?.get(field)?.get("value") != after.get(field)?.get("value")
            }
        }

    /**
     * The fields whose correction entry this save changed in any way, value or starting point, for the list of what
     * administrators did when the card the phones get didn't change.
     */
    private fun changedEntries(
        before: ObjectNode?,
        after: ObjectNode,
    ): List<String> = (CORRECTABLE_FIELDS + "versions").filter { field -> before?.get(field) != after.get(field) }

    private fun addedVersionNames(node: JsonNode?): List<String> =
        (node as? ArrayNode)
            ?.values()
            ?.map { (it as ObjectNode).get("version")?.asString().orEmpty() }
            .orEmpty()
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
