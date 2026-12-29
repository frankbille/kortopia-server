package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.LineRefusedException
import dk.frankbille.kortopia.server.delivery.RefusedLine
import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.image.CardImage
import dk.frankbille.kortopia.server.image.CardImageId
import dk.frankbille.kortopia.server.image.CardImageRepository
import dk.frankbille.kortopia.server.image.ImageDescription
import dk.frankbille.kortopia.server.image.ImageSize
import dk.frankbille.kortopia.server.image.ImageStore
import dk.frankbille.kortopia.server.web.sha256
import org.springframework.stereotype.Service

private const val BYTES_IN_A_MEGABYTE = 1024 * 1024
private const val LARGEST_FILE = 8L * BYTES_IN_A_MEGABYTE

/** Checks, unpacks and scales the pictures of a delivery, without holding anybody up. */
@Service
class ImagePreparationService(
    private val cardRepository: CardRepository,
    private val cardImageRepository: CardImageRepository,
    private val imageStore: ImageStore,
    private val pictureReader: PictureReader,
) {

    fun prepare(files: List<DeliveredFile>): PreparedImages {
        val cardIds = files.mapNotNull { it.imageId?.cardId }.distinct()
        val presentCardIds = cardRepository.findPresentIds(cardIds.toTypedArray())
        val storedImages = cardImageRepository.findByIdCardIdIn(cardIds).associateBy { it.id }
        val images = mutableListOf<PreparedImage>()
        val thumbnails = HashMap<String, Thumbnail>()
        val tally = DeliveryTally()
        val seenNames = HashSet<String>()
        tally.lineCount = files.size
        files.forEachIndexed { index, file ->
            val lineNumber = index + 1
            try {
                val imageId = file.imageId
                requireInLine(imageId != null) {
                    "The name of a file is its size and card, such as large:en/ex1-001"
                }
                if (!seenNames.add(file.name)) {
                    throw LineRefusedException(LineErrorCode.DUPLICATE, "This is in the delivery already")
                }
                if (imageId.cardId !in presentCardIds) {
                    throw LineRefusedException(LineErrorCode.UNKNOWN_CARD, "There is no such card")
                }
                val small = storedImages[CardImageId(imageId.cardId, ImageSize.SMALL.id)]
                val (image, thumbnail) = prepare(lineNumber, imageId, file, storedImages[imageId], small)
                images.add(image)
                thumbnail?.let { thumbnails[imageId.cardId] = it }
            } catch (refusal: LineRefusedException) {
                tally.refuse(RefusedLine(lineNumber, file.imageId?.cardId, refusal.errorCode, refusal.detail))
            }
        }
        return PreparedImages(images, thumbnails, tally)
    }

    private data class ImageWithThumbnail(
        val image: PreparedImage,
        val thumbnail: Thumbnail?,
    )

    private fun prepare(
        lineNumber: Int,
        imageId: CardImageId,
        file: DeliveredFile,
        storedImage: CardImage?,
        storedSmall: CardImage?,
    ): ImageWithThumbnail {
        requireInLine(file.bytes <= LARGEST_FILE) { "A file may be at most 8 MB" }
        val content = file.read()
        val picture = pictureReader.look(content)
        val description = describe(content, picture, isDerived = false)
        val isLarge = imageId.size == ImageSize.LARGE.id
        val isThumbnailGone =
            isLarge && storedSmall != null && storedSmall.isDerived && !imageStore.exists(storedSmall.sha256)
        var thumbnail: Thumbnail? = null
        // What is there already has been unpacked before.
        if (storedImage?.sha256 != description.sha256 || isThumbnailGone) {
            if (isLarge && storedSmall?.isDerived != false) {
                thumbnail = makeThumbnail(content, picture)
            } else {
                pictureReader.checkContent(content, picture.format)
            }
        }
        return ImageWithThumbnail(PreparedImage(lineNumber, imageId, description, file.read), thumbnail)
    }

    private fun makeThumbnail(
        content: ByteArray,
        picture: Picture,
    ): Thumbnail {
        val thumbnail = pictureReader.makeThumbnail(content, picture.format)
        return Thumbnail(describe(thumbnail, pictureReader.look(thumbnail), isDerived = true), thumbnail)
    }

    private fun describe(
        content: ByteArray,
        picture: Picture,
        isDerived: Boolean,
    ) = ImageDescription(
        sha256 = sha256(content),
        contentType = picture.format.contentType,
        bytes = content.size,
        width = picture.width,
        height = picture.height,
        isDerived = isDerived,
    )
}
