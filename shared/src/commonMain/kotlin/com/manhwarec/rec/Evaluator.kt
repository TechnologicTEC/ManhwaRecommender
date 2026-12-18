package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.model.LibraryStatus
import kotlin.random.Random

data class EvalReport(
    val folds: Int,
    val hiddenPerFold: Int,
    val eligiblePositives: Int,
    val hitRate20: Double,
    val hitRate50: Double,
    val baselineHitRate20: Double,
    val baselineHitRate50: Double,
    /** Where hidden positives landed, as a percentile of the pool (1.0 = top). */
    val hiddenMeanPercentile: Double,
    /** Where Dropped series land when hidden one at a time (lower is better). */
    val droppedMeanPercentile: Double?,
    val droppedCount: Int,
    /**
     * Where Tried series land when hidden one at a time, only when asked for ([evaluate]'s `rankTried`).
     * Tried is neither a hidden positive nor counted as Dropped; this just shows where they'd come back.
     */
    val triedMeanPercentile: Double? = null,
    val triedCount: Int = 0,
)

/**
 * Holdout test on your own history: hide some series you liked, rebuild the profile from the rest,
 * and see whether the hidden ones come back near the top. Compared with plain popularity.
 */
fun evaluate(
    recommender: Recommender,
    library: List<LibraryItem>,
    eligibleIds: Set<Int>,
    popularity: Map<Int, Int>,
    cfg: RecConfig = RecConfig(),
    folds: Int = 10,
    holdout: Double = 0.2,
    seed: Int = 42,
    /** Also rank each Tried series hidden on its own (one more ranking per series, so off on the phone). */
    rankTried: Boolean = false,
    /** Called after each ranking, with how many are done out of how many. */
    progress: (Int, Int) -> Unit = { _, _ -> },
): EvalReport {
    val positives = library.filter { it.anilistId in eligibleIds && libraryWeight(it, cfg) > 0 }
    val hideN = (positives.size * holdout).toInt().coerceAtLeast(1)
    val rnd = Random(seed)
    var hit20 = 0.0; var hit50 = 0.0; var base20 = 0.0; var base50 = 0.0; var pctSum = 0.0; var pctN = 0
    val dropped = library.filter { it.status == LibraryStatus.DROPPED && it.anilistId in eligibleIds }
    val tried = if (rankTried) library.filter { it.status == LibraryStatus.TRIED && it.anilistId in eligibleIds } else emptyList()
    val total = folds + dropped.size + tried.size

    repeat(folds) { fold ->
        val hidden = positives.shuffled(rnd).take(hideN)
        val hiddenIds = hidden.mapNotNull { it.anilistId }.toSet()
        // Nothing to hide (no series you liked in the catalogue): every rate is 0, not 0 / 0.
        val n = hiddenIds.size.coerceAtLeast(1)
        val visible = library.filter { it.anilistId !in hiddenIds }
        val ranking = recommender.recommend(visible, emptySet(), limit = Int.MAX_VALUE, explain = false).items.map { it.series.anilistId }
        hit20 += ranking.take(20).count { it in hiddenIds }.toDouble() / n
        hit50 += ranking.take(50).count { it in hiddenIds }.toDouble() / n
        val baseline = ranking.sortedByDescending { popularity[it] ?: 0 }
        base20 += baseline.take(20).count { it in hiddenIds }.toDouble() / n
        base50 += baseline.take(50).count { it in hiddenIds }.toDouble() / n
        val pos = ranking.withIndex().associate { it.value to it.index }
        hiddenIds.forEach { id -> pos[id]?.let { pctSum += 1.0 - it.toDouble() / (ranking.size - 1).coerceAtLeast(1); pctN++ } }
        progress(fold + 1, total)
    }

    /** Where [d] lands when it alone is hidden: 1.0 = top of the pool. */
    fun percentileHidden(d: LibraryItem): Double? {
        val ranking = recommender.recommend(library - d, emptySet(), limit = Int.MAX_VALUE, explain = false).items.map { it.series.anilistId }
        val i = ranking.indexOf(d.anilistId)
        return if (i < 0) null else 1.0 - i.toDouble() / (ranking.size - 1).coerceAtLeast(1)
    }
    val droppedPct = dropped.mapIndexedNotNull { n, d -> percentileHidden(d).also { progress(folds + n + 1, total) } }
    val triedPct = tried.mapIndexedNotNull { n, d -> percentileHidden(d).also { progress(folds + dropped.size + n + 1, total) } }

    return EvalReport(
        folds = folds,
        hiddenPerFold = hideN,
        eligiblePositives = positives.size,
        hitRate20 = hit20 / folds,
        hitRate50 = hit50 / folds,
        baselineHitRate20 = base20 / folds,
        baselineHitRate50 = base50 / folds,
        hiddenMeanPercentile = if (pctN == 0) 0.0 else pctSum / pctN,
        droppedMeanPercentile = droppedPct.takeIf { it.isNotEmpty() }?.average(),
        droppedCount = droppedPct.size,
        triedMeanPercentile = triedPct.takeIf { it.isNotEmpty() }?.average(),
        triedCount = triedPct.size,
    )
}

