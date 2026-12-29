package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.boot.info.BuildProperties
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

data class ServerAnswer(
    val apiVersion: Int, val version: String, val signUp: Boolean, val publicCatalog: Boolean, val providers: List<ProviderAnswer>,
)

data class ProviderAnswer(val id: String, val name: String)

@RestController
class ServerApi(settings: KortopiaProperties, build: BuildProperties?) {
    private val answer = ServerAnswer(
        1, build?.version ?: "dev", settings.signUp, settings.publicCatalog, settings.providers.map { (id, it) -> ProviderAnswer(id, it.name.ifBlank { id }) },
    )

    @GetMapping("/api/v1/server")
    fun server() = answer
}
