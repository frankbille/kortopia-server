package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

data class DeliveriesPage(
    val choices: List<Choice>,
    val deliveries: List<DeliveryRow>,
    val paging: Paging,
)
