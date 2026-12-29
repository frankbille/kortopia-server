package dk.frankbille.kortopia.server.database

import jakarta.persistence.MappedSuperclass
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import org.springframework.data.domain.Persistable

/**
 * An entity whose id is made by the program and not by the database. It says itself whether it is new. Otherwise saving
 * a new one would first look for it in the database.
 */
@MappedSuperclass
abstract class AssignedIdEntity<ID : Any> : Persistable<ID> {

    @Transient
    private var isStored = false

    override fun isNew(): Boolean = !isStored

    @PostLoad
    @PostPersist
    protected fun rememberThatItIsStored() {
        isStored = true
    }
}
