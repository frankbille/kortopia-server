package dk.frankbille.kortopia.server.delivery

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import java.io.InputStream

/** What was sent, before anything of it is read. */
class DeliveredContent(
    val contentType: String?,
    val contentEncoding: String?,
    val openInput: () -> InputStream,
) {

    constructor(request: HttpServletRequest) : this(
        contentType = request.contentType,
        contentEncoding = request.getHeader(HttpHeaders.CONTENT_ENCODING),
        openInput = { request.inputStream },
    )
}
