package dk.frankbille.kortopia.server.backoffice.maintenance

import dk.frankbille.kortopia.server.administration.AdministratorAction
import dk.frankbille.kortopia.server.administration.AdministratorActionType

data class AdministratorActionRow(
    val at: Long,
    val who: String,
    val isInBackoffice: Boolean,
    val what: String,
    val about: String?,
) {

    constructor(action: AdministratorAction) : this(
        at = action.at,
        who = action.who,
        isInBackoffice = action.isInBackoffice,
        what = describe(action.type),
        about = action.about,
    )
}

private fun describe(type: AdministratorActionType?): String =
    when (type) {
        AdministratorActionType.USER_MADE -> "Made the user"
        AdministratorActionType.USER_TURNED_OFF -> "Turned off the user"
        AdministratorActionType.USER_TURNED_ON -> "Turned on the user"
        AdministratorActionType.USER_DELETED -> "Deleted the user, with their portfolio"
        AdministratorActionType.USER_SIGNED_OUT -> "Signed out the user everywhere"
        AdministratorActionType.DEVICE_SIGNED_OUT -> "Signed out the user on one device"
        AdministratorActionType.PASSWORD_SET -> "Gave the user a new password"
        AdministratorActionType.EMAIL_SET -> "Changed the email of the user"
        AdministratorActionType.MADE_ADMINISTRATOR -> "Made the user an administrator"
        AdministratorActionType.NO_LONGER_ADMINISTRATOR -> "Made the user no longer an administrator"
        AdministratorActionType.PROVIDERS_FORGOTTEN -> "Forgot who the user is at the providers"
        AdministratorActionType.PORTFOLIO_MOVED -> "Moved the portfolio"
        AdministratorActionType.CARD_CORRECTED -> "Corrected the card"
        AdministratorActionType.KEY_MADE -> "Made the sync key"
        AdministratorActionType.KEY_WITHDRAWN -> "Withdrew the sync key"
        AdministratorActionType.FETCH_AGAIN -> "Made all apps fetch everything again"
        null -> "Something this version doesn't know"
    }
