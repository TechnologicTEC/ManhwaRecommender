package com.manhwarec.rec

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
): EvalReport {
    val positives = library.filter { it.anilistId in eligibleIds && libraryWeight(it, cfg) > 0 }
    val hideN = (positives.size * holdout).toInt().coerceAtLeast(1)
    val rnd = Random(seed)
    var hit20 = 0.0; var hit50 = 0.0; var base20 = 0.0; var base50 = 0.0; var pctSum = 0.0; var pctN = 0

    repeat(folds) {
        val hidden = positives.shuffled(rnd).take(hideN)
        val hiddenIds = hidden.mapNotNull { it.anilistId }.toSet()
        val visible = library.filter { it.anilistId !in hiddenIds }
        val ranking = recommender.recommend(visible, emptySet(), limit = Int.MAX_VALUE).items.map { it.series.anilistId }
        hit20 += ranking.take(20).count { it in hiddenIds }.toDouble() / hiddenIds.size
        hit50 += ranking.take(50).count { it in hiddenIds }.toDouble() / hiddenIds.size
        val baseline = ranking.sortedByDescending { popularity[it] ?: 0 }
        base20 += baseline.take(20).count { it in hiddenIds }.toDouble() / hiddenIds.size
        base50 += baseline.take(50).count { it in hiddenIds }.toDouble() / hiddenIds.size
        val pos = ranking.withIndex().associate { it.value to it.index }
        hiddenIds.forEach { id -> pos[id]?.let { pctSum += 1.0 - it.toDouble() / (ranking.size - 1).coerceAtLeast(1); pctN++ } }
    }

    val dropped = library.filter { it.status == LibraryStatus.DROPPED && it.anilistId in eligibleIds }
    val droppedPct = dropped.mapNotNull { d ->
        val ranking = recommender.recommend(library - d, emptySet(), limit = Int.MAX_VALUE).items.map { it.series.anilistId }
        val i = ranking.indexOf(d.anilistId)
        if (i < 0) null else 1.0 - i.toDouble() / (ranking.size - 1).coerceAtLeast(1)
    }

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
): List<TuneResult> {
    val positives = library.filter { it.anilistId in eligibleIds && libraryWeight(it, cfg) > 0 }
    val hideN = (positives.size * holdout).toInt().coerceAtLeast(1)
    val rnd = Random(seed)
    val keys = ComponentWeights().asMap().keys.toList()
    // Per fold: component matrix (items x parts) and which rows are hidden positives.
    val foldData = (0 until folds).map {
        val hidden = positives.shuffled(rnd).take(hideN).mapNotNull { it.anilistId }.toSet()
        val items = recommender.recommend(library.filter { it.anilistId !in hidden }, emptySet(), limit = Int.MAX_VALUE).items
        val matrix = items.map { r -> DoubleArray(keys.size) { k -> r.components[keys[k]] ?: 0.5 } }
        val isHidden = items.map { it.series.anilistId in hidden }
        Triple(matrix, isHidden, hidden.size)
    }
    return grid.map { w ->
        val wv = keys.map { w.asMap().getValue(it) }.toDoubleArray()
        var h20 = 0.0; var h50 = 0.0
        for ((matrix, isHidden, n) in foldData) {
            val order = matrix.indices.sortedByDescending { i -> var s = 0.0; for (k in wv.indices) s += wv[k] * matrix[i][k]; s }
            h20 += order.take(20).count { isHidden[it] }.toDouble() / n
            h50 += order.take(50).count { isHidden[it] }.toDouble() / n
        }
        TuneResult(w, h20 / folds, h50 / folds)
    }.sortedByDescending { it.objective }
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
