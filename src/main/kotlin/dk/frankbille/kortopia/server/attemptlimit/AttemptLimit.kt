package dk.frankbille.kortopia.server.attemptlimit

import java.time.Duration

private val QUARTER_OF_AN_HOUR = Duration.ofMinutes(15)

data class AttemptLimit(
    /** What is counted. */
    val key: String,
    val most: Int,
    val within: Duration,
) {

    companion object {

        fun ofSignUpsFrom(clientAddress: String) = AttemptLimit("sign-up from $clientAddress", 10, Duration.ofHours(1))

        fun ofProviderSignInsFrom(clientAddress: String) =
            AttemptLimit("provider from $clientAddress", 60, QUARTER_OF_AN_HOUR)

        /** Not together with the app's, which another site can use up by sending the browser there. */
        fun ofBackofficeSignInsFrom(clientAddress: String) =
            AttemptLimit("backoffice from $clientAddress", 60, QUARTER_OF_AN_HOUR)

        fun ofPasswordsOf(userId: String) = AttemptLimit("password of $userId", 10, QUARTER_OF_AN_HOUR)

        fun ofSignInsFrom(clientAddress: String) = AttemptLimit("sign-in from $clientAddress", 50, QUARTER_OF_AN_HOUR)

        /** @param loginHash has the same short length, whatever was sent */
        fun ofSignInsTo(
            loginHash: String,
            clientAddress: String,
        ) = AttemptLimit("sign-in $loginHash $clientAddress", 10, QUARTER_OF_AN_HOUR)

        /** For guessing from many places at once. */
        fun ofSignInsTo(loginHash: String) = AttemptLimit("sign-in $loginHash", 100, Duration.ofHours(1))
    }
}
