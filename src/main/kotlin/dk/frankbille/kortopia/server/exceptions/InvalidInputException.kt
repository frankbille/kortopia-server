package dk.frankbille.kortopia.server.exceptions

import dk.frankbille.kortopia.server.exceptions.ErrorCode.INVALID
import org.springframework.http.HttpStatus.BAD_REQUEST

/** What was sent isn't as the contract says. What a class for input can check by itself is checked there instead. */
open class InvalidInputException(
    detail: String,
) : ErrorCodeException(detail, INVALID, BAD_REQUEST)
