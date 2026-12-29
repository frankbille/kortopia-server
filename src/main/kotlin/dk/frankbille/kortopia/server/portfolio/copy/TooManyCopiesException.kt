package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.exceptions.ErrorCode.TOO_MANY
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.http.HttpStatus.BAD_REQUEST

const val MOST_COPIES = 200_000

class TooManyCopiesException :
    ErrorCodeException(
        "A portfolio has at most $MOST_COPIES copies, with those that were removed",
        TOO_MANY,
        BAD_REQUEST,
    )
