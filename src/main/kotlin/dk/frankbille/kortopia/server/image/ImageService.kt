package dk.frankbille.kortopia.server.image

import dk.frankbille.kortopia.server.card.joinCatalogId
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

@Service
class ImageService(
    private val cardImageRepository: CardImageRepository,
) {

    fun findImage(
        language: String,
        card: String,
        size: String,
        isRemovedToo: Boolean,
    ): CardImage {
        val cardId = joinCatalogId(language, card) ?: throw ImageNotFoundException()
        val imageSize = ImageSize.find(size) ?: throw ImageNotFoundException()
        return cardImageRepository.findImage(CardImageId(cardId, imageSize.id), isRemovedToo)
            ?: throw ImageNotFoundException()
    }
}

class ImageNotFoundException : ErrorCodeException("There is no such picture", NOT_FOUND, HttpStatus.NOT_FOUND)
