package com.manhwarec.catalog

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.CATALOG_SCHEMA_VERSION
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.CatalogMetaEntity
import com.manhwarec.db.CatalogSeriesEntity
import com.manhwarec.db.CatalogTitleEntity
import com.manhwarec.db.HistoryDatabase
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.db.SeriesXrefEntity
import com.manhwarec.db.SourceRunEntity
import com.manhwarec.db.StatsLatestEntity
import com.manhwarec.history.Day
import com.manhwarec.history.Derived
import com.manhwarec.history.Snapshots
import com.manhwarec.matching.normalizeTitle
import com.manhwarec.model.SeriesRecord
import com.manhwarec.sources.AniListApi
import com.manhwarec.sources.MdLinkSource
import com.manhwarec.sources.MdXref
import com.manhwarec.sources.SourceFailedException
import com.manhwarec.sources.SourceStats
import com.manhwarec.sources.StatsSource
import com.manhwarec.sources.StatsTarget
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

data class BuildOptions(
    val popularEntries: Int = 5000,
    val newestEntries: Int = 1000,
    /** Manga (Japanese) taken from AniList the same way. Both 0: a manhwa-only catalogue. */
    val mangaPopular: Int = 5000,
    val mangaNewest: Int = 1000,
    /** Library series: always fetched, whatever their country, so taste can be computed. */
    val libraryAnilistIds: Set<Int> = emptySet(),
    /** MangaUpdates IDs known from your own links (authoritative for those series). */
    val knownMuIds: Map<Int, Long> = emptyMap(),
    /** Without a schedule: MangaUpdates is refreshed for the most popular N (plus library) only. */
    val muTopN: Int = 600,
    /** The nightly job's tiered MangaUpdates schedule (daily / weekly rotation). Null: use [muTopN]. */
    val muSchedule: MuScheduleOptions? = null,
    /** Build day (days since 1970-01-01, UTC). Null: today. */
    val today: Int? = null,
)

data class BuildReport(
    val seriesCount: Int,
    val koreanCount: Int,
    val mangaCount: Int = 0,
    /** The manga part of the MangaUpdates schedule (it gets what manhwa leaves of the request budget). */
    val muPlanManga: MuPlan? = null,
    val withMangaUpdates: Int,
    val withMangaDex: Int,
    val sourceHealth: Map<String, Boolean>,
    val errors: Map<String, String>,
    val runs: List<SourceRunEntity> = emptyList(),
    val muPlan: MuPlan? = null,
    /** Series whose MangaUpdates / MangaDex numbers were carried forward from an earlier day. */
    val carriedMu: Int = 0,
    val carriedMd: Int = 0,
    /** Series with a 7- or 30-day change. */
    val deltaCount: Int = 0,
    val trendCount: Int = 0,
    /** Days in history, including today (0 without history). */
    val historyDays: Int = 0,
)

/**
 * Builds the catalogue: AniList is required (failure aborts); every other source is optional and
 * its failure is recorded instead of breaking the build.
 *
 * With a [history] database (the nightly job), today's numbers are added as a dated snapshot, a
 * source that failed keeps its last good numbers, and 7/30-day changes plus 90-day trends are
 * computed into the catalogue.
 */
