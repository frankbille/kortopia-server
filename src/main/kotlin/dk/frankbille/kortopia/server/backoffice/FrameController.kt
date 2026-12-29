package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping

/** The style, and what there is no page for. */
@Controller
@RequestMapping(BACKOFFICE)
class FrameController {

    @GetMapping("/style.css")
    fun showStyle(): ResponseEntity<ByteArray> =
        ResponseEntity
            .ok()
            .header("Content-Type", "text/css;charset=UTF-8")
            .header("Cache-Control", "public, max-age=31536000, immutable")
            .body(Style.content)

    /** Everything under the backoffice that isn't a page. */
    @RequestMapping("/**")
    fun rejectUnknownAddress(): Unit = throw PageNotFoundException()
}

class PageNotFoundException : ErrorCodeException("There is no such page", ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND)
