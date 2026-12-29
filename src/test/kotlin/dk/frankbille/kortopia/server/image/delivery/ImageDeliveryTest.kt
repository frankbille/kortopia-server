package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Contract
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.read
import dk.frankbille.kortopia.server.fixture.refusals
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.web.sha256
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.io.path.name

class ImageDeliveryTest {

    private val server = Server.shared

    private val folder = server.bean<KortopiaProperties>().dataDir.resolve("images")

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        if (Files.exists(folder)) folder.toFile().deleteRecursively()
        sync = server.sync()
        user = server.signedIn("reader")
        sync.sets(set("en/mh"), set("en/odd"))
        sync.cards(card("en/mh-1"), card("en/mh-2"), card("en/odd-%3F", "en/odd"))
    }

    private fun findImages(card: String = "en/mh-1") = user.get("/cards/$card")["images"]

    private fun findStoredFiles(): List<String> =
        if (!Files.exists(folder)) {
            emptyList()
        } else {
            Files.walk(folder).use { all ->
                all.filter(Files::isRegularFile).map { it.name }.toList()
            }
        }

    private fun fetch(
        size: String,
        card: String = "en/mh-1",
    ): Answer =
        user.get("/images/$card/$size").also {
            assertThat(it.status).isEqualTo(200)
        }

    /** A PNG of a few bytes that says it is huge. */
    private fun drawPngSaying(
        width: Int,
        height: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        fun writeChunk(
            type: String,
            data: ByteArray,
        ) {
            val content = type.toByteArray() + data
            out.write(ByteBuffer.allocate(4).putInt(data.size).array())
            out.write(content)
            out.write(ByteBuffer.allocate(4).putInt(CRC32().apply { update(content) }.value.toInt()).array())
        }
        writeChunk(
            "IHDR",
            ByteBuffer
                .allocate(13)
                .putInt(width)
                .putInt(height)
                .put(8)
                .put(2)
                .put(0)
                .put(0)
                .put(0)
                .array(),
        )
        writeChunk(
            "IDAT",
            ByteArrayOutputStream()
                .also {
                    DeflaterOutputStream(it).use { z ->
                        z.write(ByteArray(100))
                    }
                }.toByteArray(),
        )
        writeChunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** A WebP that says it is small at the start, and holds a picture that says it is huge. */
    private fun buildWebpSaying(
        width: Int,
        height: Int,
    ): ByteArray {
        fun toLittleEndian(
            value: Int,
            bytes: Int,
        ) = ByteArray(bytes) { (value shr (8 * it)).toByte() }
        val inner = LOSSY.copyOfRange(20, LOSSY.size)
        toLittleEndian(width, 2).copyInto(inner, 6)
        toLittleEndian(height, 2).copyInto(inner, 8)
        val extended =
            "VP8X".toByteArray() + toLittleEndian(10, 4) + toLittleEndian(0, 4) + toLittleEndian(47, 3) +
                toLittleEndian(63, 3)
        val all = "WEBP".toByteArray() + extended + "VP8 ".toByteArray() + toLittleEndian(inner.size, 4) + inner
        return "RIFF".toByteArray() + toLittleEndian(all.size, 4) + all
    }

    @Nested
    inner class SmallPictures {

        @Test
        fun `makes a small picture of a large one`() {
            val large = picture(600, 825)

            assertThat(sync.images("large:en/mh-1" to large).saved().counts()).containsExactly(1, 0, 0, 0)

            assertThat(fetch("large").bytes).isEqualTo(large)
            assertThat(fetch("large").headers.firstValue("Content-Type")).contains("image/png")

            val small = fetch("small")
            assertThat(small.headers.firstValue("Content-Type")).contains("image/jpeg")
            assertThat(read(small.bytes).width).isEqualTo(240)
            assertThat(read(small.bytes).height).isEqualTo(330)
            assertThat(findImages().get("large").asString()).isEqualTo(sha256(large).take(16))
            assertThat(findImages().get("small").asString()).isEqualTo(sha256(small.bytes).take(16))
            assertThat(findStoredFiles()).containsExactlyInAnyOrder(sha256(large), sha256(small.bytes))
            assertThat(
                user.get("/changes/cards")["cards"].values().single {
                    it["id"].asString() == "en/mh-1"
                }["images"],
            ).isEqualTo(findImages())
        }

        @Test
        fun `never enlarges, and puts what is transparent on white`() {
            sync.images("large:en/mh-1" to picture(100, 140, transparent = true)).saved()

            val small = read(fetch("small").bytes)

            assertThat(small.width).isEqualTo(100)
            assertThat(small.height).isEqualTo(140)
            assertThat(Color(small.getRGB(5, 5)).red).isGreaterThan(250)
            assertThat(Color(small.getRGB(5, 5)).blue).isGreaterThan(250)
        }

        @Test
        fun `a delivered small picture wins over a made one, whichever comes first`() {
            val large = picture(300, 400)
            val small = picture(150, 200, "jpg", Color.GREEN)

            sync.images("small:en/mh-1" to small, "large:en/mh-1" to large).saved()
            sync.images("large:en/mh-2" to large, "small:en/mh-2" to small).saved()

            for (card in listOf("en/mh-1", "en/mh-2")) assertThat(fetch("small", card).bytes).isEqualTo(small)

            val other = picture(300, 400, colour = Color.RED)
            assertThat(sync.images("large:en/mh-1" to other).saved().counts()).containsExactly(0, 1, 0, 0)
            assertThat(fetch("small").bytes).isEqualTo(small)
            assertThat(findStoredFiles()).containsExactlyInAnyOrder(sha256(large), sha256(other), sha256(small))
        }

        @Test
        fun `a delivered small picture replaces a made one, and old files are deleted`() {
            sync.images("large:en/mh-1" to picture(300, 400)).saved()
            val made = sha256(fetch("small").bytes)
            val large = picture(300, 400, colour = Color.RED)

            sync.images("large:en/mh-1" to large).saved()
            assertThat(sha256(fetch("small").bytes)).isNotEqualTo(made)
            assertThat(findStoredFiles()).hasSize(2).doesNotContain(made)

            val small = picture(150, 200, "jpg", Color.GREEN)
            assertThat(sync.images("small:en/mh-1" to small).saved().counts()).containsExactly(0, 1, 0, 0)
            assertThat(findStoredFiles()).containsExactlyInAnyOrder(sha256(large), sha256(small))

            val listed = sync.get("/ingest/images")
            listed.text
                .lines()
                .filter { it.isNotEmpty() }
                .forEach { Contract.checkLine("ImageLine", it) }

            assertThat(
                listed.lines.map { listOf(it["size"].asString(), it["sha256"].asString(), it["derived"].asString()) },
            ).containsExactly(listOf("large", sha256(large), "false"), listOf("small", sha256(small), "false"))
        }

        @Test
        fun `reads JPEG and both kinds of WebP`() {
            for ((content, type) in listOf(
                LOSSY to "image/webp",
                LOSSLESS to "image/webp",
                picture(48, 64, "jpg") to "image/jpeg",
            )) {
                sync.images("large:en/mh-1" to content).saved()

                assertThat(fetch("large").headers.firstValue("Content-Type")).contains(type)
                assertThat(read(fetch("small").bytes).width).isEqualTo(48)
            }
        }
    }

    @Nested
    inner class KeepingTheFiles {

        @Test
        fun `the same picture again changes nothing`() {
            val large = picture(300, 400)
            sync.images("large:en/mh-1" to large).saved()
            val cursor = user.get("/changes/cards")["cursor"].asString()

            assertThat(sync.images("large:en/mh-1" to large).saved().counts()).containsExactly(0, 0, 1, 0)

            assertThat(user.get("/changes/cards?cursor=$cursor")["cursor"].asString()).isEqualTo(cursor)
        }

        @Test
        fun `pictures that were lost aren't listed, and come back with the same delivery`() {
            val large = picture(300, 400)
            sync.images("large:en/mh-1" to large).saved()
            val small = fetch("small").bytes
            val cursor = user.get("/changes/cards")["cursor"].asString()
            folder.toFile().deleteRecursively()

            assertThat(sync.get("/ingest/images").lines).isEmpty()
            assertThat(user.get("/images/en/mh-1/large").status).isEqualTo(404)
            assertThat(sync.images("large:en/mh-1" to large).saved().counts()).containsExactly(0, 0, 1, 0)

            assertThat(fetch("large").bytes).isEqualTo(large)
            assertThat(fetch("small").bytes).isEqualTo(small)
            assertThat(sync.get("/ingest/images").lines).hasSize(2)
            assertThat(user.get("/changes/cards?cursor=$cursor")["cursor"].asString()).isEqualTo(cursor)
        }

        @Test
        fun `a file that two cards share stays as long as one of them has it`() {
            val shared = picture(200, 280)
            sync.images("large:en/mh-1" to shared, "large:en/mh-2" to shared).saved()

            assertThat(findStoredFiles()).hasSize(2)

            sync.images("large:en/mh-1" to picture(200, 280, colour = Color.RED)).saved()

            assertThat(fetch("large", "en/mh-2").bytes).isEqualTo(shared)
        }
    }

    @Nested
    inner class Showing {

        @Test
        fun `a picture is kept for good by its version, and otherwise checked each time`() {
            sync.images("large:en/mh-1" to picture(300, 400)).saved()
            val version = findImages().get("large").asString()

            fun findCacheControl(query: String) =
                user.get("/images/en/mh-1/large$query").headers.allValues("Cache-Control")

            assertThat(findCacheControl("?v=$version")).containsExactly("private, max-age=31536000, immutable")
            assertThat(findCacheControl("?v=0000000000000000")).containsExactly("private, no-cache")
            assertThat(findCacheControl("")).containsExactly("private, no-cache")

            val etag = fetch("large").headers.firstValue("ETag").get()
            val again = user.get("/images/en/mh-1/large", "If-None-Match" to etag)

            assertThat(again.status).isEqualTo(304)
            assertThat(again.bytes).isEmpty()
        }

        @Test
        fun `there is no picture of a card that has none, or is removed`() {
            sync.images("large:en/mh-1" to picture(300, 400)).saved()

            assertThat(user.get("/images/en/mh-2/large").status).isEqualTo(404)
            assertThat(user.get("/images/en/mh-1/medium").status).isEqualTo(404)

            sync.cards(removed("en/mh-1"))
            assertThat(user.get("/images/en/mh-1/large").status).isEqualTo(404)
            assertThat(
                sync.images("large:en/mh-1" to picture(300, 400)).refusals(),
            ).containsExactly(1 to "unknown_card")
        }

        @Test
        fun `a card with an odd id gets its picture, and a delivery of the card keeps it`() {
            sync.images("large:en/odd-%3F" to picture(300, 400)).saved()

            sync.cards(card("en/odd-%3F", "en/odd", "name" to "Gravelit"))

            assertThat(user.get("/images/en/odd-%253F/small").status).isEqualTo(200)
            assertThat(user.get("/cards/en/odd-%253F")["images"].size()).isEqualTo(2)
        }
    }

    @Nested
    inner class Refusing {

        @Test
        fun `refuses what isn't a whole picture of a sensible size`() {
            val png = picture(300, 400)
            val jpeg = picture(300, 400, "jpg")
            val wrong =
                listOf(
                    "text".toByteArray() to "not_an_image",
                    ByteArray(0) to "not_an_image",
                    picture(300, 400, "gif") to "not_an_image",
                    png.copyOf(png.size / 2) to "not_an_image",
                    jpeg.copyOf(jpeg.size / 2) to "not_an_image",
                    LOSSY.copyOf(LOSSY.size / 2) to "not_an_image",
                    LOSSLESS.copyOf(LOSSLESS.size / 2) to "not_an_image",
                    drawPngSaying(60_000, 60_000) to "invalid",
                    drawPngSaying(3001, 20) to "invalid",
                    picture(15, 100) to "invalid",
                    buildWebpSaying(16_000, 16_000) to "invalid",
                )

            for ((content, code) in wrong) {
                val answer = sync.images("large:en/mh-1" to content)

                assertThat(answer.status).describedAs("$code ${content.size}").isEqualTo(422)
                assertThat(answer.refusals())
                    .describedAs("${content.size}")
                    .containsExactly(1 to code)
            }
            assertThat(findStoredFiles()).isEmpty()
            assertThat(findImages().size()).isZero()
        }

        @Test
        fun `refuses names that aren't a size and a card, and the same twice`() {
            val png = picture(300, 400)
            val good = (1..70).map { card("en/mh-1$it", "en/mh") }
            sync.cards(*good.toTypedArray())
            val wrong =
                listOf(
                    "large:en/../../x",
                    "medium:en/mh-1",
                    "en/mh-1",
                    "large:",
                    "../../x",
                    "large:en/nothing",
                    "large:en/mh-11",
                )

            val answer =
                sync.images(
                    *(good.map { "large:${it["id"]}" to png } + wrong.map { it to png }).toTypedArray(),
                )

            assertThat(answer.status).isEqualTo(200)
            assertThat(answer.counts()).containsExactly(70, 0, 0, 0)
            assertThat(answer.refusals().map { it.second })
                .containsExactly("invalid", "invalid", "invalid", "invalid", "invalid", "unknown_card", "duplicate")
            assertThat(answer.refusals().map { it.first }).containsExactly(71, 72, 73, 74, 75, 76, 77)
            assertThat(findStoredFiles())
                .hasSize(2)
                .allMatch { it.matches(Regex("[0-9a-f]{64}")) }
        }

        @Test
        fun `saves nothing and leaves no file when the delivery is refused`() {
            val before = picture(300, 400)
            sync.images("large:en/mh-1" to before).saved()
            val files = findStoredFiles()

            val answer =
                sync.images(
                    "large:en/mh-1" to picture(300, 400, colour = Color.RED),
                    "large:en/mh-2" to "x".toByteArray(),
                    query = "?strict=true",
                )

            assertThat(answer.status).isEqualTo(422)
            assertThat(answer["code"].asString()).isEqualTo("strict")
            assertThat(answer.counts()).containsExactly(0, 1, 0, 0)
            assertThat(findStoredFiles()).containsExactlyInAnyOrderElementsOf(files)
            assertThat(fetch("large").bytes).isEqualTo(before)
        }

        @Test
        fun `refuses too many files, too large files and other content`() {
            val tiny = "x".toByteArray()

            assertThat(sync.images(*Array(201) { "large:en/mh-$it" to tiny }).status).isEqualTo(413)
            assertThat(sync.images(*Array(230) { "large:en/mh-$it" to tiny }).status).isEqualTo(413)
            assertThat(sync.images("large:en/mh-1" to ByteArray(8 * 1024 * 1024 + 1)).status).isEqualTo(413)
            assertThat(sync.send("POST", "/ingest/images", tiny, "image/png").status).isEqualTo(400)
        }
    }

    private companion object {

        // 48x64 test patterns, drawn by ffmpeg's `testsrc` and packed with cwebp.
        val LOSSY: ByteArray =
            Base64.getDecoder().decode(
                "UklGRm4CAABXRUJQVlA4IGICAACQDwCdASowAEAAPu1wrVIppqQipWsxMB2JbADDo99Ej7Fet2gnIH+g+47IAeYD" +
                    "9VfIA7AD+q9RX/J/9p7AH6q+lz+o3whftB+1XtUXfr92boQWqsJmB7oAIbv9bXBgo4n06di7CPTE3u9oI1WIp6B9" +
                    "HB389IFPCWSS5Owf/n9rO7PKuC4AAP70Lq6wGeda4uoqNogWQnDjGeBx2JsVTo5z/58Uku7vkL6WAUWXNIezwv5f" +
                    "RsEXfx4wm40Zq2xGsmPYFqn5Q//+lQoWlHcQo3LFb+XO1ijVAsByznOQHpv2PpjfofkHbgxAKPoz+4kXRhNN/8Ne" +
                    "tV1EYt/+JjuhDHwP6UG4/z6kL+nXFYx8a9hKLTN48zwB/m6vqRx/yKfQm29g0VtoRF4AV/7zYdIFWZySIxoSDAVa" +
                    "b2rVFKS4Z6GRyfSNUw7ZObM8bVXkDKmgD/3GtT9i2AprcTX3e8ya0TK/+KvT6WkHgoweQoaNNvJch9fF5LiCd+hH" +
                    "trLlh4LxWtpv7+l2H2fEA7h60GE0IYoazrJQYvecKDnKOiyNdeXZhg0ngkkLBwJDX2RL42fYT9+9/NIqEIBqqqVT" +
                    "IIINvVed66Mgzf4yWuhDzkAK2YtVv/5MAnFVUkQ+9dEREG8SAti65/iB67sIMVlgG8eNiS60IWmvEcL2/gijzuWF" +
                    "P22URWEMP54/xR4U//g0bWfzqpv0Nv/fxtdl9GkTVeafCcC5PneQ7FYh32oR2dcoFCdi37vk9qZw84jZz16EMwLy" +
                    "yZ4b3OtMP8ImL4SGMB9y0p+e6xd2fP4OftY149cQP77wMAAA",
            )
        val LOSSLESS: ByteArray =
            Base64.getDecoder().decode(
                "UklGRtwAAABXRUJQVlA4TNAAAAAvL8APAJkLLET0P3ozEDHg/Y9FBeQAbOM24CRJ9l8qmQQPwnfOnhDJoI0kId03" +
                    "AlKRCkYYhGwkqfMk7y/xKm+yMQGWCMiUMwJynDkjIBNnBLyoYRjB/4jabHg5VbXB8MoVWok4WMsOjTWItw0tIt48" +
                    "NOYR7zFOc/jD7MJxmmrvtVR7v5Xaey4fsHdW7Z+2Y7HtDbnojDyBVzefuhsfuBrbFX374KZxgY/eyODtjxGIgIkS" +
                    "LIERAS0hYj4XiOZVw4jX5wKOtiTMm3MhIjaBgOcX",
            )
    }
}
