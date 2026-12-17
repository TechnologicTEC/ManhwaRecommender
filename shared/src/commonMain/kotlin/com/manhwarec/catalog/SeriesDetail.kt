package com.manhwarec.catalog

import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.StatsTrendEntity
import com.manhwarec.history.Day
import com.manhwarec.model.SeriesRecord
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One real reading on a chart: [day] is days since 1970-01-01. */
data class TrendPoint(val day: Int, val value: Double)

/** Up to 90 daily values of one number, from the nightly history. */
data class SeriesTrend(val metric: String, val startDay: Int, val values: List<Double?>) {
    /** Days with a real reading, oldest first (gaps left out, never invented). */
    val points: List<TrendPoint> = values.mapIndexedNotNull { i, v -> v?.let { TrendPoint(startDay + i, it) } }

    /** For a chart position, a smaller number is better. */
    val lowerIsBetter: Boolean get() = metric == MU_RANK_MONTH

    val label: String get() = when (metric) {
        POPULARITY -> "AniList members"
        FOLLOWS -> "MangaDex follows"
        MU_RANK_MONTH -> "MangaUpdates monthly chart position"
        else -> metric
    }

    /** Last reading minus first reading, or null with fewer than two readings. */
    val change: Double? get() = if (points.size < 2) null else points.last().value - points.first().value

    val firstDate: String? get() = points.firstOrNull()?.day?.let(Day::iso)
    val lastDate: String? get() = points.lastOrNull()?.day?.let(Day::iso)

    companion object {
        const val POPULARITY = "popularity"
        const val FOLLOWS = "follows"
        const val MU_RANK_MONTH = "mu_rank_month"
        /** Display order on the detail screen. */
        val ORDER = listOf(POPULARITY, FOLLOWS, MU_RANK_MONTH)

        /** Reads a catalogue row; a row that can't be read gives no chart rather than a crash. */
        fun from(e: StatsTrendEntity): SeriesTrend? = runCatching {
            val values = (Json.parseToJsonElement(e.pointsJson) as JsonArray).map { el ->
                if (el is JsonNull) null else el.jsonPrimitive.doubleOrNull
            }
            SeriesTrend(e.metric, Day.parse(e.startDate), values)
        }.getOrNull()
    }
}

/** Everything the Series Detail screen shows that comes from the catalogue. */
data class SeriesDetail(val series: CatalogSeries, val otherTitles: List<String>, val trends: List<SeriesTrend>) {
    val record: SeriesRecord get() = series.record
}

/** One series with its numbers and charts, read straight from the file (no need to load the whole catalogue). */
suspend fun CatalogDatabase.seriesDetail(anilistId: Int): SeriesDetail? {
    val dao = catalog()
    val e = dao.seriesByIds(listOf(anilistId)).firstOrNull() ?: return null
    val record = catalogJson.decodeFromString(SeriesRecord.serializer(), e.recordJson)
    val series = CatalogSeries(
        record = record,
        stats = dao.statsFor(anilistId)?.toSourceStats(),
        muSeriesId = dao.xrefsByIds(listOf(anilistId)).firstOrNull()?.muSeriesId,
        delta = dao.deltaFor(anilistId),
    )
    val shown = setOf(record.displayTitle.lowercase())
    val others = (record.titles.all() + dao.titlesFor(anilistId))
        .map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in shown }
        .distinctBy { it.lowercase() }
    val trends = dao.trends(anilistId).mapNotNull(SeriesTrend::from).filter { it.points.size >= 2 }
        .sortedBy { SeriesTrend.ORDER.indexOf(it.metric).let { i -> if (i < 0) 99 else i } }
    return SeriesDetail(series, others, trends)
}
