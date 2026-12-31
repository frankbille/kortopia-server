package dk.frankbille.kortopia.server.card

/** The fields of a card that an administrator can correct in the backoffice. All of them are in `card.body`. */
val CORRECTABLE_FIELDS = listOf("name", "number", "printed", "rarity", "illustrator", "category")

/** The limits of the fields, the same as a delivery has. CardLineReader uses them too. */
const val LONGEST_NAME = 200
const val LONGEST_NUMBER = 30
const val LONGEST_PRINTED = 40
const val LONGEST_RARITY = 100
const val MOST_VERSIONS = 100
