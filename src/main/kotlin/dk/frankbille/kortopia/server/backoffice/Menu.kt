package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.session.BACKOFFICE

/** All pages in the menu, in order. A new page is added here. */
val MENU =
    listOf(
        MenuItem(BACKOFFICE, "Overview"),
        MenuItem(PageAddresses.CARDS, "Cards"),
        MenuItem(PageAddresses.CORRECTIONS, "Corrected cards"),
        MenuItem(PageAddresses.MISSING, "Missing"),
        MenuItem(PageAddresses.PRICES, "Prices"),
        MenuItem(PageAddresses.SCANS, "Scans"),
        MenuItem(PageAddresses.USERS, "Users"),
        MenuItem(PageAddresses.KEYS, "Sync keys"),
        MenuItem(PageAddresses.DELIVERIES, "Deliveries"),
        MenuItem(PageAddresses.MAINTENANCE, "Maintenance"),
    )
