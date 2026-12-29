package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.LineRefusedException

private const val BITS_IN_A_BYTE = 8
private const val BYTE_MASK = 0xFFL
private const val LENGTH_OF_A_NAME = 4
private const val LENGTH_OF_A_HEADER = 8
private const val START_OF_PARTS = 12
private const val BITS_OF_A_SIZE = 14
private const val SIZE_MASK = 0x3FFFL

/**
 * A WebP file can say one size at the start and hold a picture of another, which would be unpacked in full. So each
 * part's own size is checked too, and a file that is shorter than it says is cut off.
 */
class WebpChecker(
    private val content: ByteArray,
) {

    fun check() {
        val end = readNumber(LENGTH_OF_A_NAME, 4) + LENGTH_OF_A_HEADER
        if (end > content.size) {
            throw notAnImage()
        }
        var place = START_OF_PARTS
        while (place + LENGTH_OF_A_HEADER <= end) {
            val length = readNumber(place + LENGTH_OF_A_NAME, 4)
            if (length > end - place - LENGTH_OF_A_HEADER) {
                throw notAnImage()
            }
            val data = place + LENGTH_OF_A_HEADER
            checkPart(String(content, place, LENGTH_OF_A_NAME, Charsets.ISO_8859_1), data)
            // A part with an odd length has a byte more, so that the next one begins at an even place.
            place = data + length.toInt() + (length.toInt() and 1)
        }
    }

    private fun checkPart(
        name: String,
        data: Int,
    ) {
        when (name) {
            "VP8 " -> {
                PictureRules.checkSize(
                    width = (readNumber(data + 6, 2) and SIZE_MASK).toInt(),
                    height = (readNumber(data + 8, 2) and SIZE_MASK).toInt(),
                )
            }

            "VP8L" -> {
                val bits = readNumber(data + 1, 4)
                PictureRules.checkSize(
                    width = (bits and SIZE_MASK).toInt() + 1,
                    height = ((bits shr BITS_OF_A_SIZE) and SIZE_MASK).toInt() + 1,
                )
            }

            "ANIM", "ANMF" -> {
                throw LineRefusedException(LineErrorCode.INVALID, "A picture can't be animated")
            }
        }
    }

    /** The lowest byte comes first. */
    private fun readNumber(
        place: Int,
        bytes: Int,
    ): Long {
        if (place + bytes > content.size) {
            throw notAnImage()
        }
        return (0 until bytes).fold(0L) { number, index ->
            number or ((content[place + index].toLong() and BYTE_MASK) shl (BITS_IN_A_BYTE * index))
        }
    }
}
