package com.manhwarec.rec

import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.model.SeriesKind
import com.manhwarec.model.SeriesRecord
import com.manhwarec.rec.ComponentWeights.Companion.COMMUNITY
import com.manhwarec.rec.ComponentWeights.Companion.MOMENTUM
import com.manhwarec.rec.ComponentWeights.Companion.NEIGHBOURS
import com.manhwarec.rec.ComponentWeights.Companion.POPULARITY
import com.manhwarec.rec.ComponentWeights.Companion.QUALITY
import com.manhwarec.rec.ComponentWeights.Companion.TASTE
import kotlin.math.ln
import kotlin.math.roundToInt

enum class SeriesStatusFilter { ONGOING, COMPLETED }

data class RecFilter(
    /** AniList main genres. Empty = all. */
    val genres: Set<String> = emptySet(),
    /** True: a series must have every chosen genre. False: any of them. */
    val matchAll: Boolean = true,
    val status: SeriesStatusFilter? = null,
    val minChapters: Int? = null,
    /** First came out in this year or later. Null = no lower limit. */
    val fromYear: Int? = null,
    /** First came out in this year or earlier. Null = no upper limit. */
    val toYear: Int? = null,
)

/** "2019–2023", "since 2020", "up to 2015", or null when neither year is set. */
fun yearsText(from: Int?, to: Int?): String? = when {
    from != null && to != null -> if (from == to) "$from" else "$from–$to"
    from != null -> "since $from"
    to != null -> "up to $to"
    else -> null
}

data class Recommendation(
    val series: CatalogSeries,
    val score: Double,
    /** Each part as a 0–1 percentile within the candidate pool. */
    val components: Map<String, Double>,
    val reasons: List<String>,
)

data class RecResult(
    val items: List<Recommendation>, val poolSize: Int, val skippedUnknownChapters: Int,
    /** Left out because a year filter is on and AniList doesn't know when they started. */
    val skippedUnknownYear: Int = 0,
)

data class GenreShare(val genre: String, val share: Double, val catalogueCount: Int)

/**
 * Scores every eligible catalogue series against your library. Explainable by construction: the
 * score is a weighted sum of six parts, and the reasons are the parts that contributed most.
 *
 * A recommender only holds the series of its own countries ([RecConfig.countries]): the rest of
 * [all] is ignored. So the manhwa lists are the same whether or not the catalogue also holds manga,
 * and the manga lists come from a second recommender ([forKind]). Your library still counts whatever
 * its country: a library series from elsewhere is described from its own record.
 */
class Recommender(all: Collection<CatalogSeries>, private val cfg: RecConfig = RecConfig()) {
    val config: RecConfig get() = cfg
    private val catalog: List<CatalogSeries> = all.filter { it.record.country in cfg.countries }
    /** Manhwa, manga… when this recommender is for exactly one of them. */
    val kind: SeriesKind? = cfg.countries.singleOrNull()?.let(SeriesKind::ofCountry)
    private val byId: Map<Int, CatalogSeries> = catalog.associateBy { it.anilistId }
    private val features = FeatureSpace(catalog.map { it.record }, cfg)
    private val vectors: Map<Int, SparseVec> = catalog.associate { it.anilistId to features.vector(it.record) }

    /**
     * The same vectors with numbered features, sorted, for the scoring loop: comparing two of them is
     * a walk along two arrays instead of thousands of text lookups. A feature no catalogue series has
     * can't match a candidate, so it's left out of these (it changes neither a dot product nor a count).
     */
    private val featureIds: Map<String, Int> = HashMap<String, Int>().also { ids ->
        vectors.values.forEach { v -> v.keys.forEach { f -> if (f !in ids) ids[f] = ids.size } }
    }
    private val packed: Map<Int, Packed> = vectors.mapValues { pack(it.value) }

    private class Packed(val ids: IntArray, val values: DoubleArray)

