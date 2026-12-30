package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineHandler
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.delivery.findCatalogId
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import tools.jackson.databind.node.ObjectNode

/** Writes the fingerprints of [method] that differ from what is there. */
class FingerprintLineHandler(
    private val method: FingerprintMethod,
    private val fingerprintLineReader: FingerprintLineReader,
    private val deliveredFingerprintService: DeliveredFingerprintService,
) : LineHandler<DeliveredFingerprint> {

    override val feedName = FeedName.FINGERPRINTS

    /** These lines are many times longer than others. */
    override val linesAtOnce = 100

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("card")

    override fun getUniqueKey(item: DeliveredFingerprint): String = item.cardId

    override fun read(line: ObjectNode): DeliveredFingerprint = fingerprintLineReader.read(line, method)

    override fun save(
        lines: List<ReadLine<DeliveredFingerprint>>,
        change: Change,
        tally: DeliveryTally,
    ) = deliveredFingerprintService.saveFingerprints(method, lines, change, tally)
}
