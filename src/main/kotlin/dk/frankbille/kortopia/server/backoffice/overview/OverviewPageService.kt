package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.backoffice.PriceTotalsService
import dk.frankbille.kortopia.server.delivery.LastDeliveryRepository
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import dk.frankbille.kortopia.server.portfolio.value.dayOf
import dk.frankbille.kortopia.server.price.PriceSourceRepository
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.boot.info.BuildProperties
import org.springframework.stereotype.Service
import java.nio.file.Files
import java.time.Clock

private const val MOST_ROWS_COUNTED = 200_000L
private const val SHORT_COMMIT_LENGTH = 12
private val COMMIT = Regex("[0-9a-f]{40}")

private data class ArrivalKind(
    val kind: String,
    val title: String,
    val there: Long,
)

/**
 * How all is on the server. Everything is counted by the database, and no page may make it go through the whole history
 * of prices. It only reads, without a transaction.
 */
@Service
class OverviewPageService(
    private val serverCountRepository: ServerCountRepository,
    private val serverStatusRepository: ServerStatusRepository,
    private val priceSourceRepository: PriceSourceRepository,
    private val lastDeliveryRepository: LastDeliveryRepository,
    private val priceTotalsService: PriceTotalsService,
    private val properties: KortopiaProperties,
    private val clock: Clock,
    buildProperties: BuildProperties?,
) {

    /** A commit is long and its beginning says enough. */
    private val version =
        (buildProperties?.version ?: "dev").let { if (it.matches(COMMIT)) it.take(SHORT_COMMIT_LENGTH) else it }

    fun describeServer(): OverviewPage {
        val now = clock.millis()
        val sources = findSources(dayOf(now))
        val sets = serverCountRepository.countSets()
        val cards = serverCountRepository.countCards()
        val pictures = serverCountRepository.countCardsWithPicture()
        val fingerprints = serverCountRepository.countCardsWithFingerprint(FingerprintMethod.NEWEST.id)
        val pictureBytes = serverCountRepository.sumPictureBytes()
        val prices = serverCountRepository.countPrices()
        val disk = findDiskSpace()
        return OverviewPage(
            now = now,
            problems = ServerProblems.find(cards, prices, sources, disk, priceTotalsService.findProblems()),
            version = version,
            arrivals =
                findArrivals(
                    listOf(
                        ArrivalKind("sets", "Sets", sets),
                        ArrivalKind("cards", "Cards", cards),
                        ArrivalKind("images", "Pictures", pictures),
                        ArrivalKind("fingerprints", "Fingerprints", fingerprints),
                        ArrivalKind("prices", "Prices", sources.size.toLong()),
                    ),
                ),
            sources = sources,
            sets = sets,
            cards = cards,
            pictures = pictures,
            fingerprints = fingerprints,
            pictureBytes = pictureBytes,
            prices = prices,
            history = countHistory(),
            users = serverCountRepository.countUsers(),
            turnedOff = serverCountRepository.countTurnedOffUsers(),
            databaseBytes = serverStatusRepository.findDatabaseBytes(),
            freeBytes = disk.freeBytes,
            diskBytes = disk.totalBytes,
        )
    }

    /**
     * How many prices there are for all days. Counts no further than [exact], and guesses the rest from what the
     * database knows already.
     */
    fun countHistory(exact: Long = MOST_ROWS_COUNTED): RowCount {
        val counted = serverStatusRepository.countPricePointsUpTo(exact)
        if (counted < exact) {
            return RowCount(counted)
        }
        val guess = serverStatusRepository.findRoughPricePointCount()
        return if (guess == null) {
            RowCount(exact, isAtLeast = true)
        } else {
            RowCount(maxOf(guess, exact), isAbout = true)
        }
    }

    private fun findSources(today: Long): List<PriceSourceRow> =
        priceSourceRepository
            .findAllByOrderByIdSourceAscIdCurrencyAsc()
            .map { PriceSourceRow(it.id.source, it.id.currency, it.day.toLong(), today - it.day) }

    private fun findArrivals(kinds: List<ArrivalKind>): List<Arrival> {
        val arrivedAt = lastDeliveryRepository.findAll().associate { it.kind to it.arrivedAt }
        return kinds.map {
            // A database from before this was remembered can have prices and not know when they came.
            Arrival(it.title, arrivedAt[it.kind], if (it.there > 0) "Not recorded yet" else "Never")
        }
    }

    /** Of the disk where the data dir is, or will be. */
    private fun findDiskSpace(): DiskSpace {
        val there = generateSequence(properties.dataDir.toAbsolutePath()) { it.parent }.first(Files::exists)
        val store = Files.getFileStore(there)
        return DiskSpace(store.usableSpace, store.totalSpace)
    }
}
