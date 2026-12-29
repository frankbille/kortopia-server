package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.users.FakeProvider
import org.assertj.core.api.Assertions.assertThat

/**
 * A server with a backoffice, and an administrator with a browser. For tests of the pages; signing in has tests of its own.
 *
 * A new page is made of:
 * - a `@Controller` in the package `backoffice` with `@GetMapping("$BACKOFFICE/things")`. Only administrators get there, without saying so
 * - `templates/backoffice/things.html`, built like `overview.html`. `format` writes numbers, sizes and times
 * - a line in `MENU` in `Frame.kt`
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

    val server by lazy {
        Server(
            "--kortopia.public-url=http://localhost:1", "--kortopia.oidc.home.issuer=${provider.issuer}", "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
            "--kortopia.oidc.home.name=Home", "--kortopia.oidc.home.users-group=users", "--kortopia.oidc.home.admins-group=admins",
        )
    }

    fun reset() {
        server.reset()
        provider.claims = mapOf("sub" to "person-1", "preferred_username" to "mira", "groups" to listOf("admins"))
    }

    fun signedIn() = Browser(server).also { assertThat(it.signIn(provider).location).isEqualTo("/backoffice") }
}
