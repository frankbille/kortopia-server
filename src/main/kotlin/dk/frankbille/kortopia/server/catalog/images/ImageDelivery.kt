package dk.frankbille.kortopia.server.catalog.images

import dk.frankbille.kortopia.server.catalog.Arriving
import dk.frankbille.kortopia.server.catalog.Delivered
import dk.frankbille.kortopia.server.catalog.Deliveries
import dk.frankbille.kortopia.server.catalog.Delivery
import dk.frankbille.kortopia.server.catalog.Refuse
import dk.frankbille.kortopia.server.catalog.Tally
import dk.frankbille.kortopia.server.catalog.isId
import dk.frankbille.kortopia.server.catalog.sha256
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.Part
import java.time.Clock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A row of `card_image`. */
private data class Image(val sha256: String, val contentType: String, val bytes: Int, val width: Int, val height: Int, val derived: Boolean)

/** A file of the delivery that can be saved. */
private class NewImage(val number: Int, val card: String, val size: String, val image: Image)

/** What the files of one delivery have become. Their content is kept in the request's own temporary files until it is written. */
private class Prepared {
    val tally = Tally()
    val images = ArrayList<NewImage>()

    /** By card: the small picture the server made of the large one. */
    val thumbnails = HashMap<String, Pair<Image, ByteArray>>()
    val content = HashMap<String, () -> ByteArray>()
}

