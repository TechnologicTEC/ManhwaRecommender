package com.manhwarec.catalog

import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.db.StatsLatestEntity
import com.manhwarec.model.SeriesRecord
import com.manhwarec.sources.SourceStats
import kotlinx.serialization.json.Json

val catalogJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

/** A catalogue series with its latest numbers from every source, and how they moved (if history exists). */
data class CatalogSeries(
    val record: SeriesRecord,
    val stats: SourceStats?,
    val muSeriesId: Long?,
    val delta: StatsDeltaEntity? = null,
) {
    val anilistId: Int get() = record.anilistId
}

/** Cross-site links, used to map and cross-check IDs. */
class MdIndex(private val links: List<MdLinkEntity>) {
    val alByMu: Map<Long, Set<Int>> = links.filter { it.muSeriesId != null && it.anilistId != null }
        .groupBy({ it.muSeriesId!! }, { it.anilistId!! }).mapValues { it.value.toSet() }
    val muByAl: Map<Int, Set<Long>> = links.filter { it.muSeriesId != null && it.anilistId != null }
        .groupBy({ it.anilistId!! }, { it.muSeriesId!! }).mapValues { it.value.toSet() }
    val malByAl: Map<Int, Set<Int>> = links.filter { it.malId != null && it.anilistId != null }
        .groupBy({ it.anilistId!! }, { it.malId!! }).mapValues { it.value.toSet() }
    val uuidByAl: Map<Int, String> = links.filter { it.anilistId != null }
        .groupBy { it.anilistId!! }.mapValues { it.value.first().mangadexUuid }
    val isEmpty get() = links.isEmpty()
}

data class LoadedCatalog(
    val series: Map<Int, CatalogSeries>,
    val titles: Map<Int, List<String>>,
    val md: MdIndex,
    val meta: Map<String, String>,
)

suspend fun CatalogDatabase.load(): LoadedCatalog {
    val dao = catalog()
    val stats = dao.stats().associateBy { it.anilistId }
    val xrefs = dao.xrefs().associateBy { it.anilistId }
    val deltas = dao.deltas().associateBy { it.anilistId }
    val series = dao.series().associate { e ->
        val rec = catalogJson.decodeFromString(SeriesRecord.serializer(), e.recordJson)
        e.anilistId to CatalogSeries(rec, stats[e.anilistId]?.toSourceStats(), xrefs[e.anilistId]?.muSeriesId, deltas[e.anilistId])
    }
    val titles = dao.titles().groupBy({ it.anilistId }, { it.title })
    return LoadedCatalog(series, titles, MdIndex(dao.mdLinks()), dao.meta().associate { it.key to it.value })
}

fun StatsLatestEntity.toSourceStats() = SourceStats(
    muBayesian = muBayesian, muVotes = muVotes, muRankWeek = muRankWeek, muRankMonth = muRankMonth,
    muRankYear = muRankYear, muOldRankWeek = muOldRankWeek, muOldRankMonth = muOldRankMonth,
    muOldRankYear = muOldRankYear, muListReading = muListReading, mdFollows = mdFollows, mdBayesian = mdBayesian,
    muLatestChapter = muLatestChapter,
)