    private fun pack(v: SparseVec): Packed {
        val known = v.entries.mapNotNull { (f, x) -> featureIds[f]?.let { it to x } }.sortedBy { it.first }
        return Packed(IntArray(known.size) { known[it].first }, DoubleArray(known.size) { known[it].second })
    }

    /** Dot product and the number of shared features, as [FeatureSpace.dotShared]. */
    private fun dotShared(a: Packed, b: Packed): Pair<Double, Int> {
        var i = 0; var j = 0; var s = 0.0; var n = 0
        val ai = a.ids; val bi = b.ids
        while (i < ai.size && j < bi.size) {
            val x = ai[i]; val y = bi[j]
            when {
                x == y -> { s += a.values[i] * b.values[j]; n++; i++; j++ }
                x < y -> i++
                else -> j++
            }
        }
        return s to n
    }

    /** AniList community recommendations, in both directions (a → b and b → a add up). */
    private val edges: Map<Int, Map<Int, Int>> = buildMap<Int, MutableMap<Int, Int>> {
        for (s in catalog) for (r in s.record.recommendations) {
            getOrPut(s.anilistId) { mutableMapOf() }.merge(r.toAnilistId, r.rating, Int::plus)
            getOrPut(r.toAnilistId) { mutableMapOf() }.merge(s.anilistId, r.rating, Int::plus)
        }
    }

    fun isEligible(s: CatalogSeries): Boolean {
        val r = s.record
        return r.country in cfg.countries && r.format !in cfg.excludedFormats &&
            (cfg.includeAdult || !r.isAdult) && r.status != "NOT_YET_RELEASED"
    }

    /** Main genres in the catalogue, ordered by how much of your (positively weighted) history has them. */
    fun genreOrder(library: List<LibraryItem>): List<GenreShare> {
        val pos = library.mapNotNull { item -> item.record?.let { it to libraryWeight(item, cfg) } }.filter { it.second > 0 }
        val total = pos.sumOf { it.second }.takeIf { it > 0 } ?: 1.0
        val counts = byId.values.filter(::isEligible).flatMap { it.record.genres }.groupingBy { it }.eachCount()
        return counts.keys.map { g ->
            GenreShare(g, pos.filter { g in it.first.genres }.sumOf { it.second } / total, counts.getValue(g))
        }.sortedWith(compareByDescending<GenreShare> { it.share }.thenByDescending { it.catalogueCount })
    }

