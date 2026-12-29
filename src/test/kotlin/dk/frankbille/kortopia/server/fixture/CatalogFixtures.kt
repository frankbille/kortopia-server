package dk.frankbille.kortopia.server.fixture

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import javax.imageio.ImageIO

// Everything here is made up.

fun set(
    id: String,
    vararg more: Pair<String, Any?>,
): Map<String, Any?> = mapOf("id" to id, "name" to "Moss Hollow", *more)

fun card(
    id: String,
    set: String = id.substringBefore('-'),
    vararg more: Pair<String, Any?>,
): Map<String, Any?> = mapOf("id" to id, "set" to set, "name" to "Pebblit", "number" to id.substringAfter('-'), *more)

fun removed(id: String): Map<String, Any?> = mapOf("id" to id, "removed" to true)

fun price(
    card: String,
    market: Long?,
    version: String = "normal",
    low: Long? = null,
): Map<String, Any?> =
    buildMap {
        put("card", card)
        put("version", version)
        if (market != null) put("market", market)
        if (low != null) put("low", low)
    }

fun Client.sets(
    vararg lines: Any,
    query: String = "",
) = deliver("/ingest/sets$query", lines.toList()).saved()

fun Client.cards(
    vararg lines: Any,
    query: String = "",
) = deliver("/ingest/cards$query", lines.toList()).saved()

fun Client.prices(
    day: String,
    vararg lines: Any,
    source: String = "cardmarket",
    currency: String = "EUR",
) = deliver("/ingest/prices?source=$source&currency=$currency&day=$day", lines.toList()).saved()

fun Answer.saved(): Answer =
    also {
        assertThat(status).describedAs(text).isEqualTo(200)
        assertThat(get("saved").asBoolean()).isTrue()
        assertThat(get("refusedCount").asInt()).describedAs(text).isZero()
    }

/** added, changed, unchanged, removed */
fun Answer.counts(): List<Int> = listOf("added", "changed", "unchanged", "removed").map { get(it).asInt() }

fun Answer.refusals(): List<Pair<Int, String>> =
    get("refused").values().map {
        it.get("line").asInt() to
            it.get("code").asString()
    }

fun JsonNode.ids(field: String): List<String> =
    get(field).values().map {
        if (it.isString) it.asString() else it.get("id").asString()
    }

fun gzip(text: String): ByteArray =
    ByteArrayOutputStream()
        .also { out ->
            GZIPOutputStream(out).use {
                it.write(text.toByteArray())
            }
        }.toByteArray()

/** A picture drawn here: a plain colour with a stripe, so that two colours give two files. */
fun picture(
    width: Int,
    height: Int,
    format: String = "png",
    colour: Color = Color.ORANGE,
    transparent: Boolean = false,
): ByteArray {
    val image =
        BufferedImage(width, height, if (transparent) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()
    if (!transparent) {
        graphics.color = colour
        graphics.fillRect(0, 0, width, height)
    }
    graphics.color = Color.BLUE
    graphics.fillRect(0, height / 2, width, maxOf(1, height / 10))
    graphics.dispose()
    return ByteArrayOutputStream().also { check(ImageIO.write(image, format, it)) }.toByteArray()
}

fun read(bytes: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(bytes))

/** Sends files as `multipart/form-data`, in the order given. */
fun Client.images(
    vararg files: Pair<String, ByteArray>,
    query: String = "",
): Answer {
    val boundary = "kortopia-test-boundary"
    val body = ByteArrayOutputStream()
    for ((name, content) in files) {
        body.write(
            (
                "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"; filename=\"file\"\r\n" +
                    "Content-Type: image/png\r\n\r\n"
            ).toByteArray(),
        )
        body.write(content)
        body.write("\r\n".toByteArray())
    }
    body.write("--$boundary--\r\n".toByteArray())
    return send("POST", "/ingest/images$query", body.toByteArray(), "multipart/form-data; boundary=$boundary")
}
