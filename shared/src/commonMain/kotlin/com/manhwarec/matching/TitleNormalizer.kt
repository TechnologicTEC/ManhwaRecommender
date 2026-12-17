package com.manhwarec.matching

import com.manhwarec.stripDiacritics

private val yearSuffix = Regex("""\s*[(\[]\s*\d{4}\s*[)\]]\s*$""")
private val apostrophes = Regex("""['’‘`´]""")
private val nonWord = Regex("""[^\p{L}\p{N}]+""")

/** Normalises a title for comparison only. Never used to decide identity on its own. */
fun normalizeTitle(s: String): String {
    var t = stripDiacritics(s).lowercase().trim()
    t = t.replace(yearSuffix, "")
    t = t.replace("&", " and ")
    t = t.replace(apostrophes, "")
    t = t.replace(nonWord, " ").trim()
    if (t.startsWith("the ")) t = t.removePrefix("the ")
    return t.replace(Regex("\\s+"), " ")
}
