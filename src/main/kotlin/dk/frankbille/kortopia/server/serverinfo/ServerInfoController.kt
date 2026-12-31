package dk.frankbille.kortopia.server.serverinfo

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.boot.info.BuildProperties
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

private const val API_VERSION = 1

/** What the app asks for before anybody has signed in. */
@RestController
class ServerInfoController(
    properties: KortopiaProperties,
    buildProperties: BuildProperties?,
) {

    private val serverInfo =
        ServerInfoResponse(
            apiVersion = API_VERSION,
            version = buildProperties?.version ?: "dev",
            signUp = properties.signUp,
            publicCatalog = properties.publicCatalog,
            scanResults = properties.scanResults,
            providers =
                properties.providers.map { (id, provider) ->
                    ProviderResponse(id, provider.name.ifBlank { id })
                },
        )

    @GetMapping("/api/v1/server")
    fun getServerInfo(): ServerInfoResponse = serverInfo
}
