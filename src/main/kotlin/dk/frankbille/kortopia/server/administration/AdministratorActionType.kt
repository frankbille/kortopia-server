package dk.frankbille.kortopia.server.administration

/** What an administrator can do that is remembered. The names are in the database, so they can't be changed. */
enum class AdministratorActionType {
    USER_MADE,
    USER_TURNED_OFF,
    USER_TURNED_ON,
    USER_DELETED,
    USER_SIGNED_OUT,
    DEVICE_SIGNED_OUT,
    PASSWORD_SET,
    EMAIL_SET,
    MADE_ADMINISTRATOR,
    NO_LONGER_ADMINISTRATOR,
    PROVIDERS_FORGOTTEN,
    PORTFOLIO_MOVED,
    CARD_CORRECTED,
    KEY_MADE,
    KEY_WITHDRAWN,
    FETCH_AGAIN,
}