@Component
internal class ImageDeliveries(
    private val db: Database,
    private val deliveries: Deliveries,
    private val store: ImageStore,
    private val pictures: Pictures,
    private val clock: Clock,
) {
    // Between writing a file and saving the row that mentions it, nobody else may delete files that aren't mentioned.
    private val files = ReentrantLock()

    fun deliver(parts: List<Part>, arriving: Arriving, strict: Boolean): Delivery {
        val prepared = prepare(parts)
        return files.withLock { save(prepared, arriving, strict) }
    }

    /** Checks, unpacks and scales, without holding anybody up. */
    private fun prepare(parts: List<Part>): Prepared {
        val prepared = Prepared()
        val cards = parts.mapNotNull { name(it.name)?.second }.distinct()
        val existing = existing(cards)
        val images = images(cards)
        val seen = HashSet<String>()
        prepared.tally.lines = parts.size
        parts.forEachIndexed { index, part ->
            val number = index + 1
            var card: String? = null
            try {
                val (size, id) = name(part.name) ?: throw Refuse("invalid", "The name of a file is its size and card, such as large:en/ex1-001")
                card = id
                if (!seen.add(part.name)) throw Refuse("duplicate", "This is in the delivery already")
                if (id !in existing) throw unknownCard()
                prepare(prepared, number, id, size, part, images)
            } catch (e: Refuse) {
                prepared.tally.refuse(number, card, e.code, e.detail)
            }
        }
        return prepared
    }

    private fun prepare(prepared: Prepared, number: Int, card: String, size: String, part: Part, images: Map<Pair<String, String>, Image>) {
        if (part.size > LARGEST_FILE) throw Refuse("invalid", "A file may be at most 8 MB")
        val content = read(part)
        val picture = pictures.look(content)
        val image = Image(sha256(content), picture.format.contentType, content.size, picture.width, picture.height, derived = false)
        val small = images[card to "small"]
        val thumbnailIsGone = size == "large" && small?.derived == true && !store.exists(small.sha256)
        // What is there already has been unpacked before.
        if (images[card to size]?.sha256 != image.sha256 || thumbnailIsGone) {
            val thumbnail = pictures.unpack(content, picture.format, thumbnail = size == "large" && small?.derived != false)
            if (thumbnail != null) {
                val look = pictures.look(thumbnail)
                prepared.thumbnails[card] =
                    Image(sha256(thumbnail), look.format.contentType, thumbnail.size, look.width, look.height, derived = true) to thumbnail
            }
        }
        prepared.images.add(NewImage(number, card, size, image))
        prepared.content[image.sha256] = { read(part) }
    }

    private fun read(part: Part): ByteArray = part.inputStream.use { it.readAllBytes() }

    private fun name(name: String): Pair<String, String>? {
        val size = name.substringBefore(':')
        val card = name.substringAfter(':', "")
        return if ((size == "small" || size == "large") && isId(card)) size to card else null
    }

    private fun unknownCard() = Refuse("unknown_card", "There is no such card")

    private fun existing(cards: List<String>): Set<String> =
        db.jdbc.query("SELECT id FROM card WHERE id ${db.among} AND removed = FALSE", { rs, _ -> rs.getString(1) }, db.list(cards)).toSet()

    private fun images(cards: List<String>): Map<Pair<String, String>, Image> = db.jdbc.query(
        "SELECT card_id, size, sha256, content_type, bytes, width, height, derived FROM card_image WHERE card_id ${db.among}",
        { rs, _ ->
            (rs.getString(1) to rs.getString(2)) to
                Image(rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getBoolean(8))
        },
        db.list(cards),
    ).toMap()

    private fun save(prepared: Prepared, arriving: Arriving, strict: Boolean): Delivery {
        /* Files that may be left without a row: the ones written now, if nothing is saved, and the ones that were replaced. */
        val unsure = HashSet<String>()
        try {
            return deliveries.save(arriving, FeedName.CARDS, strict, 0) { change, tally ->
                val before = prepared.tally
                tally.lines = before.lines
                write(prepared, change, tally, unsure)
                before.moveRefusedTo(tally)
            }
        } finally {
            deleteUnused(unsure)
        }
    }

    private fun write(prepared: Prepared, change: Change, tally: Tally, unsure: MutableSet<String>) {
        val cards = prepared.images.map { it.card }.distinct()
        val existing = existing(cards)
        val before = images(cards)
        val rows = LinkedHashMap<Pair<String, String>, Image>()
        val large = HashSet<String>()

        fun put(card: String, size: String, image: Image, content: ByteArray) {
            unsure.add(image.sha256)
            store.write(image.sha256, content)
            before[card to size]?.let { unsure.add(it.sha256) }
            rows[card to size] = image
        }

        for (new in prepared.images) {
            if (new.card !in existing) {
                tally.refuse(new.number, new.card, "unknown_card", "There is no such card")
                continue
            }
            val old = before[new.card to new.size]
            if (old?.sha256 == new.image.sha256) {
                // Does nothing, unless the file was lost.
                if (!store.exists(old.sha256)) store.write(old.sha256, prepared.content.getValue(old.sha256)())
                if (new.size == "large") large.add(new.card)
                tally.unchanged++
                continue
            }
            if (old == null) tally.added++ else tally.changed++
            put(new.card, new.size, new.image, prepared.content.getValue(new.image.sha256)())
            if (new.size == "large") large.add(new.card)
        }
        // After all files, as a small one in the same delivery wins over the one the server made.
        for (card in large) {
            val (image, content) = prepared.thumbnails[card] ?: continue
            val old = before[card to "small"]
            if ((card to "small") in rows || old?.derived == false) continue
            if (old?.sha256 == image.sha256) {
                store.write(image.sha256, content)
                continue
            }
            put(card, "small", image, content)
        }
        if (rows.isEmpty()) return

        val now = clock.millis()
        db.jdbc.batchUpdate(
            "INSERT INTO card_image (card_id, size, sha256, content_type, bytes, width, height, derived, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (card_id, size) DO UPDATE SET sha256 = excluded.sha256, " +
                "content_type = excluded.content_type, bytes = excluded.bytes, width = excluded.width, height = excluded.height, " +
                "derived = excluded.derived, updated_at = excluded.updated_at",
            rows.map { (key, image) ->
                arrayOf<Any>(key.first, key.second, image.sha256, image.contentType, image.bytes, image.width, image.height, image.derived, now)
            },
        )
        db.jdbc.batchUpdate(
            "UPDATE card SET small_image = (SELECT sha256 FROM card_image WHERE card_id = card.id AND size = 'small'), " +
                "large_image = (SELECT sha256 FROM card_image WHERE card_id = card.id AND size = 'large'), rev = ?, updated_at = ? WHERE id = ?",
            rows.keys.map { it.first }.distinct().map { arrayOf<Any>(change.revision, now, it) },
        )
    }

    private fun deleteUnused(candidates: Set<String>) {
        if (candidates.isEmpty()) return
        val used = db.jdbc.query(
            "SELECT DISTINCT sha256 FROM card_image WHERE sha256 ${db.among}", { rs, _ -> rs.getString(1) }, db.list(candidates),
        ).toSet()
        (candidates - used).forEach(store::delete)
    }

    private companion object {
        const val LARGEST_FILE = 8L * 1024 * 1024
    }
}

@RestController
@RequestMapping("/api/v1/ingest")
internal class ImageDeliveryApi(private val images: ImageDeliveries, private val deliveries: Deliveries) {
    @PostMapping("/images")
    fun deliver(
        @RequestParam(defaultValue = "false") strict: Boolean, @AuthenticationPrincipal me: Deliverer, request: HttpServletRequest,
    ): ResponseEntity<Delivery> = deliveries.receive("images", me) { arriving ->
        if (request.contentType?.lowercase()?.startsWith("multipart/form-data") != true) throw invalid("Send the files as multipart/form-data")
        val parts = request.parts.toList()
        if (parts.size > 200) throw Delivered.tooLarge("At most 200 files in a request")
        images.deliver(parts, arriving, strict)
    }.answer()
}
