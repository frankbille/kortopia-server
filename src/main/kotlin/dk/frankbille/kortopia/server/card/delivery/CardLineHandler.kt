package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineHandler
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.delivery.findCatalogId
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import org.springframework.stereotype.Component
import tools.jackson.databind.node.ObjectNode
import java.time.Clock

/** Writes the cards that differ from what is there. */
@Component
class CardLineHandler(
    private val cardLineReader: CardLineReader,
    private val deliveredCardService: DeliveredCardService,
) : LineHandler<DeliveredCard> {

    override val feedName = FeedName.CARDS

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("id")

    override fun getUniqueKey(item: DeliveredCard): String = item.id

    override fun read(line: ObjectNode): DeliveredCard = cardLineReader.read(line)

    override fun save(
        lines: List<ReadLine<DeliveredCard>>,
        change: Change,
        tally: DeliveryTally,
    ) = deliveredCardService.saveCards(lines, change, tally)
}
