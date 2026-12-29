package dk.frankbille.kortopia.server.provider

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jwt.JWT
import com.nimbusds.oauth2.sdk.id.ClientID
import com.nimbusds.oauth2.sdk.token.AccessToken
import com.nimbusds.openid.connect.sdk.Nonce
import com.nimbusds.openid.connect.sdk.UserInfoRequest
import com.nimbusds.openid.connect.sdk.UserInfoResponse
import com.nimbusds.openid.connect.sdk.claims.IDTokenClaimsSet
import com.nimbusds.openid.connect.sdk.validators.IDTokenValidator
import dk.frankbille.kortopia.server.provider.ProviderClient.Companion.withLimits
import dk.frankbille.kortopia.server.session.ProviderPerson
import dk.frankbille.kortopia.server.settings.ProviderProperties
import org.springframework.stereotype.Component

private const val LONGEST_EMAIL = 254

/** What a provider's tokens say, after checking them. */
@Component
class ProviderTokenReader(
    private val metadataCache: ProviderMetadataCache,
) {

    /** @param nonce of the sign-in it was made for, or null when nobody was sent to the provider */
    fun readIdToken(
        providerId: String,
        idToken: JWT,
        nonce: Nonce?,
        accessToken: AccessToken,
    ): ProviderStatement {
        val provider = metadataCache.getProvider(providerId)
        val claims = validate(providerId, provider, idToken, nonce)
        val email = claims.getStringClaim("email")
        val person =
            ProviderPerson(
                provider = providerId,
                issuer = metadataCache.getMetadata(providerId).issuer.value,
                subject = claims.subject.value,
                email = email,
                isEmailVerified = claims.getClaim("email_verified") == true,
                name = claims.getStringClaim("preferred_username"),
            )
        val statement = ProviderStatement(person, readGroups(provider, claims.getClaim(provider.groupsClaimOrDefault)))
        // Some providers only tell it here. The email only matters when somebody signs in.
        val lacksEmail = email == null && nonce != null
        val lacksGroups = provider.asksForGroups && statement.groups == null
        val more = if (lacksEmail || lacksGroups) readUserInfo(providerId, accessToken) else null
        return tidy(if (more?.person?.subject == person.subject) complete(statement, more) else statement)
    }

    private fun validate(
        providerId: String,
        provider: ProviderProperties,
        idToken: JWT,
        nonce: Nonce?,
    ): IDTokenClaimsSet {
        val metadata = metadataCache.getMetadata(providerId)
        val algorithm = JWSAlgorithm.parse(idToken.header.algorithm.name)
        // Only signatures made with a private key. "none" and those made with a shared secret are out.
        check(algorithm in JWSAlgorithm.Family.SIGNATURE) { "the ID token is signed with $algorithm" }
        return IDTokenValidator(
            metadata.issuer,
            ClientID(provider.clientId),
            algorithm,
            metadata.jwkSetURI.toURL(),
        ).validate(idToken, nonce)
    }

    private fun complete(
        statement: ProviderStatement,
        more: ProviderStatement,
    ): ProviderStatement {
        val person = statement.person
        val withEmail = if (person.email == null) more.person else person
        return ProviderStatement(
            person =
                person.copy(
                    email = withEmail.email,
                    isEmailVerified = withEmail.isEmailVerified,
                    name = person.name ?: more.person.name,
                ),
            groups = statement.groups ?: more.groups,
        )
    }

    private fun tidy(statement: ProviderStatement): ProviderStatement {
        val person = statement.person
        return ProviderStatement(
            person =
                person.copy(
                    email = person.email?.withoutControlCharacters()?.take(LONGEST_EMAIL),
                    isEmailVerified = person.email != null && person.isEmailVerified,
                    name = person.name?.withoutControlCharacters(),
                ),
            groups = statement.groups,
        )
    }

    fun readUserInfo(
        providerId: String,
        accessToken: AccessToken,
    ): ProviderStatement? {
        val metadata = metadataCache.getMetadata(providerId)
        val provider = metadataCache.getProvider(providerId)
        val address = metadata.userInfoEndpointURI ?: return null
        val answer =
            UserInfoResponse.parse(
                UserInfoRequest(address, accessToken)
                    .toHTTPRequest()
                    .withLimits()
                    .send(),
            )
        if (!answer.indicatesSuccess()) {
            return null
        }
        val userInfo = answer.toSuccessResponse().userInfo ?: return null
        val person =
            ProviderPerson(
                provider = providerId,
                issuer = metadata.issuer.value,
                subject = userInfo.subject.value,
                email = userInfo.emailAddress,
                isEmailVerified = userInfo.getClaim("email_verified") == true,
                name = userInfo.preferredUsername,
            )
        return ProviderStatement(person, readGroups(provider, userInfo.getClaim(provider.groupsClaimOrDefault)))
    }

    /**
     * A list of names, or one name. A name is never taken apart, as it can have spaces and commas. Null if it is
     * something else, or nothing.
     */
    private fun readGroups(
        provider: ProviderProperties,
        claim: Any?,
    ): Set<String>? =
        when {
            !provider.asksForGroups -> null
            claim is String -> setOf(claim)
            claim is Collection<*> && claim.all { it is String } -> claim.filterIsInstance<String>().toSet()
            else -> null
        }
}