class CatalogueBuilder(
    private val anilist: AniListApi,
    private val mangadex: MdLinkSource?,
    private val statsSources: List<StatsSource>,
    private val db: CatalogDatabase,
    private val history: HistoryDatabase? = null,
    private val log: (String) -> Unit = {},
) {
    suspend fun build(opts: BuildOptions = BuildOptions()): BuildReport {
        val today = opts.today ?: Day.today()
        val date = Day.iso(today)
        val health = linkedMapOf<String, Boolean>()
        val errors = linkedMapOf<String, String>()
        val runs = mutableListOf<SourceRunEntity>()

        var started = currentTimeMillis()
        log("AniList: most popular Korean series...")
        val records = LinkedHashMap<Int, SeriesRecord>()
        anilist.byPopularity(KR, opts.popularEntries) { log("  $it") }.forEach { records[it.anilistId] = it }
        log("AniList: newest Korean series...")
        anilist.newest(KR, opts.newestEntries) { log("  $it") }.forEach { records.putIfAbsent(it.anilistId, it) }
        health["anilist"] = true
        runs += SourceRunEntity(date, "anilist", true, records.size, null, seconds(started))

        var wantManga = opts.mangaPopular > 0 || opts.mangaNewest > 0
        if (wantManga) {
            // After manhwa, and never replacing a record already taken. Comics only: AniList's Japanese "manga"
            // are full of light novels and one-shots, which are never recommended. Unlike the manhwa lists
            // this part is optional: if it fails, tonight's catalogue is built without manga rather than not
            // at all (all or nothing, so a half-fetched list never looks like the whole of manga).
            started = currentTimeMillis()
            try {
                log("AniList: most popular manga...")
                val manga = LinkedHashMap<Int, SeriesRecord>()
                anilist.byPopularity(JP, opts.mangaPopular, comicsOnly = true) { log("  $it") }.forEach { manga[it.anilistId] = it }
                log("AniList: newest manga...")
                anilist.newest(JP, opts.mangaNewest, comicsOnly = true) { log("  $it") }.forEach { manga.putIfAbsent(it.anilistId, it) }
                manga.values.forEach { records.putIfAbsent(it.anilistId, it) }
                health["anilist-manga"] = true
                runs += SourceRunEntity(date, "anilist-manga", true, manga.size, null, seconds(started))
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                wantManga = false
                health["anilist-manga"] = false; errors["anilist-manga"] = e.message ?: e.toString()
                runs += SourceRunEntity(date, "anilist-manga", false, 0, errors["anilist-manga"], seconds(started))
                log("  AniList manga lists failed: ${e.message} (tonight's catalogue has no manga)")
            }
        }
        started = currentTimeMillis()
        val missingLibrary = opts.libraryAnilistIds - records.keys
        if (missingLibrary.isNotEmpty()) {
            log("AniList: ${missingLibrary.size} library series not in those lists...")
            anilist.byIds(missingLibrary).forEach { records[it.anilistId] = it }
        }

        var mdLinks: List<MdXref> = emptyList()
        var mangaLinks: List<MdXref> = emptyList()
        if (mangadex != null) {
            started = currentTimeMillis()
            try {
                log("MangaDex: Korean entries and their cross-site links...")
                mdLinks = mangadex.crawl("ko") { n, _ -> if (n % 2000 == 0) log("  $n entries") }
                health["mangadex-links"] = true
                runs += SourceRunEntity(date, "mangadex-links", true, mdLinks.size, null, seconds(started))
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                health["mangadex-links"] = false; errors["mangadex-links"] = e.message ?: e.toString()
                runs += SourceRunEntity(date, "mangadex-links", false, 0, errors["mangadex-links"], seconds(started))
                log("  MangaDex links failed: ${e.message}")
            }
            // Its own source, so a failure here never loses the Korean links above. Skipped when the Korean
            // crawl failed: the link table is then published empty, as before, which is what tells the app
            // and the CLI to fetch the Korean links themselves for an import.
            if (wantManga && health["mangadex-links"] == true) {
                started = currentTimeMillis()
                try {
                    log("MangaDex: Japanese entries and their cross-site links...")
                    var listed: Int? = null
                    val all = mangadex.crawl("ja") { n, total -> if (listed == null) listed = total; if (n % 5000 == 0) log("  $n entries") }
                    // The crawl walks by creation time; if it ever stops well short of what MangaDex says it has,
                    // that's a failure to record, not a smaller table to publish.
                    listed?.let { check(all.size >= it * 0.9) { "MangaDex lists $it Japanese entries but the crawl stopped at ${all.size}" } }
                    // Only the manga in this catalogue: MangaDex has about 70,000 Japanese entries, and keeping
                    // them all would add about 7 MB to every download for series the catalogue doesn't hold.
                    val ja = all.filter { it.anilistId != null && records[it.anilistId]?.country == JP }
                    log("  ${all.size} entries${listed?.let { " of $it" }.orEmpty()}; ${ja.size} are manga in this catalogue")
                    mangaLinks = ja
                    health["mangadex-links-manga"] = true
                    runs += SourceRunEntity(date, "mangadex-links-manga", true, ja.size, null, seconds(started))
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    health["mangadex-links-manga"] = false; errors["mangadex-links-manga"] = e.message ?: e.toString()
                    runs += SourceRunEntity(date, "mangadex-links-manga", false, 0, errors["mangadex-links-manga"], seconds(started))
                    log("  MangaDex manga links failed: ${e.message}")
                }
            }
        }
        fun index(links: List<MdXref>) = MdIndex(links.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) })
        // Manga are mapped from the Japanese links; everything else from the Korean ones alone, exactly as
        // before manga was added, so a stray Japanese entry can never blur a manhwa's IDs.
        val mdKorean = index(mdLinks)
        val mdManga = index(mangaLinks)
        mdLinks = mdLinks + mangaLinks

        val xrefs = records.values.associate { r ->
            val id = r.anilistId
            val md = if (r.country == JP) mdManga else mdKorean
            val mu = opts.knownMuIds[id] ?: md.muByAl[id]?.singleOrNull()
            id to SeriesXrefEntity(id, r.idMal ?: md.malByAl[id]?.singleOrNull(), mu, md.uuidByAl[id])
        }
        val allTargets = xrefs.values.map { StatsTarget(it.anilistId, it.muSeriesId, it.mangadexUuid) }

        val hist = history?.history()
        val previous = hist?.latestBefore(date)?.associateBy { it.anilistId }.orEmpty()

        var muPlan: MuPlan? = null
        var muPlanManga: MuPlan? = null
        fun muCandidates(keep: (SeriesRecord) -> Boolean) = records.values
            .filter { keep(it) && xrefs[it.anilistId]?.muSeriesId != null }
            .map { r ->
                MuCandidate(r.anilistId, r.popularity ?: 0, r.status,
                    r.startYear?.let { y -> r.startMonth?.let { m -> Day.of(y, m, r.startDay ?: 1) } },
                    previous[r.anilistId]?.muObserved?.let(Day::parse))
            }
        fun logPlan(what: String, p: MuPlan) = log(
            "MangaUpdates schedule ($what): ${p.daily.size} daily (ongoing/new/popular), ${p.firstTime.size} first time, " +
                "${p.rotation.size} weekly rotation, ${p.overdue.size} overdue" + if (p.dropped > 0) ", ${p.dropped} left for later" else "")
        val muTargetIds: Set<Int> = if (opts.muSchedule != null) {
            // Manhwa (and library series from anywhere else) first; manga gets what's left of the night's requests.
            val first = MuSchedule.plan(muCandidates { it.country != JP || it.anilistId in opts.libraryAnilistIds }, today, opts.muSchedule)
            muPlan = first
            logPlan("manhwa", first)
            val manga = MuSchedule.plan(
                muCandidates { it.country == JP && it.anilistId !in opts.libraryAnilistIds }, today, opts.muSchedule,
                budget = opts.muSchedule.maxPerRun - first.all.size,
            )
            if (wantManga) { muPlanManga = manga; logPlan("manga", manga) }
            (first.all + manga.all).toSet()
        } else {
            fun top(country: String, n: Int) = records.values.asSequence()
                .filter { it.country == country }
                .sortedByDescending { it.popularity ?: 0 }
                .take(n).map { it.anilistId }.toSet()
            top(KR, opts.muTopN) + top(JP, opts.muTopN / 2) + opts.libraryAnilistIds
        }

        val perSource = mutableMapOf<String, Map<Int, SourceStats>>()
        for (src in statsSources) {
            val targets = if (src.id == "mangaupdates") allTargets.filter { it.anilistId in muTargetIds } else allTargets
            started = currentTimeMillis()
            try {
                log("${src.id}: stats for ${targets.size} series...")
                var lastShown = 0
                val got = src.fetchStats(targets) { done, total ->
                    if (done - lastShown >= 250 || done == total) { log("  $done / $total"); lastShown = done }
                }
                perSource[src.id] = got
                health[src.id] = true
                runs += SourceRunEntity(date, src.id, true, got.size, null, seconds(started))
            } catch (e: CancellationException) { throw e } catch (e: SourceFailedException) {
                // Stopped partway: what it fetched is today's real numbers; the rest are carried forward.
                perSource[src.id] = e.partial
                health[src.id] = false; errors[src.id] = e.message ?: e.toString()
                runs += SourceRunEntity(date, src.id, false, e.partial.size, errors[src.id], seconds(started))
                log("  ${src.id} stopped partway: ${e.message} (kept ${e.partial.size}, carrying the rest forward)")
            } catch (e: Exception) {
                health[src.id] = false; errors[src.id] = e.message ?: e.toString()
                runs += SourceRunEntity(date, src.id, false, 0, errors[src.id], seconds(started))
                log("  ${src.id} failed: ${e.message} (continuing without it)")
            }
        }
        val freshMu = perSource["mangaupdates"].orEmpty()
        val freshMd = perSource["mangadex"].orEmpty()
        val otherStats = perSource.filterKeys { it != "mangaupdates" && it != "mangadex" }.values

        // Today's numbers for every series, with failed or skipped sources carried forward.
        val snapshot = Snapshots.build(today, records.values, freshMu, freshMd, previous)
        val carriedMu = snapshot.count { it.muObserved != null && it.muObserved != date }
        val carriedMd = snapshot.count { it.mdObserved != null && it.mdObserved != date }

        var derived = Derived.Result(emptyList(), emptyList())
        var historyDays = 0
        var keptAliases: Map<Int, List<String>> = emptyMap()
        if (hist != null) {
            val freshAliases = freshMu.mapValues { it.value.altTitles }
            hist.writeDay(date, snapshot, runs, freshAliases)
            keptAliases = hist.aliases().groupBy({ it.anilistId }, { it.title })
            val points = hist.points(Day.iso(Derived.windowStart(today)), date)
            derived = Derived.compute(points, today, snapshot)
            historyDays = hist.dates().size
            log("History: $historyDays day(s); ${derived.withChanges} series with 7/30-day changes, ${derived.trends.size} trend rows; " +
                "carried forward MangaUpdates $carriedMu, MangaDex $carriedMd")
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
            val mu = freshMu[r.anilistId]?.altTitles ?: keptAliases[r.anilistId].orEmpty()
            val other = otherStats.flatMap { it[r.anilistId]?.altTitles.orEmpty() }
            (anilistTitles + (mu + other).map { it to "mu_associated" }).filter { it.first.isNotBlank() }
                .map { (title, src) -> CatalogTitleEntity(r.anilistId, title, normalizeTitle(title), src) }
        }
        val statRows = snapshot.map { s ->
            val extra = otherStats.mapNotNull { it[s.anilistId] }.fold(SourceStats()) { a, b -> a.merge(b) }
            StatsLatestEntity(
                s.anilistId, s.alMeanScore, s.alPopularity, s.alFavourites, s.alTrending,
                s.muBayesian ?: extra.muBayesian, s.muVotes ?: extra.muVotes, s.muRankWeek ?: extra.muRankWeek,
                s.muRankMonth ?: extra.muRankMonth, s.muRankYear ?: extra.muRankYear,
                s.muOldRankWeek ?: extra.muOldRankWeek, s.muOldRankMonth ?: extra.muOldRankMonth, s.muOldRankYear ?: extra.muOldRankYear,
                s.muListReading ?: extra.muListReading, s.muLatestChapter ?: extra.muLatestChapter,
                s.mdFollows ?: extra.mdFollows, s.mdBayesian ?: extra.mdBayesian, now,
            )
        }
        val meta = listOf(
            CatalogMetaEntity("built_at", now.toString()),
            CatalogMetaEntity("schema_version", CATALOG_SCHEMA_VERSION.toString()),
            CatalogMetaEntity("snapshot_date", date),
            CatalogMetaEntity("history_days", historyDays.toString()),
            CatalogMetaEntity("source_health", buildJsonObject { health.forEach { (k, v) -> put(k, JsonPrimitive(v)) } }.toString()),
        )
        db.catalog().replaceAll(
            seriesRows, titleRows, xrefs.values.toList(),
            mdLinks.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) },
            statRows, meta, derived.deltas, derived.trends,
        )
        return BuildReport(
            seriesCount = records.size,
            koreanCount = records.values.count { it.country == KR },
            mangaCount = records.values.count { it.country == JP },
            muPlanManga = muPlanManga,
            withMangaUpdates = statRows.count { it.muBayesian != null || it.muRankYear != null },
            withMangaDex = statRows.count { it.mdFollows != null },
            sourceHealth = health,
            errors = errors,
            runs = runs,
            muPlan = muPlan,
            carriedMu = carriedMu,
            carriedMd = carriedMd,
            deltaCount = derived.withChanges,
            trendCount = derived.trends.size,
            historyDays = historyDays,
        )
    }

    private companion object { const val KR = "KR"; const val JP = "JP" }

    private fun seconds(startedMs: Long) = ((currentTimeMillis() - startedMs) / 1000).toInt()
}
