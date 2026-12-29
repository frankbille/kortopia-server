package dk.frankbille.kortopia.server.serverstate

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ServerStateRepository : JpaRepository<ServerState, Int> {

    @Query("SELECT state.epoch FROM ServerState state")
    fun findEpoch(): String?

    @Modifying
    @Query("INSERT INTO ServerState (id, epoch) VALUES (1, :epoch) ON CONFLICT (id) DO NOTHING")
    fun saveEpochIfAbsent(epoch: String)

    @Modifying
    @Query(
        """
        INSERT INTO ServerState (id, epoch) VALUES (1, :epoch)
        ON CONFLICT (id) DO UPDATE SET epoch = excluded.epoch
        """,
    )
    fun saveEpoch(epoch: String)

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE ServerState state SET state.epoch = state.epoch")
    fun lock()
}
