package com.manhwarec.cli

import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import com.manhwarec.catalog.BuildOptions
import com.manhwarec.catalog.BuildReport
import com.manhwarec.catalog.CatalogueBuilder
import com.manhwarec.catalog.CATALOG_ASSET
import com.manhwarec.catalog.CatalogManifest
import com.manhwarec.catalog.CatalogSyncer
import com.manhwarec.catalog.DEFAULT_REPO
import com.manhwarec.catalog.JavaCatalogSyncIo
import com.manhwarec.catalog.MANIFEST_ASSET
import com.manhwarec.catalog.MuScheduleOptions
import com.manhwarec.catalog.SyncResult
import com.manhwarec.catalog.catalogReleaseUrl
import com.manhwarec.catalog.manifestJson
import com.manhwarec.catalog.sha256File
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.history.Day
import kotlinx.coroutines.CancellationException
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream

/**
 * The nightly job (GitHub Actions). Public series data only: it never opens a library, and by
 * default works in data/server so it can't touch data/local.
 */
class RefreshCmd : MrCommand("refresh", "Nightly job: rebuild the catalogue, add today's snapshot to history.db, compute changes and trends.") {
    private val dir by option("--data-dir", help = "Folder for history.db, catalog.db and the HTTP cache (default data/server)")
    private val publishDir by option("--publish-dir", help = "Also write $CATALOG_ASSET and $MANIFEST_ASSET here, ready to upload")
    private val muTop by option("--mu-top", help = "Most popular series refreshed on MangaUpdates every day").int().default(600)
    private val muMax by option("--mu-max", help = "Safety cap on MangaUpdates requests per run (~1 per second)").int().default(6000)
    private val popular by option("--popular", help = "Most popular Korean series to take from AniList (max 5000)").int().default(5000)
    private val newest by option("--newest", help = "Newest Korean series to take from AniList").int().default(1000)
    private val mangaPopular by option("--manga-popular", help = "Most popular manga to take from AniList (max 5000; 0 with --manga-newest 0 = no manga)").int().default(5000)
    private val mangaNewest by option("--manga-newest", help = "Newest manga to take from AniList").int().default(1000)
    private val date by option("--date", help = "Snapshot date (YYYY-MM-DD), for testing. Default: today (UTC)")

    override fun dataDir(root: File): File = dir?.let(::File) ?: File(root, "data/server")
    override val staleFallback = false

    override suspend fun AppContext.body() {
        val started = System.currentTimeMillis()
        val today = date?.let(Day::parse) ?: Day.today()
        echo("Refreshing for ${Day.iso(today)} in ${dataDir.path} (history: ${if (historyFile.exists()) "${historyFile.length() / 1024} KB" else "new"})")
        val report: BuildReport = try {
            CatalogueBuilder(anilist, mangaDex, listOf(mangaDex, mangaUpdates), catalogDb, historyDb) { echo(it) }
                .build(BuildOptions(popular, newest, mangaPopular, mangaNewest,
                    muSchedule = MuScheduleOptions(topN = muTop, maxPerRun = muMax), today = today))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // AniList is required, so this is the one failure that stops the job (and fails the workflow).
            annotate("error", "Refresh failed", e.message ?: e.toString())
            echo("Refresh failed: $e")
            throw ProgramResult(1)
        }

        echo("")
        echo("Catalogue: ${report.seriesCount} series (${report.koreanCount} manhwa, ${report.mangaCount} manga); MangaUpdates numbers for ${report.withMangaUpdates} " +
            "(${report.carriedMu} carried from earlier days), MangaDex for ${report.withMangaDex} (${report.carriedMd} carried).")
        echo("History: ${report.historyDays} day(s); ${report.deltaCount} series with 7/30-day changes; ${report.trendCount} trend rows.")
        report.runs.forEach { r ->
            echo("  %-15s %-6s %6d items  %5ds%s".format(r.source, if (r.ok) "ok" else "FAILED", r.items, r.durationS, r.errors?.let { "  ($it)" } ?: ""))
            if (!r.ok) annotate("warning", "${r.source} failed", "Its last good numbers were carried forward. ${r.errors ?: ""}")
        }
        val minutes = (System.currentTimeMillis() - started) / 60000
        echo("Took $minutes min.")
        stepSummary(report, minutes)

        val out = publishDir?.let(::File) ?: return
        closeCatalog()
        closeHistory()
        val manifest = publish(catalogFile, out, report)
        echo("Wrote ${File(out, CATALOG_ASSET).path} (${manifest.sizeGz / 1024} KB) and ${File(out, MANIFEST_ASSET).path}")
    }

    private suspend fun publish(catalog: File, out: File, report: BuildReport): CatalogManifest {
        check(!File(catalog.path + "-wal").exists()) { "catalog.db still has unsaved changes (-wal file); not publishing a partial file" }
        out.mkdirs()
        val gz = File(out, CATALOG_ASSET)
        GZIPOutputStream(gz.outputStream().buffered()).use { z -> catalog.inputStream().use { it.copyTo(z) } }
        val meta = readMeta(catalog)
        val manifest = CatalogManifest(
            builtAt = meta.getValue("built_at").toLong(),
            schemaVersion = meta.getValue("schema_version").toInt(),
            snapshotDate = meta["snapshot_date"] ?: "",
            historyDays = report.historyDays,
            series = report.seriesCount,
            seriesWithChanges = report.deltaCount,
            sourceHealth = report.sourceHealth,
            sha256 = sha256(gz),
            sizeGz = gz.length(),
            size = catalog.length(),
        )
        File(out, MANIFEST_ASSET).writeText(manifestJson.encodeToString(CatalogManifest.serializer(), manifest))
        return manifest
    }

