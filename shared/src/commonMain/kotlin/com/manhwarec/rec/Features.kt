package com.manhwarec.rec

import com.manhwarec.model.SeriesRecord
import kotlin.math.ln
import kotlin.math.sqrt

typealias SparseVec = Map<String, Double>

/** Genres and tags as weighted features, scaled so features every series has count for little. */
class FeatureSpace(records: Collection<SeriesRecord>, private val cfg: RecConfig) {
    private val idf: Map<String, Double>

    init {
        val df = HashMap<String, Int>()
        records.forEach { r -> raw(r).keys.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val n = records.size.coerceAtLeast(1)
        idf = df.mapValues { (_, d) -> ln((n + 1.0) / (d + 1.0)) + 1.0 }
    }

    fun raw(r: SeriesRecord): Map<String, Double> {
        val out = HashMap<String, Double>()
        r.genres.forEach { out["g:$it"] = 1.0 }
        r.tags.filter { it.rank >= cfg.minTagRank && it.name !in cfg.ignoredTags }.forEach { out["t:${it.name}"] = it.rank / 100.0 }
        return out
    }

    fun vector(r: SeriesRecord): SparseVec = normalize(raw(r).mapValues { (f, v) -> v * (idf[f] ?: 1.0) })

    companion object {
        fun normalize(v: Map<String, Double>): SparseVec {
            val norm = sqrt(v.values.sumOf { it * it })
            return if (norm == 0.0) emptyMap() else v.mapValues { it.value / norm }
        }

        fun dot(a: SparseVec, b: SparseVec): Double {
            val (small, big) = if (a.size <= b.size) a to b else b to a
            var s = 0.0
            for ((k, v) in small) s += v * (big[k] ?: continue)
            return s
        }

        /** Dot product and how many features the two vectors share. */
        fun dotShared(a: SparseVec, b: SparseVec): Pair<Double, Int> {
            val (small, big) = if (a.size <= b.size) a to b else b to a
            var s = 0.0
            var n = 0
            for ((k, v) in small) { val o = big[k] ?: continue; s += v * o; n++ }
            return s to n
        }

        fun label(feature: String) = feature.substringAfter(':')
        fun isTag(feature: String) = feature.startsWith("t:")
    }
}
