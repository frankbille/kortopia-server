package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** All the scans of a user. Whoever writes them locks this row first. */
@Entity
@Table(name = "scan_collection")
class ScanCollection(
    @Id
    val userId: String,
    /** One more each time the user deletes their scans, so that what was on its way then can be told from what is new. */
    val number: Long,
)
