package com.manhwarec.catalog

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.CatalogMetaEntity
import com.manhwarec.db.CatalogSeriesEntity
import com.manhwarec.db.CatalogTitleEntity
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.db.SeriesXrefEntity
import com.manhwarec.db.StatsLatestEntity
import com.manhwarec.matching.normalizeTitle
import com.manhwarec.model.SeriesRecord
import com.manhwarec.sources.AniListApi
import com.manhwarec.sources.MdLinkSource
import com.manhwarec.sources.MdXref
import com.manhwarec.sources.SourceStats
import com.manhwarec.sources.StatsSource
import com.manhwarec.sources.StatsTarget
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

data class BuildOptions(
    val popularEntries: Int = 5000,
    val newestEntries: Int = 1000,
    /** Library series: always fetched, whatever their country, so taste can be computed. */
    val libraryAnilistIds: Set<Int> = emptySet(),
    /** MangaUpdates IDs known from your own links (authoritative for those series). */
    val knownMuIds: Map<Int, Long> = emptyMap(),
    /** MangaUpdates is one request per series, so only the most popular N (plus library) are refreshed. */
    val muTopN: Int = 600,
)

data class BuildReport(
    val seriesCount: Int,
    val koreanCount: Int,
    val withMangaUpdates: Int,
    val withMangaDex: Int,
    val sourceHealth: Map<String, Boolean>,
    val errors: Map<String, String>,
)

/**
 * Builds the catalogue: AniList is required (failure aborts); every other source is optional and
 * its failure is recorded instead of breaking the build.
 */
class CatalogueBuilder(
    private val anilist: AniListApi,
    private val mangadex: MdLinkSource?,
    private val statsSources: List<StatsSource>,
    private val db: CatalogDatabase,
    private val log: (String) -> Unit = {},
) {
    suspend fun build(opts: BuildOptions = BuildOptions()): BuildReport {
        val health = linkedMapOf<String, Boolean>()
        val errors = linkedMapOf<String, String>()

        log("AniList: most popular Korean series...")
        val records = LinkedHashMap<Int, SeriesRecord>()
        anilist.krByPopularity(opts.popularEntries) { log("  $it") }.forEach { records[it.anilistId] = it }
        log("AniList: newest Korean series...")
        anilist.krNewest(opts.newestEntries) { log("  $it") }.forEach { records.putIfAbsent(it.anilistId, it) }
        val missingLibrary = opts.libraryAnilistIds - records.keys
        if (missingLibrary.isNotEmpty()) {
            log("AniList: ${missingLibrary.size} library series not in those lists...")
            anilist.byIds(missingLibrary).forEach { records[it.anilistId] = it }
        }
        health["anilist"] = true

        var mdLinks: List<MdXref> = emptyList()
        if (mangadex != null) {
            try {
                log("MangaDex: Korean entries and their cross-site links...")
                mdLinks = mangadex.crawlKorean { n, _ -> if (n % 2000 == 0) log("  $n entries") }
                health["mangadex-links"] = true
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                health["mangadex-links"] = false; errors["mangadex-links"] = e.message ?: e.toString()
                log("  MangaDex links failed: ${e.message}")
            }
        }
        val md = MdIndex(mdLinks.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) })

        val xrefs = records.values.associate { r ->
            val id = r.anilistId
            val mu = opts.knownMuIds[id] ?: md.muByAl[id]?.singleOrNull()
            id to SeriesXrefEntity(id, r.idMal ?: md.malByAl[id]?.singleOrNull(), mu, md.uuidByAl[id])
        }
        val allTargets = xrefs.values.map { StatsTarget(it.anilistId, it.muSeriesId, it.mangadexUuid) }
        val muTargetIds = records.values.asSequence()
            .filter { it.country == "KR" }
            .sortedByDescending { it.popularity ?: 0 }
            .take(opts.muTopN).map { it.anilistId }.toSet() + opts.libraryAnilistIds

        val stats = mutableMapOf<Int, SourceStats>()
        for (src in statsSources) {
            val targets = if (src.id == "mangaupdates") allTargets.filter { it.anilistId in muTargetIds } else allTargets
            try {
                log("${src.id}: stats for ${targets.size} series...")
                var lastShown = 0
                val got = src.fetchStats(targets) { done, total ->
                    if (done - lastShown >= 50 || done == total) { log("  $done / $total"); lastShown = done }
                }
                got.forEach { (id, s) -> stats[id] = stats[id]?.merge(s) ?: s }
                health[src.id] = true
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                health[src.id] = false; errors[src.id] = e.message ?: e.toString()
                log("  ${src.id} failed: ${e.message} (continuing without it)")
            }
        }

        val now = currentTimeMillis()
        val seriesRows = records.values.map {
            CatalogSeriesEntity(it.anilistId, it.displayTitle, it.country, it.format, it.popularity,
                catalogJson.encodeToString(SeriesRecord.serializer(), it), now)
        }
        val titleRows = records.values.flatMap { r ->
            val t = r.titles
            val anilistTitles = listOfNotNull(t.english?.let { it to "anilist_english" }, t.romaji?.let { it to "anilist_romaji" },
                t.native?.let { it to "anilist_native" }) + t.synonyms.map { it to "anilist_synonym" }
            val muTitles = stats[r.anilistId]?.altTitles.orEmpty().map { it to "mu_associated" }
            (anilistTitles + muTitles).filter { it.first.isNotBlank() }
                .map { (title, src) -> CatalogTitleEntity(r.anilistId, title, normalizeTitle(title), src) }
        }
        val statRows = records.values.map { r ->
            val s = stats[r.anilistId] ?: SourceStats()
            StatsLatestEntity(
                r.anilistId, r.meanScore, r.popularity, r.favourites, r.trending,
                s.muBayesian, s.muVotes, s.muRankWeek, s.muRankMonth, s.muRankYear,
                s.muOldRankWeek, s.muOldRankMonth, s.muOldRankYear, s.muListReading, s.muLatestChapter,
                s.mdFollows, s.mdBayesian, now,
            )
        }
        val meta = listOf(
            CatalogMetaEntity("built_at", now.toString()),
            CatalogMetaEntity("schema_version", "1"),
            CatalogMetaEntity("source_health", buildJsonObject { health.forEach { (k, v) -> put(k, JsonPrimitive(v)) } }.toString()),
        )
        db.catalog().replaceAll(
            seriesRows, titleRows, xrefs.values.toList(),
            mdLinks.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) },
            statRows, meta,
        )
        return BuildReport(
            seriesCount = records.size,
            koreanCount = records.values.count { it.country == "KR" },
            withMangaUpdates = stats.values.count { it.muBayesian != null || it.muRankYear != null },
            withMangaDex = stats.values.count { it.mdFollows != null },
            sourceHealth = health,
            errors = errors,
        )
    }
}
