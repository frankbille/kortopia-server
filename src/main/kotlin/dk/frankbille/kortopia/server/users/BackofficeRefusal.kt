package dk.frankbille.kortopia.server.users

import jakarta.servlet.http.HttpServletResponse

/** The page for a request that isn't let through, written before any controller is reached. */
fun interface BackofficeRefusal {
    fun write(response: HttpServletResponse)
}
