package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.exceptions.ErrorCode.UNKNOWN_COPY
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.http.HttpStatus.BAD_REQUEST

class UnknownCopyException : ErrorCodeException("There is no such copy", UNKNOWN_COPY, BAD_REQUEST)
