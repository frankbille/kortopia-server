package dk.frankbille.kortopia.server.session

import java.net.URI

/** Where the backoffice is. */
const val BACKOFFICE = "/backoffice"

fun backofficeSignInPage(problem: BackofficeSignInProblem? = null): URI {
    val query = problem?.let { "?problem=${it.parameter}" }.orEmpty()
    return URI("$BACKOFFICE/sign-in$query")
}
