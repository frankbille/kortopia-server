package dk.frankbille.kortopia.server.backoffice.delivery

data class DeliveryPage(
    val delivery: DeliveryRow,
    val lines: List<RefusedLineRow>,
)