data class TuneResult(val weights: ComponentWeights, val hitRate20: Double, val hitRate50: Double) {
    val objective get() = (hitRate20 + hitRate50) / 2
}

/**
 * Grid-searches the six component weights on holdout folds. The parts of each score don't depend on
 * the weights, so each fold is scored once and every weight combination is just a re-ranking.
 */
fun tuneWeights(
    recommender: Recommender,
    library: List<LibraryItem>,
    eligibleIds: Set<Int>,
    cfg: RecConfig = RecConfig(),
    folds: Int = 10,
    holdout: Double = 0.2,
    seed: Int = 1000,
    grid: List<ComponentWeights> = defaultGrid(),
    /** Called after each fold is scored, with how many are done out of [folds]. */
    progress: (Int, Int) -> Unit = { _, _ -> },
): List<TuneResult> {
    val positives = library.filter { it.anilistId in eligibleIds && libraryWeight(it, cfg) > 0 }
    val hideN = (positives.size * holdout).toInt().coerceAtLeast(1)
    val rnd = Random(seed)
    val keys = ComponentWeights().asMap().keys.toList()
    // Per fold: component matrix (items x parts) and which rows are hidden positives.
    val foldData = (0 until folds).map { fold ->
        val hidden = positives.shuffled(rnd).take(hideN).mapNotNull { it.anilistId }.toSet()
        val items = recommender.recommend(library.filter { it.anilistId !in hidden }, emptySet(), limit = Int.MAX_VALUE, explain = false).items
        val matrix = Array(items.size) { i -> DoubleArray(keys.size) { k -> items[i].components[keys[k]] ?: 0.5 } }
        val isHidden = BooleanArray(items.size) { items[it].series.anilistId in hidden }
        progress(fold + 1, folds)
        Triple(matrix, isHidden, hidden.size)
    }
    return grid.map { w ->
        val wv = keys.map { w.asMap().getValue(it) }.toDoubleArray()
        var h20 = 0.0; var h50 = 0.0
        for ((matrix, isHidden, n) in foldData) {
            val (top20, top50) = hiddenInTop(matrix, isHidden, wv)
            h20 += top20.toDouble() / n.coerceAtLeast(1)
            h50 += top50.toDouble() / n.coerceAtLeast(1)
        }
        TuneResult(w, h20 / folds, h50 / folds)
    }.sortedByDescending { it.objective }
}

/**
 * How many hidden rows land in the top 20 and top 50 when rows are ranked by weights · row, highest
 * first, ties in list order (the same as a stable sort). Keeps only the best 50, so it doesn't sort
 * thousands of rows for each of thousands of weight combinations.
 */
