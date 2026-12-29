package dk.frankbille.kortopia.server.backoffice

/*
 * Parts of JPQL, for a card as `card`, that the lists of cards share. Whether a card has a price is in `price_series`,
 * which has the latest of each, so none of them goes through all of `price_point`.
 */

/** A source has a price for it now, and has sent the card lately. */
const val HAS_PRICE_NOW =
    """
    EXISTS (
        SELECT 1
        FROM PriceSeries current
        JOIN PriceSource currentSource
            ON currentSource.id.source = current.source AND currentSource.id.currency = current.currency
        WHERE current.cardId = card.id AND (current.market IS NOT NULL OR current.low IS NOT NULL)
            AND current.day > currentSource.day - ${PriceNow.DAYS_UNTIL_STOPPED}
    )
    """

/**
 * A source has had a price for it at some time. Only for a price that is empty now does this look in the history, from
 * its first day until there is an amount: normally that is the first row. It is written so that PostgreSQL can't choose
 * to read all of the history instead, as it may with EXISTS. And it is `IN`, so that the series are read once, and not
 * again for each card: with EXISTS a long list took several times as long.
 */
const val HAS_HAD_PRICE =
    """
    card.id IN (
        SELECT past.cardId
        FROM PriceSeries past
        JOIN PriceSource pastSource
            ON pastSource.id.source = past.source AND pastSource.id.currency = past.currency
        WHERE past.market IS NOT NULL OR past.low IS NOT NULL OR (
            SELECT point.id.day
            FROM PricePoint point
            WHERE point.id.seriesId = past.id AND (point.market IS NOT NULL OR point.low IS NOT NULL)
            ORDER BY point.id.day
            LIMIT 1
        ) IS NOT NULL
    )
    """

/** For a card as `card`. */
const val HAS_NO_PICTURE = "card.smallImage IS NULL AND card.largeImage IS NULL"
