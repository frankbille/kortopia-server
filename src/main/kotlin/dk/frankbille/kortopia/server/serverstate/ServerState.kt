package dk.frankbille.kortopia.server.serverstate

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** The one row that every server has. It is made the first time it is needed. */
@Entity
@Table(name = "server_state")
class ServerState(
    @Id
    val id: Int,
    /** Part of every cursor: with another one, no cursor from before is good any more. */
    val epoch: String,
)
