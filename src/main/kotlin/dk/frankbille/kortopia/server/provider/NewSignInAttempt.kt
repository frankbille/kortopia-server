package dk.frankbille.kortopia.server.provider

class NewSignInAttempt(
    val provider: String,
    val state: String,
    val nonce: String,
    val verifier: String,
    val browser: String,
    val appChallenge: String,
    val appState: String,
    val isForBackoffice: Boolean,
)
