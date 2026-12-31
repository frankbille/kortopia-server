package dk.frankbille.kortopia.server.card

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface CardCorrectionRepository : JpaRepository<CardCorrection, String> {

    /** Also of cards that are removed: they keep their corrections for when they come back. */
    @Query("SELECT correction FROM CardCorrection correction WHERE anyOf(correction.cardId, :ids)")
    fun findFor(ids: Array<String>): List<CardCorrection>

    /** All of them, the newest first. There are few: a correction is made for a single card now and then. */
    fun findAllByOrderByUpdatedAtDesc(): List<CardCorrection>
}
