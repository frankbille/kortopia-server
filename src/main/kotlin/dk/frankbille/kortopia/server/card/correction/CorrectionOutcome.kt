package dk.frankbille.kortopia.server.card.correction

/** What a save of the corrections of a card changed. */
enum class CorrectionOutcome {
    /** The card the phones get changed: they hear of it at their next sync. */
    CARD_CHANGED,

    /** The row was written, but the card the phones get is as it was: no number is given out. */
    CARD_UNCHANGED,

    /** Nothing was written at all. */
    NOTHING_CHANGED,
}
