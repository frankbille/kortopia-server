package dk.frankbille.kortopia.server.image

/** The names in small letters are in the database and in addresses. */
enum class ImageSize {
    SMALL,
    LARGE,
    ;

    val id: String = name.lowercase()

    companion object {

        fun find(id: String): ImageSize? = entries.firstOrNull { it.id == id }
    }
}
