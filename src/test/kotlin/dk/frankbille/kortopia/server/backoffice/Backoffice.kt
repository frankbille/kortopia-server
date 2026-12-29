package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.provider.FakeProvider
import org.assertj.core.api.Assertions.assertThat

/**
 * A server with a backoffice, and an administrator with a browser. For tests of the pages; signing in has tests of its own.
 *
 * A new page is made of:
 * - a `@Controller` in the package `backoffice` with `@GetMapping("$BACKOFFICE/things")`. Only administrators get there, without saying so
 * - `templates/backoffice/things.html`, built like `overview.html`. `format` writes numbers, sizes and times
 * - a line in `MENU` in `Menu.kt`
 * - for a long list, [Paging]: `Paging.of(request, total)`, then `LIMIT ? OFFSET ?` with its size and offset, and `pager.html` below the list
 *
 * And tested like this. Each request is checked for what holds for every page, see [Browser].
 *
 *     @BeforeEach fun reset() = Backoffice.reset()
 *
 *     @Test fun `the things are listed`() {
 *         Backoffice.server.sync().sets(set("en/moss1"))          // data comes in as it does for real
 *         val page = Backoffice.signedIn().get("/backoffice/things")
 *         assertThat(page.rows).contains(listOf("Moss Hollow", "1"))
 *     }
 *
 * Move `server.clock` before signing in: a session only lasts some hours.
 */
object Backoffice {
    private val provider by lazy { FakeProvider() }

    val issuer get() = provider.issuer

    val server by lazy {
        Server(
            "--kortopia.public-url=http://localhost:1",
            "--kortopia.oidc.home.issuer=${provider.issuer}",
            "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
            "--kortopia.oidc.home.name=Home",
            "--kortopia.oidc.home.users-group=users",
            "--kortopia.oidc.home.admins-group=admins",
        )
    }

    fun reset() {
        server.reset()
        person("person-1", "mira", "admins")
    }

    /** Who signs in at the provider from now on. */
    fun person(
        subject: String,
        name: String,
        vararg groups: String,
    ) {
        provider.claims = mapOf("sub" to subject, "preferred_username" to name, "groups" to groups.toList())
    }

    /** Signs the person in to the app, through the provider. Null if they aren't let in. */
    fun signInToTheApp(): Client? {
        val verifier = "v".repeat(43)
        val start =
            server.anonymous().get(
                "/auth/oidc/home/start?challenge=${Keys.hash(verifier)}&state=${"s".repeat(16)}",
            )
        val browser =
            Browser(server).also {
                it.cookies["kortopia-sign-in"] =
                    start.headers
                        .firstValue("Set-Cookie")
                        .get()
                        .substringBefore(';')
                        .substringAfter('=')
            }
        val code =
            browser
                .back(
                    provider.approve(start.headers.firstValue("Location").get()),
                ).location!!
                .substringAfter("code=", "")
                .substringBefore('&')
        val answer =
            server.anonymous().post(
                "/auth/oidc/finish",
                mapOf(
                    "code" to code,
                    "verifier" to verifier,
                    "device" to "iPhone",
                ),
                wrong = code.isEmpty(),
            )
        return if (answer.status == 200) Client(server, answer["key"].asString()) else null
    }

    fun signedIn() = Browser(server).also { assertThat(it.signIn(provider).location).isEqualTo("/backoffice") }
}