    fun recommend(
        library: List<LibraryItem>,
        excluded: Set<Int>,
        filter: RecFilter = RecFilter(),
        limit: Int = 20,
        /** False skips writing reasons (the evaluation ranks every series and never shows them). */
        explain: Boolean = true,
        /**
         * Keep only these series in the result. Everything is still scored, so each part stays a percentile
         * within the whole pool. Only "Worth another try" uses this; recommendation lists never do.
         */
        onlyIds: Set<Int>? = null,
    ): RecResult {
        val weighted = library.mapNotNull { item ->
            val rec = item.record ?: return@mapNotNull null
            val w = libraryWeight(item, cfg)
            if (w == 0.0) null else Triple(item, w, vectors[rec.anilistId] ?: features.vector(rec))
        }
        val profile = FeatureSpace.normalize(buildMap {
            for ((_, w, v) in weighted) for ((f, x) in v) merge(f, w * x, Double::plus)
        })
        val positives = weighted.filter { it.second > 0 }
        val posVecs = positives.map { pack(it.third) }
        val posWeights = DoubleArray(positives.size) { positives[it].second }
        val dense = DoubleArray(featureIds.size).also { d -> profile.forEach { (f, x) -> featureIds[f]?.let { d[it] = x } } }
        // Library series by AniList ID, in library order, for the community part.
        val weightedIndex = HashMap<Int, Int>().also { m -> weighted.forEachIndexed { i, t -> m.putIfAbsent(t.first.record!!.anilistId, i) } }
        val libraryIds = library.mapNotNull { it.anilistId }.toSet()

        var unknownChapters = 0
        var unknownYear = 0
        val genreSet = filter.genres.map { it.lowercase() }.toSet()
        val pool = byId.values.filter { s ->
            if (s.anilistId in excluded || s.anilistId in libraryIds || !isEligible(s)) return@filter false
            val r = s.record
            if (genreSet.isNotEmpty()) {
                val g = r.genres.map { it.lowercase() }.toSet()
                if (filter.matchAll && !g.containsAll(genreSet)) return@filter false
                if (!filter.matchAll && g.none { it in genreSet }) return@filter false
            }
            when (filter.status) {
                SeriesStatusFilter.ONGOING -> if (r.status != "RELEASING" && r.status != "HIATUS") return@filter false
                SeriesStatusFilter.COMPLETED -> if (r.status != "FINISHED") return@filter false
                null -> {}
            }
            if (filter.minChapters != null) {
                val ch = knownChapters(s)
                if (ch == null) { unknownChapters++; return@filter false }
                if (ch < filter.minChapters) return@filter false
            }
            // Last, so "year unknown" only counts series that pass everything else.
            if (filter.fromYear != null || filter.toYear != null) {
                val y = r.startYear
                if (y == null) { unknownYear++; return@filter false }
                if (filter.fromYear != null && y < filter.fromYear) return@filter false
                if (filter.toYear != null && y > filter.toYear) return@filter false
            }
            true
        }
        if (pool.isEmpty()) return RecResult(emptyList(), 0, unknownChapters, unknownYear)

        class Raw(
            val s: CatalogSeries, val taste: Double, val neighbours: Double, val near: List<Pair<LibraryItem, Double>>,
            val community: Double, val communityFrom: List<LibraryItem>, val quality: Double?, val popularity: Double,
            val muGain: Double?, val trend: Double?, val popGrowth: Double?, val followsGrowth: Double?,
        )

        val sims = DoubleArray(positives.size)
        val topK = cfg.neighbourCount.coerceAtLeast(0)
        val top = DoubleArray(topK)
        val raws = pool.map { s ->
            val v = vectors.getValue(s.anilistId)
            val pv = packed.getValue(s.anilistId)
            // Similarity to each series you liked; the neighbours part averages the best few (weight × similarity).
            var filled = 0
            for (j in posVecs.indices) {
                val (dot, shared) = dotShared(posVecs[j], pv)
                val sim = dot * shared / (shared + cfg.overlapShrink)
                sims[j] = sim
                val p = posWeights[j] * sim
                if (topK == 0) continue
                if (filled < topK) { top[filled++] = p; var k = filled - 1; while (k > 0 && top[k - 1] < top[k]) { val t = top[k]; top[k] = top[k - 1]; top[k - 1] = t; k-- } }
                else if (p > top[topK - 1]) { top[topK - 1] = p; var k = topK - 1; while (k > 0 && top[k - 1] < top[k]) { val t = top[k]; top[k] = top[k - 1]; top[k - 1] = t; k-- } }
            }
            var topSum = 0.0
            for (k in 0 until filled) topSum += top[k]
            val neighbours = if (filled == 0) 0.0 else topSum / filled
            // The two closest (above the reason threshold), earlier library order first on ties.
            var n1 = -1; var n2 = -1
            for (j in posVecs.indices) {
                if (sims[j] < cfg.reasonSimilarity) continue
                val p = posWeights[j] * sims[j]
                if (n1 < 0 || p > posWeights[n1] * sims[n1]) { n2 = n1; n1 = j }
                else if (n2 < 0 || p > posWeights[n2] * sims[n2]) n2 = j
            }
            val near = listOfNotNull(n1.takeIf { it >= 0 }, n2.takeIf { it >= 0 }).map { positives[it].first to sims[it] }
            val e = edges[s.anilistId].orEmpty()
            val contributions = e.mapNotNull { (id, votes) ->
                val i = weightedIndex[id] ?: return@mapNotNull null
                Triple(i, weighted[i].first, weighted[i].second * ln(1.0 + votes))
            }.sortedBy { it.first }.map { it.second to it.third }
            var taste = 0.0
            for (k in pv.ids.indices) taste += dense[pv.ids[k]] * pv.values[k]
            Raw(
                s = s,
                taste = taste * v.size / (v.size + cfg.overlapShrink),
                neighbours = neighbours,
                near = near,
                community = contributions.sumOf { it.second },
                communityFrom = contributions.filter { it.second > 0 }.sortedByDescending { it.second }.take(2).map { it.first },
                quality = quality(s),
                popularity = ln(1.0 + (s.record.popularity ?: 0)),
                muGain = muMonthlyGain(s),
                trend = s.record.trending?.let { t -> t / ln(2.0 + (s.record.popularity ?: 0)) },
                popGrowth = growth(s.delta?.pop30d, s.delta?.pop7d, s.record.popularity, cfg.momentumPopularityPrior),
                followsGrowth = growth(s.delta?.follows30d, s.delta?.follows7d, s.stats?.mdFollows, cfg.momentumFollowsPrior),
            )
        }

        val pTaste = percentiles(raws.map { it.taste })
        val pNear = percentiles(raws.map { it.neighbours })
        val pComm = percentiles(raws.map { it.community })
        val pQual = percentiles(raws.map { it.quality })
        val pPop = percentiles(raws.map { it.popularity })
        val pGain = percentiles(raws.map { it.muGain })
        val pTrend = percentiles(raws.map { it.trend })
        val pPopGrowth = percentiles(raws.map { it.popGrowth })
        val pFollowsGrowth = percentiles(raws.map { it.followsGrowth })
        val w = cfg.weights.asMap()

        val scored = raws.indices.map { i ->
            // Our own 7/30-day history when it exists; otherwise today's signals from AniList and MangaUpdates.
            val own = listOfNotNull(
                pPopGrowth[i].takeIf { raws[i].popGrowth != null }, pFollowsGrowth[i].takeIf { raws[i].followsGrowth != null },
            )
            val momentum = if (own.isNotEmpty()) own.average() else listOfNotNull(
                pGain[i].takeIf { raws[i].muGain != null }, pTrend[i].takeIf { raws[i].trend != null },
            ).maxOrNull() ?: 0.5
            val comps = mapOf(
                TASTE to pTaste[i], NEIGHBOURS to pNear[i], COMMUNITY to pComm[i],
                QUALITY to pQual[i], POPULARITY to pPop[i], MOMENTUM to momentum,
            )
            val score = comps.entries.sumOf { (k, v) -> (w[k] ?: 0.0) * v }
            Triple(i, score, comps)
        }.sortedByDescending { it.second }

        val items = scored.filter { onlyIds == null || raws[it.first].s.anilistId in onlyIds }.take(limit).map { (i, score, comps) ->
            val r = raws[i]
            Recommendation(r.s, score, comps, if (explain) explain(r.s, comps, r.near, r.communityFrom, r.muGain, profile) else emptyList())
        }
        return RecResult(items, pool.size, unknownChapters, unknownYear)
    }

