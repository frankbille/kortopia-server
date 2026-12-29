package dk.frankbille.kortopia.server.backoffice.maintenance

import dk.frankbille.kortopia.server.backoffice.Paging

data class MaintenancePage(
    val actions: List<AdministratorActionRow>,
    val paging: Paging,
    val notice: String?,
)
