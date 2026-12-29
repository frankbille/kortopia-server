package dk.frankbille.kortopia.server.card

/*
 * Sets and cards are stored as the JSON the app gets, and answers are made by putting that text together. Reading it and
 * writing it again would take much longer.
 */

private const val LENGTH_OF_AN_IMAGE_VERSION = 16

/** What the app calls a picture: the start of the checksum of its content. */
fun imageVersionOf(sha256: String): String = sha256.take(LENGTH_OF_AN_IMAGE_VERSION)

/** A card as the app gets it: the stored [body], which pictures there are, and for a single card the [details] too. */
fun cardJson(
    body: String,
    smallImage: String?,
    largeImage: String?,
    details: String = "{}",
): String {
    val images =
        listOfNotNull(
            smallImage?.let { "\"small\":\"${imageVersionOf(it)}\"" },
            largeImage?.let { "\"large\":\"${imageVersionOf(it)}\"" },
        ).joinToString(",")
    return addFields(body, "\"images\":{$images}", fieldsOf(details))
}

/** [json], an object, with [fields] such as `"a":1` added at the end. Those that are empty are left out. */
fun addFields(
    json: String,
    vararg fields: String,
): String =
    (listOf(fieldsOf(json)) + fields)
        .filter { it.isNotEmpty() }
        .joinToString(",", "{", "}")

/** The fields of an object, to add to another. */
fun fieldsOf(json: String): String = json.removeSurrounding("{", "}")
