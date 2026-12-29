package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.image.CardImage
import dk.frankbille.kortopia.server.image.CardImageId
import dk.frankbille.kortopia.server.image.ImageDescription
import dk.frankbille.kortopia.server.image.ImageSize
import dk.frankbille.kortopia.server.image.ImageStore

/** Puts files in the store, and collects the rows that will mention them. */
class ImageChanges(
    private val imageStore: ImageStore,
    private val storedImages: Map<CardImageId, CardImage>,
    /** Files that may be left without a row: those that are written now, if nothing is saved, and those replaced. */
    private val unsureFiles: MutableSet<String>,
) {

    val descriptions = LinkedHashMap<CardImageId, ImageDescription>()

    fun save(
        image: PreparedImage,
        tally: DeliveryTally,
    ) {
        val stored = storedImages[image.id]
        if (stored?.sha256 == image.description.sha256) {
            // Does nothing, unless the file was lost.
            if (!imageStore.exists(stored.sha256)) {
                imageStore.write(stored.sha256, image.read())
            }
            tally.unchanged++
            return
        }
        if (stored == null) {
            tally.added++
        } else {
            tally.changed++
        }
        put(image.id, image.description, image.read())
    }

    /** After all files, as a small one in the same delivery wins over the one the server made. */
    fun saveThumbnail(
        cardId: String,
        thumbnail: Thumbnail,
    ) {
        val id = CardImageId(cardId, ImageSize.SMALL.id)
        val stored = storedImages[id]
        when {
            id in descriptions || stored?.isDerived == false -> {
                return
            }

            stored?.sha256 == thumbnail.description.sha256 -> {
                imageStore.write(stored.sha256, thumbnail.content)
            }

            else -> {
                put(id, thumbnail.description, thumbnail.content)
            }
        }
    }

    private fun put(
        id: CardImageId,
        description: ImageDescription,
        content: ByteArray,
    ) {
        unsureFiles.add(description.sha256)
        imageStore.write(description.sha256, content)
        storedImages[id]?.let { unsureFiles.add(it.sha256) }
        descriptions[id] = description
    }
}
