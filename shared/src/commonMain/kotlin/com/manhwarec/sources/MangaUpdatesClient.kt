package com.manhwarec.sources

import com.manhwarec.net.CachedHttp
import com.manhwarec.net.HttpStatusException
import com.manhwarec.net.RateLimiter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class MuSeries(
    val seriesId: Long,
    val title: String,
    val associated: List<String>,
    val type: String?,
    val year: Int?,
    val bayesian: Double?,
    val votes: Int?,
    val rankWeek: Int?, val rankMonth: Int?, val rankYear: Int?,
    val oldRankWeek: Int?, val oldRankMonth: Int?, val oldRankYear: Int?,
    val listReading: Int?,
    val latestChapter: Int?,
) {
    val allTitles: List<String> get() = listOf(title) + associated
}

/** MangaUpdates public API, ~1 request per second. */
class MangaUpdatesClient(
    private val http: CachedHttp,
    private val limiter: RateLimiter = RateLimiter(1_100),
    private val ttlMs: Long = 20 * AniListClient.HOUR,
) : StatsSource {
    override val id = "mangaupdates"

    /** Null when MangaUpdates has no series with this ID. */
    suspend fun series(seriesId: Long): MuSeries? = try {
        parse(http.get("https://api.mangaupdates.com/v1/series/$seriesId", limiter, ttlMs))
    } catch (e: HttpStatusException) {
        if (e.status == 404) null else throw e
    }

    /** Title search; used to offer MangaUpdates-only matches when AniList has nothing. */
    suspend fun search(query: String, limit: Int = 8): List<MuSearchHit> {
        val body = buildJsonObject { put("search", query); put("perpage", limit) }.toString()
        val text = http.postJson("https://api.mangaupdates.com/v1/series/search", body, limiter, ttlMs)
        return json.decodeFromString(MuSearchDto.serializer(), text).results.mapNotNull { r ->
            val rec = r.record ?: return@mapNotNull null
            MuSearchHit(rec.seriesId, rec.title, rec.type, rec.year?.take(4)?.toIntOrNull(), r.hitTitle)
        }
    }

    /**
     * One request per series. A handful of bad entries is fine. But each failure costs about a minute of
     * retries, so once MangaUpdates stops answering ([MAX_FAILURES_IN_A_ROW] in a row, or [MAX_FAILURES]
     * in all) the rest are left for another night: going on would run the nightly job past its time
     * limit and nothing would be published. What was fetched until then is kept ([SourceFailedException.partial]).
     */
    override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> {
        val out = mutableMapOf<Int, SourceStats>()
        val withMu = targets.filter { it.muSeriesId != null }
        var failures = 0
        var inARow = 0
        withMu.forEachIndexed { i, t ->
            try {
                series(t.muSeriesId!!)?.let { s -> out[t.anilistId] = s.toStats() }
                inARow = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++; inARow++
                if (inARow >= MAX_FAILURES_IN_A_ROW || failures >= MAX_FAILURES) {
                    throw SourceFailedException(
                        "MangaUpdates stopped answering after ${i + 1} of ${withMu.size} series ($failures failed, ${out.size} fetched): ${e.message}",
                        out.toMap(), e,
                    )
                }
            }
            progress(i + 1, withMu.size)
        }
        return out
    }

    companion object {
        const val MAX_FAILURES_IN_A_ROW = 10
        const val MAX_FAILURES = 100

        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

        fun parse(text: String): MuSeries {
            val d = json.decodeFromString(MuSeriesDto.serializer(), text)
            fun pos(v: Int?) = v?.takeIf { it > 0 }
            return MuSeries(
                seriesId = d.seriesId,
                title = d.title,
                associated = d.associated.mapNotNull { it?.title?.takeIf { t -> t.isNotBlank() } },
                type = d.type,
                year = d.year?.take(4)?.toIntOrNull(),
                bayesian = d.bayesianRating,
                votes = d.ratingVotes,
                rankWeek = pos(d.rank?.position?.week), rankMonth = pos(d.rank?.position?.month), rankYear = pos(d.rank?.position?.year),
                oldRankWeek = pos(d.rank?.oldPosition?.week), oldRankMonth = pos(d.rank?.oldPosition?.month),
                oldRankYear = pos(d.rank?.oldPosition?.year),
                listReading = d.rank?.lists?.reading,
                latestChapter = d.latestChapter?.takeIf { it > 0 },
            )
        }
    }
}

fun MuSeries.toStats() = SourceStats(
    muBayesian = bayesian, muVotes = votes,
    muRankWeek = rankWeek, muRankMonth = rankMonth, muRankYear = rankYear,
    muOldRankWeek = oldRankWeek, muOldRankMonth = oldRankMonth, muOldRankYear = oldRankYear,
    muListReading = listReading, muLatestChapter = latestChapter, altTitles = allTitles,
)

data class MuSearchHit(val seriesId: Long, val title: String, val type: String?, val year: Int?, val hitTitle: String? = null)

@Serializable internal data class MuSearchRecord(
    @SerialName("series_id") val seriesId: Long,
    val title: String = "",
    val type: String? = null,
    val year: String? = null,
)
@Serializable internal data class MuSearchResult(val record: MuSearchRecord? = null, @SerialName("hit_title") val hitTitle: String? = null)
@Serializable internal data class MuSearchDto(val results: List<MuSearchResult> = emptyList())

@Serializable internal data class MuAssoc(val title: String? = null)
@Serializable internal data class MuRankPos(val week: Int? = null, val month: Int? = null, val year: Int? = null)
@Serializable internal data class MuLists(val reading: Int? = null)
@Serializable internal data class MuRank(
    val position: MuRankPos? = null,
    @SerialName("old_position") val oldPosition: MuRankPos? = null,
    val lists: MuLists? = null,
)
@Serializable internal data class MuSeriesDto(
    @SerialName("series_id") val seriesId: Long,
    val title: String = "",
    val associated: List<MuAssoc?> = emptyList(),
    val type: String? = null,
    val year: String? = null,
    @SerialName("bayesian_rating") val bayesianRating: Double? = null,
    @SerialName("rating_votes") val ratingVotes: Int? = null,
    val rank: MuRank? = null,
    @SerialName("latest_chapter") val latestChapter: Int? = null,
)
