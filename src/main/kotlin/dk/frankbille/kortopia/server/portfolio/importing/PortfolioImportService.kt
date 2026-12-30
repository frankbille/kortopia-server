package dk.frankbille.kortopia.server.portfolio.importing

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.portfolio.copy.CopyState
import dk.frankbille.kortopia.server.portfolio.copy.MOST_COPIES
import dk.frankbille.kortopia.server.portfolio.copy.NewCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyBatchRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioWriteService
import dk.frankbille.kortopia.server.portfolio.copy.TooManyCopiesException
import dk.frankbille.kortopia.server.portfolio.copy.checkCard
import dk.frankbille.kortopia.server.portfolio.copy.checkTime
import dk.frankbille.kortopia.server.portfolio.copy.checkUuid
import dk.frankbille.kortopia.server.portfolio.copy.checkVersion
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarkService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import dk.frankbille.kortopia.server.portfolio.value.dayOf
import org.springframework.stereotype.Service
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Clock
import java.util.UUID

private const val MOST_ENTRIES_AT_ONCE = 5000
private const val MOST_IN_ONE_IMPORT = 50_000
private const val MOST_OF_ONE_ENTRY = 1000

/** How many ids are asked about in one query. */
private const val IDS_AT_A_TIME = 5000

/** Never to be changed: the ids of imported copies come from it. */
private const val IMPORT_NAMESPACE = "kortopia portfolio import"

// For a UUID made from a name, version 5: which bytes say so, what is kept of them and what is added.
private const val VERSION_BYTE = 6
private const val VERSION_KEPT = 0x0f
private const val VERSION_5 = 0x50
private const val VARIANT_BYTE = 8
private const val VARIANT_KEPT = 0x3f
private const val VARIANT = 0x80

/** Takes in a portfolio that was kept on a phone before there was a server. */
@Service
class PortfolioImportService(
    private val portfolioWriteService: PortfolioWriteService,
    private val portfolioCopyRepository: PortfolioCopyRepository,
    private val portfolioCopyBatchRepository: PortfolioCopyBatchRepository,
    private val portfolioValueMarkService: PortfolioValueMarkService,
    private val portfolioValueService: PortfolioValueService,
    private val clock: Clock,
) {

    fun importCopies(
        userId: String,
        input: PortfolioImportInput,
    ): ImportResult {
        val request = readEntries(input)
        val result =
            portfolioWriteService.write(userId) { change, _ ->
                val knownIds =
                    request.copies.keys
                        .chunked(IDS_AT_A_TIME)
                        .flatMap { portfolioCopyRepository.findExistingIds(userId, it.toTypedArray()) }
                        .toHashSet()
                val added = request.copies.values.filter { it.id !in knownIds }
                if (added.isNotEmpty() && portfolioCopyRepository.countWithRemoved(userId) + added.size > MOST_COPIES) {
                    throw TooManyCopiesException()
                }
                portfolioCopyBatchRepository.insertCopies(userId, added, change)
                if (added.isNotEmpty()) {
                    portfolioValueMarkService.markPortfolio(userId, added.minOf { dayOf(it.addedAt) }.toInt())
                }
                ImportResult(added.size, request.total - added.size)
            }
        portfolioValueService.wake()
        return result
    }

    /** All of them are checked before anything is written. */
    private fun readEntries(input: PortfolioImportInput): RequestedCopies {
        val now = clock.millis()
        if (input.entries.size > MOST_ENTRIES_AT_ONCE) {
            throw InvalidInputException("At most $MOST_ENTRIES_AT_ONCE entries in one import")
        }
        var total = 0
        // By the copy's id, so an entry that is in the request twice isn't made twice.
        val copies = LinkedHashMap<String, NewCopy>()
        input.entries.forEachIndexed { number, entry ->
            try {
                if (entry == null) {
                    throw InvalidInputException("is null")
                }
                val id = checkUuid(entry.id, "id")
                val card = checkCard(entry.card)
                val state = CopyState(checkVersion(entry.version), condition = null, grading = null, removedAt = null)
                val addedAt = minOf(checkTime(entry.addedAt, "addedAt"), now)
                val quantity =
                    entry.quantity?.takeIf { it in 1..MOST_OF_ONE_ENTRY }
                        ?: throw InvalidInputException("quantity must be from 1 to $MOST_OF_ONE_ENTRY")
                total += quantity
                if (total > MOST_IN_ONE_IMPORT) {
                    throw InvalidInputException("at most $MOST_IN_ONE_IMPORT copies in one import")
                }
                repeat(quantity) { index ->
                    val copyId = makeCopyId(id, index)
                    copies.putIfAbsent(copyId, NewCopy(copyId, card, state, addedAt))
                }
            } catch (exception: InvalidInputException) {
                throw InvalidInputException("Entry ${number + 1}: ${exception.detail}")
            }
        }
        return RequestedCopies(copies, total)
    }

    /** The same for the same entry, so a portfolio that is imported again isn't doubled. */
    private fun makeCopyId(
        entryId: String,
        index: Int,
    ): String {
        val hash = MessageDigest.getInstance("SHA-1").digest("$IMPORT_NAMESPACE/$entryId/$index".toByteArray())
        hash[VERSION_BYTE] = ((hash[VERSION_BYTE].toInt() and VERSION_KEPT) or VERSION_5).toByte()
        hash[VARIANT_BYTE] = ((hash[VARIANT_BYTE].toInt() and VARIANT_KEPT) or VARIANT).toByte()
        val bytes = ByteBuffer.wrap(hash)
        return UUID(bytes.long, bytes.long).toString()
    }

    private class RequestedCopies(
        val copies: Map<String, NewCopy>,
        /** How many copies the entries add up to. */
        val total: Int,
    )
}
