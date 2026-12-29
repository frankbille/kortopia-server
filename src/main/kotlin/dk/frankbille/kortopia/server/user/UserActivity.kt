package dk.frankbille.kortopia.server.user

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** When a user last used the app. Kept beside the sessions, which go away when somebody signs out. */
@Entity
@Table(name = "user_activity")
class UserActivity(
    @Id
    val userId: String,
    @Column(name = "at")
    val activeAt: Long,
)
