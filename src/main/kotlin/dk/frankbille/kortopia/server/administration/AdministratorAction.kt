package dk.frankbille.kortopia.server.administration

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** One line of what administrators did. It has names and not ids, as it is kept when the user or the key is gone. */
@Entity
@Table(name = "administrator_action")
class AdministratorAction(
    /** In the order they were done. */
    @Id
    val number: Int,
    val at: Long,
    val who: String,
    @Column(name = "way")
    val origin: String,
    /** Text and not an [AdministratorActionType]: a newer version may have written one that this version doesn't know. */
    @Column(name = "what")
    val typeName: String,
    /** The name of the user or the key. */
    val about: String?,
) : AssignedIdEntity<Int>() {

    /** Null when this version doesn't know it. */
    val type: AdministratorActionType?
        get() = AdministratorActionType.entries.firstOrNull { it.name == typeName }

    /** Otherwise it was through the API. */
    val isInBackoffice: Boolean
        get() = origin == ORIGIN_BACKOFFICE

    override fun getId(): Int = number

    companion object {

        const val ORIGIN_BACKOFFICE = "backoffice"
        const val ORIGIN_API = "api"
    }
}
