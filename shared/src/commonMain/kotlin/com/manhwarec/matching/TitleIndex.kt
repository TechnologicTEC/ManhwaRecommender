package com.manhwarec.matching

/** Every stored title of every known series, for fuzzy lookups and in-app search. */
class TitleIndex(entries: Map<String, List<String>>) {
    private val display: Map<String, String> = entries.mapValues { it.value.firstOrNull().orEmpty() }
    private val normalized: Map<String, List<String>> =
        entries.mapValues { (_, titles) -> titles.map(::normalizeTitle).filter { it.isNotEmpty() }.distinct() }
    private val raw = entries

    fun displayTitle(key: String): String? = display[key]
    val size: Int get() = raw.size

    /** Series whose stored titles best match any query (score ≥ [minScore]), best first. */
    fun candidates(queries: List<String>, limit: Int = 8, minScore: Double = 0.6): List<MatchCandidate> {
        val nq = queries.map(::normalizeTitle).filter { it.isNotEmpty() }.distinct()
        if (nq.isEmpty()) return emptyList()
        return normalized.asSequence()
            .map { (key, titles) -> key to (nq.maxOf { q -> titles.maxOfOrNull { normalizedSimilarity(q, it) } ?: 0.0 }) }
            .filter { it.second >= minScore }
            .sortedByDescending { it.second }
            .take(limit)
            .map { (key, _) -> MatchCandidate(key, raw.getValue(key)) }
            .toList()
    }

    /** In-app search: any stored title containing the query (normalised), then fuzzy matches. */
    fun search(query: String, limit: Int = 20): List<String> {
        val q = normalizeTitle(query)
        if (q.isEmpty()) return emptyList()
        val contains = normalized.filter { (_, ts) -> ts.any { q in it } }.keys
        val fuzzy = candidates(listOf(query), limit, 0.75).map { it.key }
        return (contains.sortedBy { display[it]?.length ?: 0 } + fuzzy).distinct().take(limit)
    }
}
