package dk.frankbille.kortopia.server.exceptions

import org.springframework.http.HttpStatus

/**
 * An answer to the caller. There is one class for each thing that can go wrong, at the bottom of the file that throws it.
 *
 * @param detail is for people, and never has secrets or other people's data
 */
abstract class ErrorCodeException(
    val detail: String,
    val errorCode: ErrorCode,
    val status: HttpStatus,
    val headers: Map<String, String> = emptyMap(),
) : RuntimeException("${errorCode.code}: $detail")
