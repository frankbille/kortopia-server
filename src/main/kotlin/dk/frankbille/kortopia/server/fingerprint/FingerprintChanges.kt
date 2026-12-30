package dk.frankbille.kortopia.server.fingerprint

class FingerprintChanges(
    val method: FingerprintMethod,
    val cursor: String,
    val hasMore: Boolean,
    val cards: List<ChangedFingerprint>,
)
