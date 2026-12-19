package com.briefradar.app.nlp

/**
 * Normalizes messy Romanized Hindi (Hinglish) spelling variations into canonical tokens
 * for deterministic matching without mutating the original quote shown to the user.
 */
object HinglishCanonicalizer {

    private val WORD_MAP = mapOf(
        "kl" to "kal",
        "kalh" to "kal",
        "prso" to "parso",
        "prsn" to "parso",
        "parson" to "parso",
        "aj" to "aaj",
        "bje" to "baje",
        "bajey" to "baje",
        "subh" to "subah",
        "subha" to "subah",
        "sbh" to "subah",
        "sham" to "shaam",
        "shyam" to "shaam",
        "rat" to "raat",
        "krna" to "karna",
        "kerna" to "karna",
        "krne" to "karne",
        "kr" to "kar",
        "kro" to "karo",
        "krdo" to "kardo",
        "krde" to "karde",
        "krdega" to "kardega",
        "bhj" to "bhej",
        "bhjo" to "bhejo",
        "bhejna" to "bhejna",
        "bna" to "bana",
        "bnana" to "banana",
        "bnao" to "banao",
        "diyo" to "dio",
        "aayo" to "aaio",
        "aayio" to "aaio",
        "nhi" to "nahi",
        "nai" to "nahi",
        "ni" to "nahi",
        "kya" to "kya",
        "ky" to "kya",
        "plz" to "please",
        "pls" to "please",
        "tmrw" to "tomorrow",
        "tmw" to "tomorrow",
        "2mrw" to "tomorrow",
        "tommorow" to "tomorrow",
        "tomorow" to "tomorrow",
        "tommrow" to "tomorrow",
        "tomrw" to "tomorrow",
        "tomo" to "tomorrow",
        "2day" to "today",
        "tday" to "today",
        "aan" to "aana",
        "bhool" to "bhulna",
        "bhul" to "bhulna",
        "bhl" to "bhulna",
        "yad" to "yaad",
        "rkh" to "rakhna",
        "clg" to "college",
        "cllg" to "college",
        "ofc" to "office",
        "lappy" to "laptop",
        "chgr" to "charger",
        "btao" to "batao",
        "btana" to "batana",
        "aa rha" to "aa raha",
        "aarha" to "aa raha",
        "chalega" to "chalega",
        "chlega" to "chalega",
        "cncl" to "cancel",
        "postpne" to "postpone",
        "submt" to "submit",
        "asgn" to "assignment",
        "assgn" to "assignment",
        "dedline" to "deadline"
    )

    private val TOKEN_REGEX = Regex("""[a-zA-Z0-9'@:./-]+""")

    fun canonicalize(input: String): String {
        val lower = input.lowercase()
        return TOKEN_REGEX.replace(lower) { match ->
            WORD_MAP[match.value] ?: match.value
        }
    }
}
