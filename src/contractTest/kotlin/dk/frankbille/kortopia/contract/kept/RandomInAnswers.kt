package dk.frankbille.kortopia.contract.kept

import dk.frankbille.kortopia.contract.http.Answer

/** Hides the values of these names in an address that the server made: they are random each time. */
fun KeptAnswers.callQueryValues(
    address: String,
    vararg names: String,
) {
    for (name in names) {
        val value = Regex("[?&]$name=([^&]+)").find(address) ?: error("There is no '$name' in $address")
        call(value.groupValues[1], "a random $name")
    }
}

/** Hides what is in the cookies of an answer, and the day that they are good until, which is counted from now. */
fun KeptAnswers.callCookies(answer: Answer) {
    for (cookie in answer.headers["set-cookie"].orEmpty()) {
        val value = cookie.substringAfter('=').substringBefore(';')
        if (value.isNotEmpty()) {
            call(value, "the value of ${cookie.substringBefore('=')}")
        }
        val expires = Regex("Expires=([^;]+)").find(cookie)?.groupValues?.get(1)
        // 1970 is how a cookie is taken away, and is the same each time.
        if (expires != null && "1970" !in expires) {
            call(expires, "a day and time that is Max-Age from now")
        }
    }
}
