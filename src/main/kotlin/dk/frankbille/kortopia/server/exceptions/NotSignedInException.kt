package dk.frankbille.kortopia.server.exceptions

import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_SIGNED_IN
import org.springframework.http.HttpStatus.UNAUTHORIZED

/** The session, or its user, ended while the request was on its way. */
class NotSignedInException : ErrorCodeException("Sign in first", NOT_SIGNED_IN, UNAUTHORIZED)
