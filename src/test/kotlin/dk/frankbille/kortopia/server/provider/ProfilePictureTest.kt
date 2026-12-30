package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.key.Keys
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Duration
import java.time.Instant

/** The provider says where a user's picture is, and only the user is told. */
@ExtendWith(OutputCaptureExtension::class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfilePictureTest {

    private lateinit var home: FakeProvider

    /** Another provider, that no group decides anything at. */
    private lateinit var work: FakeProvider

    private lateinit var server: Server

    private val verifier = "v".repeat(43)

    private val picture = "https://id.example.org/people/1/picture.png"

    private val otherPicture = "https://id.example.org/people/1/another.png"

    @BeforeAll
    fun start() {
        home = FakeProvider(refreshes = true)
        work = FakeProvider()
        server =
            Server(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=${home.issuer}",
                "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
                "--kortopia.oidc.home.users-group=users",
                "--kortopia.oidc.home.admins-group=admins",
                "--kortopia.oidc.work.issuer=${work.issuer}",
                "--kortopia.oidc.work.client-id=${FakeProvider.CLIENT}",
            )
    }

    @AfterAll
    fun stop() {
        server.close()
        home.close()
        work.close()
    }

    @BeforeEach
    fun reset() {
        waitUntilSettled()
        server.reset()
        server.clock.now = Instant.now()
        server.bean<MembershipCheckService>().pauses = listOf(Duration.ZERO)
        for (provider in listOf(home, work)) {
            provider.says = null
            provider.changed = {}
            provider.userInfo = null
            provider.userInfoStatus = 200
        }
        describePerson()
    }

    /** What the provider says from now on. In the token, unless [inUserInfo] is what it says at the other place. */
    private fun describePerson(
        picture: Any? = null,
        inUserInfo: Any? = null,
        provider: FakeProvider = home,
    ) {
        provider.claims =
            mapOf(
                "sub" to "person-1",
                "preferred_username" to "mira",
                "email" to "mira@example.org",
                "email_verified" to true,
                "groups" to listOf("users", "admins"),
                "picture" to picture,
            )
        provider.userInfo = mapOf("sub" to "person-1", "picture" to inUserInfo)
    }

    private fun fetchCode(
        provider: FakeProvider,
        id: String,
    ): Map<String, String> {
        val start =
            server.anonymous().get("/auth/oidc/$id/start?challenge=${Keys.hash(verifier)}&state=${"s".repeat(16)}")
        val cookie = start.readHeader("Set-Cookie").substringBefore(';')
        val back = provider.approve(start.readHeader("Location"))
        val app =
            server.anonymous().get(
                "/auth/oidc/$id/callback?state=${back["state"]}&code=${back["code"]}",
                "Cookie" to cookie,
            )
        val code = FakeProvider.parse(app.readHeader("Location").substringAfter('?')).getValue("code")
        return mapOf("code" to code, "verifier" to verifier)
    }

    private fun Answer.readHeader(name: String): String = headers.firstValue(name).get()

    private fun signIn(): Answer =
        server
            .anonymous()
            .post("/auth/oidc/finish", fetchCode(home, "home") + ("device" to "iPhone"))
            .also { assertThat(it.status).isEqualTo(200) }

    private fun Answer.toClient() = Client(server, get("key").asString())

    private fun Answer.readUserPicture(): String? = get("user").get("picture")?.asString()

    private fun Client.readPicture(): String? = get("/me").json.get("picture")?.asString()

    /** Uses the app after an hour, so that the provider is asked again. */
    private fun Client.useTheAppLater() {
        val asked = home.again.size
        server.clock.forward(Duration.ofMinutes(61))
        assertThat(get("/me").status).isEqualTo(200)
        waitUntilSettled()
        assertThat(home.again.size).isGreaterThan(asked)
    }

    private fun waitUntilSettled() {
        val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (server.bean<MembershipCheckService>().isBusy) {
            check(System.nanoTime() < end) { "It didn't happen within 10 seconds" }
            Thread.sleep(5)
        }
    }

    @Nested
    inner class SigningIn {

        @Test
        fun `the address is in the answer the first time and every time after, wherever the provider says it`() {
            describePerson(picture)
            val first = signIn()
            assertThat(first.readUserPicture()).isEqualTo(picture)
            assertThat(first.toClient().readPicture()).isEqualTo(picture)
            assertThat(first.toClient().post("/auth/renew").readUserPicture()).isEqualTo(picture)

            describePerson(inUserInfo = otherPicture)
            assertThat(signIn().readUserPicture()).isEqualTo(otherPicture)

            describePerson(picture, inUserInfo = otherPicture)
            assertThat(signIn().readUserPicture()).describedAs("the token counts first").isEqualTo(picture)

            describePerson()
            assertThat(signIn().readUserPicture()).isNull()
        }

        @Test
        fun `anything but an https address of a reasonable length is no picture, and stops nobody`() {
            val bad =
                listOf(
                    "http://id.example.org/1.png",
                    "HTTPS:/1.png",
                    "https:///1.png",
                    "/1.png",
                    "data:image/png;base64,AAAA",
                    "javascript:alert(1)",
                    "https://id.example.org/a b.png",
                    "https://id.example.org/1.png\u0000",
                    "https://id.example.org/" + "a".repeat(2000),
                    "https://id.example.org/" + "\u00e6".repeat(700),
                    "",
                    42,
                    listOf(picture),
                    mapOf("url" to picture),
                )
            for (claim in bad) {
                describePerson(picture)
                signIn()
                describePerson(claim, inUserInfo = claim)
                assertThat(signIn().readUserPicture()).describedAs("$claim").isNull()
            }
            describePerson("https://id.example.org/\u00e6.png?size=300&v=1")
            assertThat(signIn().readUserPicture()).isEqualTo("https://id.example.org/%C3%A6.png?size=300&v=1")
        }

        @Test
        fun `trouble where the rest is told stops nobody, and leaves the picture as it was`() {
            describePerson(picture)
            signIn()
            describePerson()
            home.userInfoStatus = 500
            assertThat(signIn().readUserPicture()).isEqualTo(picture)

            home.userInfoStatus = 200
            home.userInfo = mapOf("sub" to "somebody-else", "picture" to otherPicture)
            assertThat(signIn().readUserPicture()).describedAs("it is about somebody else").isEqualTo(picture)

            home.userInfo = mapOf("picture" to otherPicture)
            assertThat(signIn().readUserPicture()).describedAs("it isn't an answer").isEqualTo(picture)
        }

        @Test
        fun `signing in to the backoffice counts too, and neither it nor the administrators' list shows the address`() {
            val signedIn = signIn()
            val id = signedIn["user"].get("id").asString()
            describePerson(picture)
            val browser = Browser(server).also { it.signIn(home) }

            assertThat(signedIn.toClient().readPicture()).isEqualTo(picture)
            for (page in listOf("/backoffice", "/backoffice/users", "/backoffice/users/$id")) {
                val shown = browser.get(page)
                assertThat(shown.status).isEqualTo(200)
                assertThat(shown.html).doesNotContain("id.example.org")
            }
            assertThat(server.admin().get("/admin/users").text).contains(id).doesNotContain("id.example.org")
        }
    }

    @Nested
    inner class StayingSignedIn {

        @Test
        fun `a new, another and a removed picture come without signing in again`() {
            val phone = signIn().toClient()
            assertThat(phone.readPicture()).isNull()

            for (now in listOf(picture, otherPicture, null, picture)) {
                describePerson(now)
                phone.useTheAppLater()
                assertThat(phone.readPicture()).isEqualTo(now)
            }
            describePerson(inUserInfo = otherPicture)
            phone.useTheAppLater()
            assertThat(phone.readPicture()).isEqualTo(otherPicture)
        }

        @Test
        fun `a provider that is away, or whose answer isn't right, doesn't make the picture go away`() {
            describePerson(picture)
            val phone = signIn().toClient()
            describePerson()
            val troubles =
                listOf<() -> Unit>(
                    { home.says = 503 to emptyMap<String, String>() },
                    { home.says = 200 to mapOf("access_token" to "at", "id_token" to "a.b.c") },
                    { home.changed = { it.subject("person-2") } },
                    { home.userInfoStatus = 500 },
                )
            for ((number, make) in troubles.withIndex()) {
                home.says = null
                home.changed = {}
                make()
                phone.useTheAppLater()
                assertThat(phone.readPicture()).describedAs("$number").isEqualTo(picture)
            }
            home.userInfoStatus = 200
            phone.useTheAppLater()
            assertThat(phone.readPicture()).isNull()
        }

        @Test
        fun `trouble with only the picture doesn't touch what the groups say`() {
            val phone = signIn().toClient()
            home.userInfoStatus = 500
            phone.useTheAppLater()
            assertThat(phone.get("/me").status).isEqualTo(200)

            home.claims = home.claims + ("groups" to listOf("chess"))
            phone.useTheAppLater()
            assertThat(phone.get("/me").status).isEqualTo(401)
        }

        @Test
        fun `with two providers it is the one added first that has any`() {
            val phone = signIn().toClient()
            describePerson(otherPicture, provider = work)
            val added = phone.post("/me/identities", fetchCode(work, "work"))

            assertThat(added["picture"].asString()).isEqualTo(otherPicture)

            describePerson(picture)
            phone.useTheAppLater()
            assertThat(phone.readPicture()).isEqualTo(picture)

            describePerson()
            phone.useTheAppLater()
            assertThat(phone.readPicture()).isEqualTo(otherPicture)
        }

        @Test
        fun `the address isn't in the log`(output: CapturedOutput) {
            describePerson(picture)
            val phone = signIn().toClient()
            describePerson("http://id.example.org/bad.png", inUserInfo = "http://id.example.org/bad.png")
            phone.useTheAppLater()
            describePerson(otherPicture)
            phone.useTheAppLater()

            assertThat(phone.readPicture()).isEqualTo(otherPicture)
            assertThat(output.all).doesNotContain("id.example.org")
        }
    }
}
