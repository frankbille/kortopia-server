package dk.frankbille.kortopia.server.scan

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface ScanCollectionRepository : Repository<ScanCollection, String> {

    /** Makes the first one if there is none, and keeps the row until the transaction is over. */
    @Modifying
    @Query(
        """
        INSERT INTO ScanCollection AS collection (userId, number)
        VALUES (:userId, 1L)
        ON CONFLICT (userId) DO UPDATE SET number = collection.number
        """,
    )
    fun lock(userId: String)

    @Query("SELECT collection.number FROM ScanCollection collection WHERE collection.userId = :userId")
    fun findNumber(userId: String): Long?

    @Modifying
    @Query(
        "UPDATE ScanCollection collection SET collection.number = collection.number + 1 WHERE collection.userId = :userId",
    )
    fun beginNext(userId: String)

    @Query("SELECT collection.userId FROM ScanCollection collection")
    fun findUserIds(): List<String>
}
