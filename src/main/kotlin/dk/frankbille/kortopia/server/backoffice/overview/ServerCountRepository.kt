package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.card.Card
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** What the first page of the backoffice counts. */
interface ServerCountRepository : Repository<Card, String> {

    @Query("SELECT COUNT(*) FROM CardSet cardSet WHERE cardSet.isRemoved = FALSE")
    fun countSets(): Long

    @Query("SELECT COUNT(*) FROM Card card WHERE card.isRemoved = FALSE")
    fun countCards(): Long

    @Query(
        """
        SELECT COUNT(*) FROM Card card
        WHERE card.isRemoved = FALSE AND (card.largeImage IS NOT NULL OR card.smallImage IS NOT NULL)
        """,
    )
    fun countCardsWithPicture(): Long

    @Query(
        """
        SELECT COUNT(*) FROM CardFingerprint fingerprint, Card card
        WHERE card.id = fingerprint.cardId AND card.isRemoved = FALSE
            AND fingerprint.method = :method AND fingerprint.amount > 0
        """,
    )
    fun countCardsWithFingerprint(method: String): Long

    /** Of the files: two sizes for a card, and cards with the same picture share it. */
    @Query(
        """
        SELECT COALESCE(SUM(file.bytes), 0L)
        FROM (SELECT MAX(image.bytes) AS bytes FROM CardImage image GROUP BY image.sha256) file
        """,
    )
    fun sumPictureBytes(): Long

    @Query("SELECT COUNT(*) FROM PriceSeries series WHERE series.market IS NOT NULL OR series.low IS NOT NULL")
    fun countPrices(): Long

    @Query("SELECT COUNT(*) FROM User user")
    fun countUsers(): Long

    @Query("SELECT COUNT(*) FROM User user WHERE user.isDisabled = TRUE")
    fun countTurnedOffUsers(): Long
}