internal fun hiddenInTop(matrix: Array<DoubleArray>, isHidden: BooleanArray, weights: DoubleArray): Pair<Int, Int> {
    val k = 50
    val topScore = DoubleArray(k)
    val topHidden = BooleanArray(k)
    var n = 0
    for (i in matrix.indices) {
        val row = matrix[i]
        var s = 0.0
        for (j in weights.indices) s += weights[j] * row[j]
        if (n == k && s <= topScore[k - 1]) continue // a tie with the last place comes after it, so it's out
        var pos = if (n < k) n++ else k - 1
        while (pos > 0 && topScore[pos - 1] < s) { topScore[pos] = topScore[pos - 1]; topHidden[pos] = topHidden[pos - 1]; pos-- }
        topScore[pos] = s
        topHidden[pos] = isHidden[i]
    }
    var h20 = 0; var h50 = 0
    for (i in 0 until n) if (topHidden[i]) { h50++; if (i < 20) h20++ }
    return h20 to h50
}

fun defaultGrid(): List<ComponentWeights> {
    val out = mutableListOf<ComponentWeights>()
    for (t in listOf(0.1, 0.2, 0.3, 0.4)) for (n in listOf(0.0, 0.1, 0.2, 0.3)) for (c in listOf(0.1, 0.2, 0.3, 0.4))
        for (q in listOf(0.0, 0.1, 0.2)) for (p in listOf(0.0, 0.1, 0.2, 0.3)) for (m in listOf(0.0, 0.05, 0.1, 0.2)) {
            val sum = t + n + c + q + p + m
            out += ComponentWeights(t / sum, n / sum, c / sum, q / sum, p / sum, m / sum)
        }
    return out
}

/** Below this many series you liked (in the catalogue), a holdout test hides too few to tune on. */
const val MIN_POSITIVES_TO_TUNE = 20

/** What tuning found: the weights in use and the best ones found, both checked on the same fresh folds. */
data class TuneSummary(
    val positives: Int,
    val current: EvalReport,
    val tuned: EvalReport,
    val tunedWeights: ComponentWeights,
) {
    /** The tuned weights find more hidden series than the current ones (by at least half a point). */
    val improves: Boolean get() = (tuned.hitRate20 + tuned.hitRate50) / 2 > (current.hitRate20 + current.hitRate50) / 2 + 0.005
}

/**
 * Tunes the six component weights on your library and checks the result: searches the weights on one
 * set of holdout folds, then runs the current and the best weights on a fresh set of folds, so the
 * comparison isn't flattered by the search. Null when there are fewer than [MIN_POSITIVES_TO_TUNE]
 * series you liked. Used by `mr eval --tune` and by the phone's Settings.
 */
fun tuneAndCheck(
    catalog: Collection<CatalogSeries>,
    library: List<LibraryItem>,
    cfg: RecConfig,
    folds: Int = 10,
    /** Which step is running ("tune" or "check"), and how far along it is. */
    progress: (String, Int, Int) -> Unit = { _, _, _ -> },
): TuneSummary? {
    val rec = Recommender(catalog, cfg)
    val eligible = catalog.filter(rec::isEligible).map { it.anilistId }.toSet()
    val positives = library.count { it.anilistId in eligible && libraryWeight(it, cfg) > 0 }
    if (positives < MIN_POSITIVES_TO_TUNE) return null
    val popularity = catalog.associate { it.anilistId to (it.record.popularity ?: 0) }
    val best = tuneWeights(rec, library, eligible, cfg, folds) { d, t -> progress("tune", d, t) }.first().weights
    var offset = 0
    val current = evaluate(rec, library, eligible, popularity, cfg, folds) { d, t -> offset = t; progress("check", d, 2 * t) }
    val tunedCfg = cfg.copy(weights = best)
    val tuned = evaluate(Recommender(catalog, tunedCfg), library, eligible, popularity, tunedCfg, folds) { d, t -> progress("check", offset + d, 2 * t) }
    return TuneSummary(positives, current, tuned, best)
}