    private fun explain(
        s: CatalogSeries, comps: Map<String, Double>, near: List<Pair<LibraryItem, Double>>,
        communityFrom: List<LibraryItem>, muGain: Double?, profile: SparseVec,
    ): List<String> {
        val w = cfg.weights.asMap()
        val reasons = mutableListOf<Pair<Double, String>>()
        fun contribution(k: String) = (w[k] ?: 0.0) * (comps[k] ?: 0.0)
        fun name(i: LibraryItem) = "${i.title} (${i.status.reasonLabel(i.rating)})"

        if (near.isNotEmpty()) {
            // Closest series in your library: the concrete face of the taste and similarity parts.
            reasons += (contribution(NEIGHBOURS) + contribution(TASTE)) to "Similar to ${near.joinToString(" and ") { name(it.first) }}"
        }
        if (communityFrom.isNotEmpty() && (comps[COMMUNITY] ?: 0.0) >= 0.6) {
            reasons += contribution(COMMUNITY) to "AniList readers of ${communityFrom.joinToString(" and ") { it.title }} recommend it"
        }
        val v = vectors.getValue(s.anilistId)
        // Prefer specific tags ("Murim", "Regression") over broad genres in the explanation.
        val shared = v.keys.filter { FeatureSpace.label(it) !in cfg.reasonSkipTags }
            .mapNotNull { f -> (profile[f] ?: 0.0).let { p -> if (p > 0) f to p * v.getValue(f) else null } }
            .sortedWith(compareByDescending<Pair<String, Double>> { FeatureSpace.isTag(it.first) }.thenByDescending { it.second })
            .take(3).map { FeatureSpace.label(it.first) }
        if (shared.isNotEmpty()) reasons += contribution(TASTE) * 0.9 to "Matches your taste: ${shared.joinToString(", ")}"

        val st = s.stats
        when {
            st?.muBayesian != null && (st.muVotes ?: 0) >= 50 && st.muBayesian >= 7.8 ->
                reasons += contribution(QUALITY) to "Rated ${fmt1(st.muBayesian)} on MangaUpdates (${compact(st.muVotes!!)} votes)"
            (s.record.meanScore ?: 0) >= 78 ->
                reasons += contribution(QUALITY) to "AniList score ${s.record.meanScore}%"
            st?.mdBayesian != null && st.mdBayesian >= 8.0 ->
                reasons += contribution(QUALITY) to "Rated ${fmt1(st.mdBayesian)} on MangaDex"
        }
        val growing = growthReason(s)
        if (growing != null && (comps[MOMENTUM] ?: 0.0) >= 0.6) {
            reasons += contribution(MOMENTUM) to growing
        } else if (muGain != null && muGain >= 0.25 && st?.muOldRankMonth != null && st.muRankMonth != null) {
            reasons += contribution(MOMENTUM) to "Climbing MangaUpdates' monthly chart: #${st.muOldRankMonth} -> #${st.muRankMonth}"
        } else if ((comps[MOMENTUM] ?: 0.0) >= 0.9 && (s.record.trending ?: 0) > 0) {
            reasons += contribution(MOMENTUM) to "Trending on AniList right now"
        }
        if ((comps[POPULARITY] ?: 0.0) >= 0.95 && s.record.popularity != null) {
            reasons += contribution(POPULARITY) to "Widely read: ${compact(s.record.popularity)} AniList members"
        }
        // Only parts that actually moved the score are given as reasons.
        return reasons.filter { it.first > 0.0 }.sortedByDescending { it.first }.take(3).map { it.second }
            .ifEmpty { listOf("Popular and well rated among ${(kind ?: SeriesKind.MANHWA).plural} you haven't read") }
    }

