package dk.frankbille.kortopia.server.card.index

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** What is inside a card's JSON and the database has to look for or count. See [CardIndexService]. */
@Entity
@Table(name = "card_index")
class CardIndexEntry(
    @Id
    val cardId: String,
    /** All names, as [plainText], each between line feeds. */
    val names: String,
    /** The numbers between spaces, and then the id with and without its language, each after a line feed. */
    val keys: String,
    /** The number, if it is one. */
    val number: Int?,
)
