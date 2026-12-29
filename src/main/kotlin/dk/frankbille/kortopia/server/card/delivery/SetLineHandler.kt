package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.languageOf
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineHandler
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.delivery.StrictJson
import dk.frankbille.kortopia.server.delivery.checkCatalogId
import dk.frankbille.kortopia.server.delivery.checkOptionalText
import dk.frankbille.kortopia.server.delivery.checkText
import dk.frankbille.kortopia.server.delivery.findCatalogId
import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.validation.parseDay
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.time.Clock

private const val LONGEST_NAME = 200
private const val LONGEST_CODE = 20
private const val HIGHEST_OFFICIAL = 100_000

/** Reads and checks the lines of sets. */
@Component
class SetLineHandler(
    private val deliveredSetService: DeliveredSetService,
    private val objectMapper: ObjectMapper,
) : LineHandler<DeliveredSet> {

    override val feedName = FeedName.CARDS

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("id")

    override fun getUniqueKey(item: DeliveredSet): String = item.id

    override fun read(line: ObjectNode): DeliveredSet {
        val set = StrictJson.convertLine(line, SetLine::class)
        val id = checkCatalogId(set.id)
        val language = languageOf(id)
        requireInLine(set.language == null || set.language == language) { "'language' isn't the one in the id" }
        val name = checkText("name", set.name, LONGEST_NAME, shortest = 1)
        val names = checkOtherNames(set.names)
        val series = checkOptionalText("series", set.series, LONGEST_NAME)
        val code = checkOptionalText("code", set.code, LONGEST_CODE)
        requireInLine(set.releaseDate == null || parseDay(set.releaseDate) != null) {
            "'releaseDate' must be a day such as 2026-12-28"
        }
        requireInLine(set.official == null || set.official in 0..HIGHEST_OFFICIAL) {
            "'official' must be from 0 to 100000"
        }
        if (set.removed == true) {
            return DeliveredSet(id, body = null)
        }
        requireInLine(name != null) { "'name' is missing" }
        val body = SetBody(id, language, name, names, series, code, set.releaseDate, set.official)
        return DeliveredSet(id, objectMapper.writeValueAsString(body))
    }

    override fun save(
        lines: List<ReadLine<DeliveredSet>>,
        change: Change,
        tally: DeliveryTally,
    ) = deliveredSetService.saveSets(lines, change, tally)
}