    /** First and last start year among the series this recommender can suggest. Null when none has one. */
    fun yearRange(): IntRange? {
        val years = byId.values.filter(::isEligible).mapNotNull { it.record.startYear }
        return if (years.isEmpty()) null else years.min()..years.max()
    }

    /** A catalogue series by AniList ID, or null when the catalogue doesn't have it. */
    fun series(anilistId: Int): CatalogSeries? = byId[anilistId]

    /** How alike a catalogue series is to another series (0 when nothing is shared). Null if it isn't in the catalogue. */
    fun similarityTo(anilistId: Int, other: SeriesRecord): Double? {
        val v = vectors[anilistId] ?: return null
        return similarity(v, vectors[other.anilistId] ?: features.vector(other))
    }

    /**
     * Why a series counts as rising, in words: our own 7/30-day growth or a real climb up MangaUpdates'
     * monthly chart. Null when there's neither. AniList's trending number doesn't count here: it mostly
     * reflects how big a series already is, not that it's growing.
     */
    fun risingLine(s: CatalogSeries): String? {
        growthReason(s)?.let { return it }
        val st = s.stats
        val gain = muMonthlyGain(s)
        if (gain != null && gain >= 0.25 && st?.muOldRankMonth != null && st.muRankMonth != null) {
            return "Climbing MangaUpdates' monthly chart: #${st.muOldRankMonth} -> #${st.muRankMonth}"
        }
        return null
    }

