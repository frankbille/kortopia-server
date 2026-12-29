package dk.frankbille.kortopia.server.backoffice.synckey

data class WithdrawSyncKeyPage(
    val syncKey: SyncKeyRow,
    val now: Long,
)
