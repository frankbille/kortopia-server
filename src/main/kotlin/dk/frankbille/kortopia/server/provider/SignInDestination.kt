package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.session.BackofficeSignInProblem
import java.net.URI

/** Where the browser goes when it comes back from the provider. */
sealed interface SignInDestination {

    /** To the app's own address. */
    class App(
        val address: URI,
    ) : SignInDestination

    /** Signed in to the backoffice, with this key. */
    class Backoffice(
        val key: String,
    ) : SignInDestination

    /** Back to the backoffice's sign-in page, which says why. */
    class BackofficeSignIn(
        val problem: BackofficeSignInProblem,
    ) : SignInDestination
}
