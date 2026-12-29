package dk.frankbille.kortopia.server.user

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/** Somebody who was tied to a user before. They are the same person all the same. */
@Entity
@Table(name = "identity_past")
@IdClass(PastIdentityId::class)
class PastIdentity(
    @Id
    val userId: String,
    @Id
    val issuer: String,
    @Id
    val subject: String,
)
