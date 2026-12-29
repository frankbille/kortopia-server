package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A set as the app gets it, as JSON in [body]. One that is removed stays, so that phones hear of it. */
@Entity
@Table(name = "card_set")
class CardSet(
    @Id
    private val id: String,
    val language: String,
    body: String,
    revision: Long,
    updatedAt: Long,
) : AssignedIdEntity<String>() {

    var body: String = body
        protected set

    @Column(name = "removed")
    var isRemoved: Boolean = false
        protected set

    /** The number of the last change in the feed of the cards. */
    @Column(name = "rev")
    var revision: Long = revision
        protected set

    var updatedAt: Long = updatedAt
        protected set

    override fun getId(): String = id

    /** Also brings back one that was removed. */
    fun change(
        newBody: String,
        newRevision: Long,
        now: Long,
    ) {
        body = newBody
        isRemoved = false
        revision = newRevision
        updatedAt = now
    }

    fun remove(
        newRevision: Long,
        now: Long,
    ) {
        isRemoved = true
        revision = newRevision
        updatedAt = now
    }
}
