package dk.frankbille.kortopia.server.security

import jakarta.servlet.http.HttpServletResponse

/** What the backoffice answers to a form without the right token. It is a page, and the backoffice makes it. */
interface BackofficeRefusal {

    fun write(response: HttpServletResponse)
}
