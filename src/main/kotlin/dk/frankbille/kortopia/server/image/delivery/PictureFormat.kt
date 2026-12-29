package dk.frankbille.kortopia.server.image.delivery

enum class PictureFormat(
    val contentType: String,
    val imageIoName: String,
) {
    JPEG("image/jpeg", "jpeg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "webp"),
    ;

    companion object {

        private val RIFF = byteArrayOf(0x52, 0x49, 0x46, 0x46)
        private val WEBP_IN_RIFF = byteArrayOf(0x57, 0x45, 0x42, 0x50)
        private const val PLACE_OF_WEBP_IN_RIFF = 8
        private val START_OF_JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        private val START_OF_PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        /** From the first bytes of the file, whatever it says it is. */
        fun find(content: ByteArray): PictureFormat? =
            when {
                content.has(START_OF_JPEG, 0) -> JPEG
                content.has(START_OF_PNG, 0) -> PNG
                content.has(RIFF, 0) && content.has(WEBP_IN_RIFF, PLACE_OF_WEBP_IN_RIFF) -> WEBP
                else -> null
            }

        private fun ByteArray.has(
            bytes: ByteArray,
            place: Int,
        ): Boolean = size >= place + bytes.size && bytes.indices.all { this[place + it] == bytes[it] }
    }
}
