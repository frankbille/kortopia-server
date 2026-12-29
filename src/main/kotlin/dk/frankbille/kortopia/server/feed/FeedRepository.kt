package dk.frankbille.kortopia.server.feed

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface FeedRepository : JpaRepository<Feed, String> {

    @Query("SELECT feed.revision FROM Feed feed WHERE feed.name = :name")
    fun findRevision(name: String): Long

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE Feed feed SET feed.revision = feed.revision WHERE feed.name = :name")
    fun lock(name: String)

    @Modifying
    @Query("UPDATE Feed feed SET feed.revision = :revision WHERE feed.name = :name")
    fun updateRevision(
        name: String,
        revision: Long,
    )
}
