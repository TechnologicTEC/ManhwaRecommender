package com.manhwarec.model

/**
 * What a recommendation list holds. Manhwa comes first on purpose: wherever the two compete (a tie in
 * search, the nightly job's request budget, which list opens first) manhwa wins.
 */
enum class SeriesKind(val country: String, val label: String, /** "… you haven't read", in a sentence. */ val plural: String) {
    MANHWA("KR", "Manhwa", "Korean series"),
    MANGA("JP", "Manga", "manga"),
    ;

    companion object {
        fun ofCountry(country: String?): SeriesKind? = entries.firstOrNull { it.country == country }

        /** Sorts manhwa first, then manga, then everything else. */
        fun rank(country: String?): Int = ofCountry(country)?.ordinal ?: entries.size
    }
}
