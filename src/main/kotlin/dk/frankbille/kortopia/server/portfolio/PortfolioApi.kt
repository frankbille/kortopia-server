package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/portfolio")
class PortfolioApi(private val portfolio: Portfolio, private val values: Values) {
    @PostMapping("/sync")
    fun sync(@RequestBody body: PortfolioSync, @AuthenticationPrincipal me: SignedInUser) = portfolio.sync(me.userId, body)

    @GetMapping("/values")
    fun values(@RequestParam cursor: String?, @RequestParam limit: Int?, @AuthenticationPrincipal me: SignedInUser) = values.changes(me.userId, cursor, limit)

    @PostMapping("/import")
    fun import(@RequestBody body: PortfolioImport, @AuthenticationPrincipal me: SignedInUser) = portfolio.import(me.userId, body)
}
