package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.key.Secret
import dk.frankbille.kortopia.server.session.ProfilePicture

/** What came of asking a provider again. */
sealed interface RefreshAnswer {

    /**
     * The person may not go on.
     *
     * @property isAboutPerson and not only about this token
     */
    class Refused(
        val isAboutPerson: Boolean,
    ) : RefreshAnswer

    class Answered(
        /** Null if the answer didn't make sense or had no groups in it: it is then neither a yes nor a no. */
        val isInUsersGroup: Boolean?,
        /** The same. */
        val isInAdministratorsGroup: Boolean?,
        /**
         * The token to use from now on, if it is another one. It has to be kept whatever the rest says, as the old one
         * is used up.
         */
        val nextToken: Secret?,
        /** Null if the answer didn't make sense, or didn't say. */
        val picture: ProfilePicture?,
    ) : RefreshAnswer

    /** It is away, or has trouble. The question can be asked again with the same token. */
    object Unavailable : RefreshAnswer
}