    private suspend fun readMeta(catalog: File): Map<String, String> {
        val db = DatabaseFactory.catalog(catalog)
        try { return db.catalog().meta().associate { it.key to it.value } } finally { db.close() }
    }

    /** GitHub Actions shows these as warnings/errors on the run page. */
    private fun annotate(level: String, title: String, message: String) {
        if (System.getenv("GITHUB_ACTIONS") == "true") echo("::$level title=$title::${message.replace("\n", " ")}")
    }

    /** A small table on the run's summary page. */
    private fun stepSummary(r: BuildReport, minutes: Long) {
        val path = System.getenv("GITHUB_STEP_SUMMARY") ?: return
        val text = buildString {
            appendLine("### Catalogue refresh")
            appendLine("${r.seriesCount} series (${r.koreanCount} manhwa, ${r.mangaCount} manga), ${r.historyDays} day(s) of history, ${r.deltaCount} with 7/30-day changes. Took $minutes min.")
            appendLine()
            appendLine("| Source | Status | Items | Seconds | Note |")
            appendLine("|---|---|---|---|---|")
            r.runs.forEach { appendLine("| ${it.source} | ${if (it.ok) "ok" else "**failed** (numbers carried forward)"} | ${it.items} | ${it.durationS} | ${it.errors ?: ""} |") }
            fun plan(what: String, p: com.manhwarec.catalog.MuPlan) = appendLine("MangaUpdates ($what): ${p.daily.size} daily, ${p.firstTime.size} first time, " +
                "${p.rotation.size} weekly rotation, ${p.overdue.size} overdue" + (if (p.dropped > 0) ", ${p.dropped} left for later" else "") + ".")
            r.muPlan?.let { appendLine(); plan("manhwa", it) }
            r.muPlanManga?.let { plan("manga", it) }
        }
        runCatching { File(path).appendText(text) }
    }
}

/** Downloads the catalogue the nightly job published, instead of building one locally with `fetch`. */
class SyncCmd : MrCommand("sync", "Download the latest catalogue built by the nightly job (only if it changed).") {
    private val repo by option("--repo", help = "GitHub repository (owner/name) that publishes the catalogue")
        .default(System.getenv("MR_REPO") ?: DEFAULT_REPO)
    private val force by option("--force", help = "Download even if it hasn't changed").flag()

    override suspend fun AppContext.body() {
        dataDir.mkdirs()
        val syncer = CatalogSyncer(
            JavaCatalogSyncIo(httpClient), catalogFile.path,
            localBuiltAt = {
                if (catalogFile.exists()) catalogDb.catalog().meta().firstOrNull { it.key == "built_at" }?.value?.toLongOrNull() else null
            },
            closeCatalog = { closeCatalog() },
            baseUrl = catalogReleaseUrl(repo),
            log = { echo(it) },
        )
        when (val r = syncer.sync(force)) {
            is SyncResult.UpToDate -> echo("Already up to date (built ${whenText(r.manifest.builtAt)}).")
            is SyncResult.WrongFormat -> {
                val what = if (r.newer) "newer than this program understands; update it (git pull, then gradlew.bat :cli:installDist)"
                    else "older than this program expects; wait for the next nightly run"
                echo("The published catalogue (format ${r.manifest.schemaVersion}) is $what. Your current catalogue is unchanged.")
                throw ProgramResult(1)
            }
            is SyncResult.Failed -> {
                echo(when (r.reason) {
                    SyncResult.FailReason.NO_MANIFEST -> "Couldn't read the published catalogue's description: ${r.detail}\n" +
                        "Has the nightly job run yet? See https://github.com/$repo/actions"
                    SyncResult.FailReason.MISMATCH -> "The download doesn't match its description (the nightly job may be uploading right now). Try again in a few minutes."
                    SyncResult.FailReason.DOWNLOAD -> "Download failed: ${r.detail}. Your current catalogue is unchanged."
                })
                throw ProgramResult(1)
            }
            is SyncResult.Installed -> {
                val c = catalog()
                echo("Installed (built ${whenText(r.manifest.builtAt)}): ${c.series.size} series, snapshot of ${c.meta["snapshot_date"]}, " +
                    "${c.meta["history_days"]} day(s) of history, ${c.series.values.count { it.delta?.hasChange == true }} series with 7/30-day changes.")
                val failed = r.manifest.sourceHealth.filterValues { !it }.keys
                if (failed.isNotEmpty()) echo("Note: ${failed.joinToString()} failed on that run; their numbers are from earlier days.")
            }
        }
        upgradeMangaUpdatesOnly()
    }

    private fun whenText(ms: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))
}

fun sha256(file: File): String = sha256File(file)
