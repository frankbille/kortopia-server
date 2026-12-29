package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.backoffice.Format

private const val GIGABYTE = 1_000_000_000L

/** A disk with less than one in so many free is nearly full. */
private const val SMALLEST_FREE_PART = 20

/** What looks wrong on the server. */
object ServerProblems {

    /** Cards are delivered by hand now and then, so it says nothing that they are old. */
    fun find(
        cards: Long,
        prices: Long,
        sources: List<PriceSourceRow>,
        disk: DiskSpace,
        ofPrices: List<String> = emptyList(),
    ): List<String> =
        buildList {
            if (cards == 0L) {
                add("There are no cards")
            }
            if (cards > 0 && prices == 0L) {
                add("There are no prices")
            }
            for (source in sources.filter { it.isOld }) {
                add("No new prices from ${source.source} (${source.currency}) for ${source.age} days")
            }
            addAll(ofPrices)
            if (isNearlyFull(disk)) {
                add("The disk is nearly full: ${Format.size(disk.freeBytes)} is free")
            }
        }

    /** Under 1 GB, or under a twentieth of it. */
    fun isNearlyFull(disk: DiskSpace): Boolean =
        disk.freeBytes < GIGABYTE || disk.freeBytes < disk.totalBytes / SMALLEST_FREE_PART
}
