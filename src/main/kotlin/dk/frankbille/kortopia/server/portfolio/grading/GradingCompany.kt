package dk.frankbille.kortopia.server.portfolio.grading

private val AUTHENTIC = Grade("authentic", "Authentic")
private val AUTHENTIC_ALTERED = Grade("authentic-altered", "Authentic Altered")
private val PRISTINE_10 = Grade("pristine-10", "Pristine 10")
private val PERFECT_10 = Grade("perfect-10", "Perfect 10")

/**
 * The companies that grade cards, in the order that an app shows them, each with its grades, the best first. What was found
 * about each of them, and why others aren't here, is in docs/DECISIONS.md. How to add one is in docs/ARCHITECTURE.md.
 *
 * The codes are in the API, in the database and on phones, so they can't be changed, and none is ever removed. All else can
 * be, and the apps follow.
 *
 * @property title what collectors call it
 * @property numberPattern what the whole number on the label has to match. Phones use it too, so only with what every
 * language has: characters in brackets, and how many. It may become wider, but not narrower: the numbers are saved
 * @property numberExample an invented number that looks right
 * @property page where a number can be looked up, with `{number}` in its place. Null until somebody has seen it work
 */
enum class GradingCompany(
    val code: String,
    val title: String,
    val numberPattern: String,
    val numberExample: String,
    val page: String?,
    val grades: List<Grade>,
) {
    PSA(
        code = "psa",
        title = "PSA",
        numberPattern = "^[0-9]{5,10}$",
        numberExample = "00000000",
        page = "https://www.psacard.com/cert/{number}",
        grades =
            listOf(
                grade("10", "Gem Mint"),
                grade("9", "Mint"),
                grade("8.5"),
                grade("8", "Near Mint-Mint"),
                grade("7.5"),
                grade("7", "Near Mint"),
                grade("6.5"),
                grade("6", "Excellent-Mint"),
                grade("5.5"),
                grade("5", "Excellent"),
                grade("4.5"),
                grade("4", "Very Good-Excellent"),
                grade("3.5"),
                grade("3", "Very Good"),
                grade("2.5"),
                grade("2", "Good"),
                grade("1.5", "Fair"),
                grade("1", "Poor"),
                AUTHENTIC,
                AUTHENTIC_ALTERED,
            ),
    ),
    CGC(
        code = "cgc",
        title = "CGC",
        numberPattern = "^[0-9]{7,13}$",
        numberExample = "0000000000",
        page = "https://www.cgccards.com/certlookup/{number}/",
        grades =
            listOf(
                PRISTINE_10,
                // Not given any more, but still on slabs, and CGC says that it keeps its status.
                PERFECT_10,
                grade("10", "Gem Mint"),
                grade("9.5", "Mint+"),
                grade("9", "Mint"),
                grade("8.5", "NM/Mint+"),
                grade("8", "NM/Mint"),
                grade("7.5", "Near Mint+"),
                grade("7", "Near Mint"),
                grade("6.5", "Ex/NM+"),
                grade("6", "Ex/NM"),
                grade("5.5", "Excellent+"),
                grade("5", "Excellent"),
                grade("4.5", "VG/Ex+"),
                grade("4", "VG/Ex"),
                grade("3.5", "Very Good+"),
                grade("3", "Very Good"),
                grade("2.5", "Good+"),
                grade("2", "Good"),
                grade("1.5", "Fair"),
                grade("1", "Poor"),
                AUTHENTIC,
                AUTHENTIC_ALTERED,
            ),
    ),
    BGS(
        code = "bgs",
        title = "BGS",
        numberPattern = "^[0-9]{5,12}$",
        numberExample = "0000000000",
        page = "https://www.beckett.com/grading/card-lookup?item_type=BGS&item_id={number}",
        grades =
            listOf(
                Grade("black-label-10", "Black Label 10", "Pristine"),
                PRISTINE_10,
                grade("9.5", "Gem Mint"),
                grade("9", "Mint"),
                grade("8.5", "Near Mint-Mint+"),
                grade("8", "Near Mint-Mint"),
                grade("7.5", "Near Mint+"),
                grade("7", "Near Mint"),
                grade("6.5"),
                grade("6", "Excellent-Mint"),
                grade("5.5", "Excellent+"),
                grade("5", "Excellent"),
                grade("4.5", "Very Good-Excellent+"),
                grade("4", "Very Good-Excellent"),
                grade("3.5"),
                grade("3", "Very Good"),
                grade("2.5"),
                grade("2", "Good"),
                grade("1.5"),
                grade("1", "Poor"),
                AUTHENTIC,
                AUTHENTIC_ALTERED,
            ),
    ),
    TAG(
        code = "tag",
        title = "TAG",
        numberPattern = "^[A-Z0-9]{6,12}$",
        numberExample = "A0000000",
        page = "https://tagd.co/{number}",
        grades =
            listOf(
                PRISTINE_10,
                grade("10", "Gem Mint"),
                grade("9", "Mint"),
                grade("8.5"),
                grade("8"),
                grade("7.5"),
                grade("7"),
                grade("6.5"),
                grade("6"),
                grade("5.5"),
                grade("5"),
                grade("4.5"),
                grade("4"),
                grade("3.5"),
                grade("3"),
                grade("2.5"),
                grade("2"),
                grade("1.5"),
                grade("1", "Poor"),
                AUTHENTIC,
            ),
    ),
    ACE(
        code = "ace",
        title = "ACE",
        numberPattern = "^[0-9]{4,10}$",
        numberExample = "000000",
        page = "https://acegrading.com/cert/{number}",
        grades =
            listOf(
                grade("10", "Gem Mint"),
                grade("9", "Mint"),
                grade("8", "Near Mint - Mint"),
                grade("7", "Near Mint"),
                grade("6", "Excellent - Mint"),
                grade("5", "Excellent"),
                grade("4", "Very Good"),
                grade("3", "Good"),
                grade("2", "Fair"),
                grade("1", "Poor"),
                AUTHENTIC,
            ),
    ),
    AP(
        code = "ap",
        title = "AP",
        numberPattern = "^[0-9]{5,7}$",
        numberExample = "000000",
        page = "https://check.apgrading.de/?id={number}",
        grades =
            listOf(
                PERFECT_10,
                grade("10", "Gem Mint"),
                grade("9.5", "Mint+"),
                grade("9", "Mint"),
                grade("8.5", "NM - Mint"),
                grade("8", "NM - Mint"),
                grade("7.5", "NM"),
                grade("7", "NM"),
                grade("6.5", "EX - Mint"),
                grade("6", "EX - Mint"),
                grade("5.5", "EX"),
                grade("5", "EX"),
                grade("4.5", "VG - EX"),
                grade("4", "VG - EX"),
                grade("3.5", "VG"),
                grade("3", "VG"),
                grade("2.5", "Good"),
                grade("2", "Good"),
                grade("1.5", "Poor"),
                grade("1", "Poor"),
                AUTHENTIC,
            ),
    ),
    ;

    private val number = Regex(numberPattern)

    fun hasGrade(code: String): Boolean = grades.any { it.code == code }

    fun canHaveNumber(text: String): Boolean = number.matches(text)

    companion object {

        fun find(code: String): GradingCompany? = entries.firstOrNull { it.code == code }
    }
}

/** One whose code is what is shown. */
private fun grade(
    code: String,
    title: String? = null,
) = Grade(code, code, title)
