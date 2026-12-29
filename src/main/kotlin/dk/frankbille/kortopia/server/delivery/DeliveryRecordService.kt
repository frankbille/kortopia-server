package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryKind.IMAGES
import dk.frankbille.kortopia.server.exceptions.ErrorCode.FAILED
import dk.frankbille.kortopia.server.exceptions.ErrorCode.TOO_LARGE
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.web.RequestTooLargeException
import dk.frankbille.kortopia.server.web.safeText
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Limit
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionOperations
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val OUTCOME_SAVED = "saved"
private const val OUTCOME_INTERRUPTED = "interrupted"
private const val LONGEST_KEY_NAME = 100
private const val LONGEST_DETAIL = 200
private const val LONGEST_ITEM = 120
private const val MOST_CAUSES = 10
private const val MOST_REFUSED = 100
private const val MOST_RECORDS = 10_000
private const val RECORDS_BETWEEN_CLEANUPS = 500
private val PAUSE_BETWEEN_REQUESTS = Duration.ofMinutes(10)
private val LONGEST_RECORD = Duration.ofDays(1)
private val KEPT_FOR = Duration.ofDays(365)

/** Something long without spaces is no name, and may be a secret. */
private val LONG_WORD = Regex("[\\w+/=-]{24,}")

/**
 * Remembers each delivery, for the backoffice.
 *
 * One that is saved is written in its own transaction, so that it costs no other, and is there exactly when what it
 * brought is. One where nothing is saved is written afterwards.
 *
 * Pictures come one or a few in each request, and an import has tens of thousands. So a request with pictures is added to
 * the record of the one before it, if that was by the same key with the same outcome at most [PAUSE_BETWEEN_REQUESTS]
 * ago, and the record isn't older than [LONGEST_RECORD].
 */
@Service
class DeliveryRecordService(
    private val deliveryRecordRepository: DeliveryRecordRepository,
    private val refusedLineRecordRepository: RefusedLineRecordRepository,
    private val transaction: TransactionOperations,
    private val clock: Clock,
) {

    private val writtenRecords = AtomicInteger()

    /** In the transaction of the delivery. */
    @Transactional(propagation = MANDATORY)
    fun recordSaved(
        delivery: IncomingDelivery,
        result: DeliveryResult,
    ) = record(delivery, OUTCOME_SAVED, result)

    /** After that. */
    fun recordNotSaved(
        delivery: IncomingDelivery,
        result: DeliveryResult,
    ) = recordAfterwards { record(delivery, result.objection?.code ?: FAILED.code, result) }

    /** It couldn't be read, or something went wrong. */
    fun recordFailure(
        delivery: IncomingDelivery,
        failure: Exception,
    ) = recordAfterwards {
        val causes =
            generateSequence<Throwable>(failure) { it.cause }
                .take(MOST_CAUSES)
                .toList()
        val refusal =
            causes
                .filterIsInstance<ErrorCodeException>()
                .firstOrNull()
        val outcome =
            when {
                refusal != null -> refusal.errorCode.code
                causes.any { it is RequestTooLargeException } -> TOO_LARGE.code
                causes.any { it is IOException } -> OUTCOME_INTERRUPTED
                else -> FAILED.code
            }
        record(delivery, outcome, DeliveryResult(), refusal?.detail)
    }

    /** Those older than a year, and more than anybody has use for: a program that has gone wrong can send very many. */
    @Transactional
    fun deleteOldRecords() {
        deliveryRecordRepository.deleteOlderThan(clock.millis() - KEPT_FOR.toMillis())
        deliveryRecordRepository
            .findBeginningsNewestFirst(PageRequest.of(MOST_RECORDS - 1, 1))
            .firstOrNull()
            ?.let(deliveryRecordRepository::deleteOlderThan)
    }

    /** It never makes anything fail: the sender has to get the answer. */
    private fun recordAfterwards(work: () -> Unit) {
        try {
            transaction.executeWithoutResult { work() }
        } catch (failure: Exception) {
            log.warn(
                "A delivery where nothing was saved couldn't be remembered: {}",
                failure.javaClass.simpleName,
            )
        }
    }

    private fun record(
        delivery: IncomingDelivery,
        outcome: String,
        result: DeliveryResult,
        note: String? = null,
    ) {
        val lastRecordId = if (delivery.kind == IMAGES) addToLastRecord(delivery, outcome, result) else null
        val refusedBefore = lastRecordId?.let { deliveryRecordRepository.findRefused(it) - result.refusedCount } ?: 0
        val recordId = lastRecordId ?: addRecord(delivery, outcome, result, note)
        val refusedLines = result.refusedLines.take(MOST_REFUSED - refusedBefore.coerceAtMost(MOST_REFUSED))
        refusedLineRecordRepository.saveAll(
            refusedLines.mapIndexed { index, refusedLine ->
                RefusedLineRecord(
                    id = RefusedLineRecordId(recordId, refusedBefore + index + 1),
                    line = refusedLine.lineNumber,
                    item = refusedLine.itemId?.let { safeText(it, LONGEST_ITEM) },
                    code = refusedLine.errorCode.code,
                    // The name of a field can be in it, which is text from the line.
                    detail = safeText(refusedLine.detail, LONGEST_DETAIL).replace(LONG_WORD, "…"),
                )
            },
        )
    }

    private fun addRecord(
        delivery: IncomingDelivery,
        outcome: String,
        result: DeliveryResult,
        note: String?,
    ): String {
        val now = clock.millis()
        val record =
            DeliveryRecord(
                id = UUID.randomUUID().toString(),
                kind = delivery.kind.id,
                about = delivery.about,
                keyId = delivery.deliverer.syncKeyId,
                keyName = safeText(delivery.deliverer.syncKeyName, LONGEST_KEY_NAME),
                beganAt = minOf(delivery.deliverer.requestedAt, now),
                endedAt = now,
                requests = 1,
                outcome = outcome,
                note = note?.let { safeText(it, LONGEST_DETAIL) },
                added = result.added,
                changed = result.changed,
                unchanged = result.unchanged,
                removed = result.removed,
                refused = result.refusedCount,
            )
        deliveryRecordRepository.save(record)
        // Between the hours too: a program that has gone wrong can send very many.
        if (writtenRecords.incrementAndGet() % RECORDS_BETWEEN_CLEANUPS == 0) {
            deleteOldRecords()
        }
        return record.id
    }

    /** The id of the record it was added to, or null when there is none that fits. */
    private fun addToLastRecord(
        delivery: IncomingDelivery,
        outcome: String,
        result: DeliveryResult,
    ): String? {
        val now = clock.millis()
        val recordId =
            deliveryRecordRepository
                .findIdsNewestFirst(
                    kind = delivery.kind.id,
                    keyId = delivery.deliverer.syncKeyId,
                    outcome = outcome,
                    beganAfter = now - LONGEST_RECORD.toMillis(),
                    endedSince = now - PAUSE_BETWEEN_REQUESTS.toMillis(),
                    limit = Limit.of(1),
                ).firstOrNull()
                ?: return null
        val updatedRecords =
            deliveryRecordRepository.addRequest(
                id = recordId,
                endedAt = now,
                added = result.added,
                changed = result.changed,
                unchanged = result.unchanged,
                removed = result.removed,
                refused = result.refusedCount,
            )
        return recordId.takeIf { updatedRecords == 1 }
    }

    private companion object {

        val log = LoggerFactory.getLogger(DeliveryRecordService::class.java)!!
    }
}
