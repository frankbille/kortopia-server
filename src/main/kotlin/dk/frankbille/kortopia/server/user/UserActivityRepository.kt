package dk.frankbille.kortopia.server.user

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface UserActivityRepository : JpaRepository<UserActivity, String> {

    @Modifying
    @Query(
        """
        INSERT INTO UserActivity (userId, activeAt) VALUES (:userId, :activeAt)
        ON CONFLICT (userId) DO UPDATE SET activeAt = excluded.activeAt
        """,
    )
    fun saveActivity(
        userId: String,
        activeAt: Long,
    )
}
