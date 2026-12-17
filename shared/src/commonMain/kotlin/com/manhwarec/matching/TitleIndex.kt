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

    /** Series keys by the first three letters of each word in their titles, so search compares only likely titles. */
    private val byWordStart: Map<String, Set<String>> by lazy {
        val m = HashMap<String, MutableSet<String>>()
        normalized.forEach { (key, titles) ->
            titles.forEach { t -> t.split(' ').forEach { w -> if (w.length >= 2) m.getOrPut(w.take(3)) { HashSet() }.add(key) } }
        }
        m
    }

    /** Builds the lookup tables now (they're otherwise built on the first search). */
    fun warmUp() { byWordStart.size }

    /**
     * In-app search: any stored title containing the query (normalised), shortest first; then, to
     * forgive typos, fuzzy matches among titles that share the start of a word with the query.
     */
    fun search(query: String, limit: Int = 20): List<String> {
        val q = normalizeTitle(query)
        if (q.isEmpty()) return emptyList()
        val contains = normalized.filter { (_, ts) -> ts.any { q in it } }.keys.sortedBy { display[it]?.length ?: 0 }
        if (contains.size >= limit) return contains.take(limit)
        val pool = q.split(' ').filter { it.length >= 2 }.flatMap { byWordStart[it.take(3)].orEmpty() }.toSet() - contains.toSet()
        val fuzzy = pool.asSequence()
            .map { key -> key to (normalized.getValue(key).maxOfOrNull { normalizedSimilarity(q, it) } ?: 0.0) }
            .filter { it.second >= 0.75 }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
        return (contains + fuzzy).take(limit)
    }
}
