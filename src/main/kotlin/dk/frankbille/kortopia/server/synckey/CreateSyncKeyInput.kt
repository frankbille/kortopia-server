package dk.frankbille.kortopia.server.synckey

import dk.frankbille.kortopia.server.validation.PlainText

data class CreateSyncKeyInput(
    @field:PlainText(max = 100, message = "The key needs a name of at most 100 characters")
    val name: String,
)
