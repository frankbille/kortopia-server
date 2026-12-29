package dk.frankbille.kortopia.server.provider

import com.nimbusds.oauth2.sdk.id.Issuer
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.PROVIDER_UNAVAILABLE
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.settings.ProviderProperties
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

private const val LONGEST_REASON = 200
private val LIFETIME = Duration.ofHours(1)

/** The providers in the settings, and what each says about itself: its addresses, and what it can do. */
@Component
class ProviderMetadataCache(
    private val properties: KortopiaProperties,
    private val clock: Clock,
) {

    private class CachedMetadata(
        val metadata: OIDCProviderMetadata,
        val expiresAt: Long,
    )

    private val cache = ConcurrentHashMap<String, CachedMetadata>()

    fun getProvider(providerId: String): ProviderProperties =
        properties.providers[providerId]
            ?: throw ProviderNotFoundException()

    fun getMetadata(providerId: String): OIDCProviderMetadata {
        val now = clock.millis()
        cache[providerId]
            ?.takeIf { it.expiresAt > now }
            ?.let { return it.metadata }
        val metadata = fetchMetadata(providerId)
        cache[providerId] = CachedMetadata(metadata, now + LIFETIME.toMillis())
        return metadata
    }

    /** Refuses an answer that says it is another issuer. */
    private fun fetchMetadata(providerId: String): OIDCProviderMetadata =
        try {
            OIDCProviderMetadata.resolve(
                Issuer(getProvider(providerId).issuer),
                ProviderClient.TIMEOUT_MILLISECONDS,
                ProviderClient.TIMEOUT_MILLISECONDS,
            )
        } catch (exception: Exception) {
            log.warn(
                "The provider {} can't be reached: {}",
                providerId,
                exception.message?.take(LONGEST_REASON),
            )
            throw ProviderUnavailableException()
        }

    private companion object {

        val log = LoggerFactory.getLogger(ProviderMetadataCache::class.java)!!
    }
}

class ProviderNotFoundException : ErrorCodeException("There is no such provider", NOT_FOUND, HttpStatus.NOT_FOUND)

class ProviderUnavailableException :
    ErrorCodeException("The provider can't be reached right now", PROVIDER_UNAVAILABLE, HttpStatus.BAD_GATEWAY)
