package dk.frankbille.kortopia.server.synckey

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType.KEY_MADE
import dk.frankbille.kortopia.server.administration.AdministratorActionType.KEY_WITHDRAWN
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.TAKEN
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.session.ActingAdministrator
import jakarta.validation.Valid
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.validation.annotation.Validated
import java.time.Clock
import java.util.UUID
import java.util.concurrent.TimeUnit

/** When a key was last used is only known to within an hour, or every request would write to the database. */
private val PRECISION_OF_LAST_USED = TimeUnit.HOURS.toMillis(1)

@Service
@Validated
class SyncKeyService(
    private val syncKeyRepository: SyncKeyRepository,
    private val administrationService: AdministrationService,
    private val clock: Clock,
) {

    fun findSyncKeys(): List<SyncKey> = syncKeyRepository.findAllByOrderByCreatedAtAscIdAsc()

    fun getSyncKey(syncKeyId: String): SyncKey =
        syncKeyRepository.findByIdOrNull(syncKeyId)
            ?: throw SyncKeyNotFoundException()

    /** @param syncKeyId made before by the one who asks, so that the same request twice doesn't make two keys */
    @Transactional
    fun createSyncKey(
        administrator: ActingAdministrator,
        @Valid input: CreateSyncKeyInput,
        syncKeyId: String = UUID.randomUUID().toString(),
    ): CreatedSyncKey {
        administrationService.requireAdministrator(administrator)
        if (syncKeyRepository.existsById(syncKeyId)) {
            throw SyncKeyAlreadyCreatedException()
        }

        val key = Keys.create(Keys.SYNC_PREFIX)
        syncKeyRepository.save(
            SyncKey(
                id = syncKeyId,
                name = input.name,
                keyHash = Keys.hash(key),
                createdAt = clock.millis(),
            ),
        )
        administrationService.recordAction(administrator, KEY_MADE, input.name)
        return CreatedSyncKey(syncKeyId, input.name, key)
    }

    @Transactional
    fun withdrawSyncKey(
        administrator: ActingAdministrator,
        syncKeyId: String,
    ) {
        administrationService.requireAdministrator(administrator)
        val syncKey = getSyncKey(syncKeyId)
        syncKeyRepository.delete(syncKey)
        administrationService.recordAction(administrator, KEY_WITHDRAWN, syncKey.name)
    }

    /** Whose [key] it is, or null when it isn't a key of this server. */
    @Transactional
    fun authenticate(key: String): Deliverer? {
        val now = clock.millis()
        val syncKey = syncKeyRepository.findByKeyHash(Keys.hash(key)) ?: return null
        if (now - (syncKey.lastUsedAt ?: 0) > PRECISION_OF_LAST_USED) {
            syncKeyRepository.updateLastUsedAt(syncKey.id, now)
        }
        return Deliverer(
            syncKeyId = syncKey.id,
            syncKeyName = syncKey.name,
            requestedAt = now,
        )
    }
}

class SyncKeyNotFoundException : ErrorCodeException("There is no such key", NOT_FOUND, HttpStatus.NOT_FOUND)

class SyncKeyAlreadyCreatedException :
    ErrorCodeException(
        "This key has been made already, and is only shown once. If you don't have it, withdraw it and make another",
        TAKEN,
        HttpStatus.CONFLICT,
    )
