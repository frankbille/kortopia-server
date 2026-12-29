package dk.frankbille.kortopia.server.serverstate

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Propagation.REQUIRES_NEW
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

private const val EPOCH_LENGTH = 8

@Service
class ServerStateService(
    private val serverStateRepository: ServerStateRepository,
) {

    /** In a transaction of its own, as whoever asks may only be reading. */
    @Transactional(propagation = REQUIRES_NEW)
    fun getEpoch(): String {
        serverStateRepository.saveEpochIfAbsent(newEpoch())
        return serverStateRepository.findEpoch()!!
    }

    @Transactional(propagation = MANDATORY)
    fun changeEpoch(): String {
        val epoch = newEpoch()
        serverStateRepository.saveEpoch(epoch)
        return epoch
    }

    /**
     * For what only one may do at a time: takes the one row that every server has, and keeps it until the transaction
     * is over.
     */
    @Transactional(propagation = MANDATORY)
    fun waitForTurn() {
        serverStateRepository.saveEpochIfAbsent(newEpoch())
        serverStateRepository.lock()
    }

    private fun newEpoch(): String =
        UUID
            .randomUUID()
            .toString()
            .take(EPOCH_LENGTH)
}
