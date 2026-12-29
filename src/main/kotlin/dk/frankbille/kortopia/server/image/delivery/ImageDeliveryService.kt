package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.delivery.DeliveryKind
import dk.frankbille.kortopia.server.delivery.DeliveryResult
import dk.frankbille.kortopia.server.delivery.DeliveryRules
import dk.frankbille.kortopia.server.delivery.DeliveryService
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.DeliveryTooLargeException
import dk.frankbille.kortopia.server.delivery.IncomingDelivery
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.RefusedLine
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.image.CardImage
import dk.frankbille.kortopia.server.image.CardImageRepository
import dk.frankbille.kortopia.server.image.ImageSize
import dk.frankbille.kortopia.server.image.ImageStore
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private const val MOST_FILES = 200
private const val ROWS_READ_AT_ONCE = 5000

@Service
class ImageDeliveryService(
    private val deliveryService: DeliveryService,
    private val imagePreparationService: ImagePreparationService,
    private val cardRepository: CardRepository,
    private val cardImageRepository: CardImageRepository,
    private val imageStore: ImageStore,
    private val clock: Clock,
) {

    /**
     * Between writing a file and saving the row that mentions it, nobody else may delete files that aren't mentioned.
     */
    private val files = ReentrantLock()

    fun deliverImages(
        deliverer: Deliverer,
        contentType: String?,
        readFiles: () -> List<DeliveredFile>,
        isStrict: Boolean,
    ): DeliveryResult =
        deliveryService.receive(DeliveryKind.IMAGES, deliverer) { delivery ->
            if (contentType?.lowercase()?.startsWith("multipart/form-data") != true) {
                throw InvalidInputException("Send the files as multipart/form-data")
            }
            val deliveredFiles = readFiles()
            if (deliveredFiles.size > MOST_FILES) {
                throw DeliveryTooLargeException("At most 200 files in a request")
            }
            val preparedImages = imagePreparationService.prepare(deliveredFiles)
            files.withLock { save(delivery, preparedImages, DeliveryRules(isStrict)) }
        }

    private fun save(
        delivery: IncomingDelivery,
        preparedImages: PreparedImages,
        rules: DeliveryRules,
    ): DeliveryResult {
        val unsureFiles = HashSet<String>()
        try {
            return deliveryService.save(delivery, FeedName.CARDS, rules) { change, tally ->
                tally.lineCount = preparedImages.tally.lineCount
                saveImages(preparedImages, change, tally, unsureFiles)
                preparedImages.tally.moveRefusedTo(tally)
            }
        } finally {
            deleteUnusedFiles(unsureFiles)
        }
    }

    private fun saveImages(
        preparedImages: PreparedImages,
        change: Change,
        tally: DeliveryTally,
        unsureFiles: MutableSet<String>,
    ) {
        val cardIds = preparedImages.images.map { it.id.cardId }.distinct()
        val presentCardIds = cardRepository.findPresentIds(cardIds.toTypedArray())
        val storedImages = cardImageRepository.findByIdCardIdIn(cardIds).associateBy { it.id }
        val changes = ImageChanges(imageStore, storedImages, unsureFiles)
        val (goodImages, orphans) = preparedImages.images.partition { it.id.cardId in presentCardIds }
        for (orphan in orphans) {
            tally.refuse(
                RefusedLine(orphan.lineNumber, orphan.id.cardId, LineErrorCode.UNKNOWN_CARD, "There is no such card"),
            )
        }
        for (image in goodImages) {
            changes.save(image, tally)
        }
        for (image in goodImages.filter { it.id.size == ImageSize.LARGE.id }) {
            preparedImages.thumbnails[image.id.cardId]?.let { changes.saveThumbnail(image.id.cardId, it) }
        }
        if (changes.descriptions.isEmpty()) {
            return
        }
        val now = clock.millis()
        for ((id, description) in changes.descriptions) {
            storedImages[id]
                ?.replace(description, now)
                ?: cardImageRepository.save(CardImage(id, description, now))
        }
        val changedCardIds =
            changes.descriptions.keys
                .map { it.cardId }
                .distinct()
        cardImageRepository.updateCards(changedCardIds, change.revision, now)
    }

    private fun deleteUnusedFiles(checksums: Set<String>) {
        if (checksums.isNotEmpty()) {
            val usedFiles = cardImageRepository.findUsedFiles(checksums)
            (checksums - usedFiles).forEach(imageStore::delete)
        }
    }

    /** All pictures whose file is there, read a part at a time while somebody takes them. */
    fun readImages(): Sequence<DeliveredImageResponse> =
        generateSequence(findAfter("", "")) { images ->
            if (images.size < ROWS_READ_AT_ONCE) {
                null
            } else {
                images.last().id.let { findAfter(it.cardId, it.size) }
            }
        }.flatten()
            .filter { imageStore.exists(it.sha256) }
            .map(::DeliveredImageResponse)

    private fun findAfter(
        cardId: String,
        size: String,
    ): List<CardImage> = cardImageRepository.findAfter(cardId, size, Limit.of(ROWS_READ_AT_ONCE))
}
