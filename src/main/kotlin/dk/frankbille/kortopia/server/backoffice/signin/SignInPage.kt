package dk.frankbille.kortopia.server.backoffice.signin

import dk.frankbille.kortopia.server.session.BackofficeSignInProblem

class SignInPage(
    val providers: List<ProviderButton>,
    problem: BackofficeSignInProblem?,
) {

    val problem: String? = problem?.let(::explain)

    private fun explain(problem: BackofficeSignInProblem): String =
        when (problem) {
            BackofficeSignInProblem.CANCELLED -> {
                "The sign-in was cancelled."
            }

            BackofficeSignInProblem.FAILED -> {
                "The sign-in didn't work. Try again. If it keeps happening, the server's log says why."
            }

            BackofficeSignInProblem.AGAIN -> {
                "That took too long, or it was begun in another browser. Try again."
            }

            BackofficeSignInProblem.NOT_ADMINISTRATOR -> {
                "You don't have access to the backoffice. It is only for this server's administrators."
            }

            BackofficeSignInProblem.NO_GROUPS -> {
                "The provider didn't say which groups you are in, so you can't be let in. " +
                    "Allow it to share your groups. If it didn't ask, the server's settings for groups aren't right."
            }

            BackofficeSignInProblem.ENDED -> {
                "Your session has ended. Sign in again."
            }
        }
}
