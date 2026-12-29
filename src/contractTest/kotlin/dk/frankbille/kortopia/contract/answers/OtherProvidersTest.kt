package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.provider.Friends
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.SecretIsSent
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.together.AtTheSameTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

/** Providers aren't all alike. What they can do is in their description, and the server goes by that. */
class OtherProvidersTest {

    @Test
    fun `one that wants the secret in the form, and tells about somebody only when asked for more`() {
        val provider = PretendProvider(
            givesRefreshTokens = true,
            secretIsSent = SecretIsSent.IN_FORM,
            tellsOnlyWhoItIs = true,
        )

        assertLetsFriendsIn(provider)
    }

    @Test
    fun `one that gave the server no secret`() {
        assertLetsFriendsIn(PretendProvider(givesRefreshTokens = true, secretIsSent = SecretIsSent.NEVER))
    }

    /** All that the server asks a provider about: signing in, asking again, and taking a token back. */
    private fun assertLetsFriendsIn(provider: PretendProvider) {
        val settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends")
        provider.use {
            TestServer(settings = settings).use { server ->
                val friends = Friends(server, provider)
                val phone = friends.signIn(friends.friend("unni"))

                val me = phone.get("/me").expect(200)
                friends.askAndWaitForNewToken(phone)
                phone.post("/auth/sign-out").expect(204)

                assertThat(me.text("username")).isEqualTo("unni")
                assertThat(me.text("email")).isEqualTo("unni@example.org")
                friends.trySigningIn(friends.stranger("vera")).expect(403)
                server.waitUntil("the token is taken back") { "group-unni" in provider.revokedFor }
            }
        }
    }

    @Test
    fun `a slow one doesn't keep others waiting`() {
        val provider = PretendProvider()
        provider.use {
            TestServer(settings = provider.settings()).use { server ->
                val phone = server.administrator()
                val friends = Friends(server, provider)
                provider.takes = Duration.ofSeconds(4)

                val slow = AtTheSameTime.begin {
                    AtTheSameTime.times(12) { friends.trySigningIn(friends.friend("slow$it")).status }
                }
                server.waitUntil("the provider is asked about them all") { provider.askedNow.get() == 12 }
                val began = System.nanoTime()
                repeat(5) { phone.get("/me").expect(200) }
                val took = Duration.ofNanos(System.nanoTime() - began)

                assertThat(took).isLessThan(Duration.ofSeconds(2))
                slow.get()
            }
        }
    }
}