    /** Cosine similarity shrunk by how many features the two series actually share. */
    private fun similarity(a: SparseVec, b: SparseVec): Double {
        val (dot, shared) = FeatureSpace.dotShared(a, b)
        return dot * shared / (shared + cfg.overlapShrink)
    }

    /** "AniList popularity up 18% this month", from our own history, if the rise is worth mentioning. */
    private fun growthReason(s: CatalogSeries): String? {
        val d = s.delta ?: return null
        val pop = s.record.popularity ?: 0
        val follows = s.stats?.mdFollows ?: 0
        val options = listOfNotNull(
            d.pop30dPct?.takeIf { it >= 10 && pop >= 1000 }?.let { it to "AniList popularity up ${pct(it)} this month" },
            d.pop7dPct?.takeIf { d.pop30dPct == null && it >= 3 && pop >= 1000 }?.let { it to "AniList popularity up ${pct(it)} this week" },
            d.follows30dPct?.takeIf { it >= 10 && follows >= 300 }?.let { it to "MangaDex follows up ${pct(it)} this month" },
            d.follows7dPct?.takeIf { d.follows30dPct == null && it >= 3 && follows >= 300 }?.let { it to "MangaDex follows up ${pct(it)} this week" },
        )
        return options.maxByOrNull { it.first }?.second
    }

    private fun knownChapters(s: CatalogSeries): Int? = s.record.chapters ?: s.stats?.muLatestChapter

    private fun quality(s: CatalogSeries): Double? {
        val parts = listOfNotNull(
            s.record.meanScore?.let { it / 10.0 },
            s.stats?.muBayesian?.takeIf { (s.stats.muVotes ?: 0) >= 20 },
            s.stats?.mdBayesian,
        )
        return if (parts.isEmpty()) null else parts.average()
    }

    private fun muMonthlyGain(s: CatalogSeries): Double? {
        val now = s.stats?.muRankMonth ?: return null
        val old = s.stats.muOldRankMonth ?: return null
        return ((old - now).toDouble() / old).coerceIn(-1.0, 1.0)
    }

    companion object {
        /** The recommender for one kind: same weights and settings, that kind's series only. */
        fun forKind(all: Collection<CatalogSeries>, cfg: RecConfig, kind: SeriesKind): Recommender =
            Recommender(all, cfg.copy(countries = setOf(kind.country)))

        /**
         * Growth per month relative to size: gain / (current + prior). Uses the 30-day change when
         * there is one, otherwise the 7-day change scaled to a month. Null without history.
         */
        fun growth(gain30: Double?, gain7: Double?, current: Int?, prior: Double): Double? {
            val monthly = gain30 ?: gain7?.let { it * 30.0 / 7.0 } ?: return null
            return monthly / ((current ?: 0) + prior)
        }

        fun pct(p: Double) = "${p.roundToInt()}%"

        /** Percentile rank (0–1) of each value; ties share a rank; missing values sit at 0.5. */
        fun percentiles(values: List<Double?>): List<Double> {
            val present = values.withIndex().filter { it.value != null }.sortedBy { it.value }
            val out = MutableList(values.size) { 0.5 }
            if (present.size <= 1) return out
            var i = 0
            while (i < present.size) {
                var j = i
                while (j + 1 < present.size && present[j + 1].value == present[i].value) j++
                val rank = (i + j) / 2.0 / (present.size - 1)
                for (k in i..j) out[present[k].index] = rank
                i = j + 1
            }
            return out
        }

        fun fmt1(d: Double) = ((d * 10).roundToInt() / 10.0).toString()
        fun compact(n: Int): String = when {
            n >= 1_000_000 -> "${fmt1(n / 1_000_000.0)}M"
            n >= 1_000 -> "${fmt1(n / 1_000.0)}k"
            else -> n.toString()
        }
    }
}
