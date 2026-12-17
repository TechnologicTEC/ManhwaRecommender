package com.manhwarec.matching

import kotlin.math.max
import kotlin.math.min

/** 1 - edit distance / longer length. */
fun levenshteinRatio(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var prev = IntArray(b.length + 1) { it }
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
        cur[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
        }
        val t = prev; prev = cur; cur = t
    }
    return 1.0 - prev[b.length].toDouble() / max(a.length, b.length)
}

/** Token-set ratio (as in fuzzywuzzy): compares the shared tokens against each side's full token set. */
fun tokenSetRatio(a: String, b: String): Double {
    val ta = a.split(' ').filter { it.isNotEmpty() }.toSortedSet()
    val tb = b.split(' ').filter { it.isNotEmpty() }.toSortedSet()
    if (ta.isEmpty() || tb.isEmpty()) return 0.0
    val inter = ta.intersect(tb).joinToString(" ")
    val sa = (listOf(inter) + (ta - tb)).filter { it.isNotEmpty() }.joinToString(" ")
    val sb = (listOf(inter) + (tb - ta)).filter { it.isNotEmpty() }.joinToString(" ")
    return maxOf(levenshteinRatio(inter, sa), levenshteinRatio(inter, sb), levenshteinRatio(sa, sb))
}

/**
 * Similarity in 0..1 of two raw titles. Subset matches ("Solo Leveling" vs "Solo Leveling: Ragnarok")
 * are capped at 0.9 so they can never be auto-accepted on their own.
 */
fun titleSimilarity(a: String, b: String): Double = normalizedSimilarity(normalizeTitle(a), normalizeTitle(b))

/** [titleSimilarity] for titles already passed through [normalizeTitle]. */
fun normalizedSimilarity(na: String, nb: String): Double {
    if (na.isEmpty() || nb.isEmpty()) return 0.0
    return max(levenshteinRatio(na, nb), 0.9 * tokenSetRatio(na, nb))
}

/** Best similarity between any title in [a] and any title in [b]. */
fun bestSimilarity(a: List<String>, b: List<String>): Double =
    a.maxOfOrNull { x -> b.maxOfOrNull { y -> titleSimilarity(x, y) } ?: 0.0 } ?: 0.0

data class MatchCandidate(val key: String, val titles: List<String>)

data class MatchResult(
    val best: MatchCandidate?,
    val score: Double,
    val runnerUp: MatchCandidate?,
    val runnerUpScore: Double,
    val ranked: List<Pair<MatchCandidate, Double>>,
) {
    /** High confidence: a near-exact title match that clearly beats the next candidate. */
    val confident: Boolean
        get() = best != null && score >= ACCEPT_SCORE && score - runnerUpScore >= ACCEPT_MARGIN

    companion object {
        const val ACCEPT_SCORE = 0.92
        const val ACCEPT_MARGIN = 0.05
    }
}

/** Best similarity between any query title and any of a candidate's titles. */
fun candidateScore(queries: List<String>, candidate: MatchCandidate): Double =
    queries.maxOfOrNull { q -> candidate.titles.maxOfOrNull { titleSimilarity(q, it) } ?: 0.0 } ?: 0.0

fun bestMatch(queries: List<String>, candidates: List<MatchCandidate>): MatchResult {
    val ranked = candidates.distinctBy { it.key }
        .map { it to candidateScore(queries, it) }
        .sortedByDescending { it.second }
    return MatchResult(
        best = ranked.getOrNull(0)?.first,
        score = ranked.getOrNull(0)?.second ?: 0.0,
        runnerUp = ranked.getOrNull(1)?.first,
        runnerUpScore = ranked.getOrNull(1)?.second ?: 0.0,
        ranked = ranked,
    )
}
