package com.manhwarec.cli

import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import com.manhwarec.catalog.BuildOptions
import com.manhwarec.catalog.BuildReport
import com.manhwarec.catalog.CatalogueBuilder
import com.manhwarec.catalog.MuScheduleOptions
import com.manhwarec.db.CATALOG_SCHEMA_VERSION
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.history.Day
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Describes a published catalogue; downloaded first so `sync` (and later the phone) can skip unchanged ones. */
@Serializable
data class CatalogManifest(
    @SerialName("built_at") val builtAt: Long,
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("snapshot_date") val snapshotDate: String,
    @SerialName("history_days") val historyDays: Int,
    val series: Int,
    @SerialName("series_with_changes") val seriesWithChanges: Int,
    @SerialName("source_health") val sourceHealth: Map<String, Boolean>,
    /** Of catalog.db.gz. */
    val sha256: String,
    @SerialName("size_gz") val sizeGz: Long,
    val size: Long,
)

private val manifestJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

const val DEFAULT_REPO = "TechnologicTEC/ManhwaRecommender"
const val CATALOG_ASSET = "catalog.db.gz"
const val MANIFEST_ASSET = "catalog-meta.json"

/**
 * The nightly job (GitHub Actions). Public series data only: it never opens a library, and by
 * default works in data/server so it can't touch data/local.
 */
class RefreshCmd : MrCommand("refresh", "Nightly job: rebuild the catalogue, add today's snapshot to history.db, compute changes and trends.") {
    private val dir by option("--data-dir", help = "Folder for history.db, catalog.db and the HTTP cache (default data/server)")
    private val publishDir by option("--publish-dir", help = "Also write $CATALOG_ASSET and $MANIFEST_ASSET here, ready to upload")
    private val muTop by option("--mu-top", help = "Most popular series refreshed on MangaUpdates every day").int().default(600)
    private val muMax by option("--mu-max", help = "Safety cap on MangaUpdates requests per run (~1 per second)").int().default(4000)
    private val popular by option("--popular", help = "Most popular Korean series to take from AniList (max 5000)").int().default(5000)
    private val newest by option("--newest", help = "Newest Korean series to take from AniList").int().default(1000)
    private val date by option("--date", help = "Snapshot date (YYYY-MM-DD), for testing. Default: today (UTC)")

    override fun dataDir(root: File): File = dir?.let(::File) ?: File(root, "data/server")
    override val staleFallback = false

    override suspend fun AppContext.body() {
        val started = System.currentTimeMillis()
        val today = date?.let(Day::parse) ?: Day.today()
        echo("Refreshing for ${Day.iso(today)} in ${dataDir.path} (history: ${if (historyFile.exists()) "${historyFile.length() / 1024} KB" else "new"})")
        val report: BuildReport = try {
            CatalogueBuilder(anilist, mangaDex, listOf(mangaDex, mangaUpdates), catalogDb, historyDb) { echo(it) }
                .build(BuildOptions(popular, newest, muSchedule = MuScheduleOptions(topN = muTop, maxPerRun = muMax), today = today))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // AniList is required, so this is the one failure that stops the job (and fails the workflow).
            annotate("error", "Refresh failed", e.message ?: e.toString())
            echo("Refresh failed: $e")
            throw ProgramResult(1)
        }

        echo("")
        echo("Catalogue: ${report.seriesCount} series; MangaUpdates numbers for ${report.withMangaUpdates} " +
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
            appendLine("${r.seriesCount} series, ${r.historyDays} day(s) of history, ${r.deltaCount} with 7/30-day changes. Took $minutes min.")
            appendLine()
            appendLine("| Source | Status | Items | Seconds | Note |")
            appendLine("|---|---|---|---|---|")
            r.runs.forEach { appendLine("| ${it.source} | ${if (it.ok) "ok" else "**failed** (numbers carried forward)"} | ${it.items} | ${it.durationS} | ${it.errors ?: ""} |") }
            r.muPlan?.let { appendLine(); appendLine("MangaUpdates: ${it.daily.size} daily, ${it.firstTime.size} first time, ${it.rotation.size} weekly rotation, ${it.overdue.size} overdue.") }
        }
        runCatching { File(path).appendText(text) }
    }
}

/** Downloads the catalogue the nightly job published, instead of building one locally with `fetch`. */
class SyncCmd : MrCommand("sync", "Download the latest catalogue built by the nightly job (only if it changed).") {
    private val repo by option("--repo", help = "GitHub repository (owner/name) that publishes the catalogue")
        .default(System.getenv("MR_REPO") ?: DEFAULT_REPO)
    private val force by option("--force", help = "Download even if it hasn't changed").flag()

    private val http: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build()

    override suspend fun AppContext.body() {
        val base = "https://github.com/$repo/releases/download/catalog-latest"
        val manifest = try {
            manifestJson.decodeFromString(CatalogManifest.serializer(), getText("$base/$MANIFEST_ASSET"))
        } catch (e: Exception) {
            echo("Couldn't read the published catalogue's description: ${e.message}")
            echo("Has the nightly job run yet? See https://github.com/$repo/actions")
            throw ProgramResult(1)
        }
        if (manifest.schemaVersion != CATALOG_SCHEMA_VERSION) {
            val what = if (manifest.schemaVersion > CATALOG_SCHEMA_VERSION) "newer than this program understands; update it (git pull, then gradlew.bat :cli:installDist)"
                else "older than this program expects; wait for the next nightly run"
            echo("The published catalogue (format ${manifest.schemaVersion}) is $what. Your current catalogue is unchanged.")
            throw ProgramResult(1)
        }
        val local = if (catalogFile.exists()) runCatching { catalogDb.catalog().meta().associate { it.key to it.value }["built_at"] }.getOrNull() else null
        if (!force && local == manifest.builtAt.toString()) {
            echo("Already up to date (built ${whenText(manifest.builtAt)}).")
            return
        }

        echo("Downloading catalogue built ${whenText(manifest.builtAt)} (${manifest.sizeGz / 1024} KB)...")
        dataDir.mkdirs()
        val gz = File(dataDir, "catalog.db.gz.download")
        val fresh = File(dataDir, "catalog.db.new")
        try {
            download("$base/$CATALOG_ASSET", gz)
            if (gz.length() != manifest.sizeGz || sha256(gz) != manifest.sha256) {
                echo("The download doesn't match its description (the nightly job may be uploading right now). Try again in a few minutes.")
                throw ProgramResult(1)
            }
            GZIPInputStream(gz.inputStream().buffered()).use { z -> fresh.outputStream().use { z.copyTo(it) } }
            check(fresh.inputStream().use { String(it.readNBytes(15), Charsets.US_ASCII) } == "SQLite format 3") { "not a database file" }

            closeCatalog()
            listOf("", "-wal", "-shm", "-journal").forEach { File(catalogFile.path + it).delete() }
            Files.move(fresh.toPath(), catalogFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: ProgramResult) { throw e } catch (e: Exception) {
            echo("Download failed: ${e.message ?: e}. Your current catalogue is unchanged.")
            throw ProgramResult(1)
        } finally {
            gz.delete(); fresh.delete()
        }

        val c = catalog()
        echo("Installed: ${c.series.size} series, snapshot of ${c.meta["snapshot_date"]}, ${c.meta["history_days"]} day(s) of history, " +
            "${c.series.values.count { it.delta?.hasChange == true }} series with 7/30-day changes.")
        val failed = manifest.sourceHealth.filterValues { !it }.keys
        if (failed.isNotEmpty()) echo("Note: ${failed.joinToString()} failed on that run; their numbers are from earlier days.")
    }

    private fun getText(url: String): String {
        val resp = http.send(request(url), HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 200) error("HTTP ${resp.statusCode()} for $url")
        return resp.body()
    }

    private fun download(url: String, to: File) {
        val resp = http.send(request(url), HttpResponse.BodyHandlers.ofFile(to.toPath()))
        if (resp.statusCode() != 200) error("HTTP ${resp.statusCode()} for $url")
    }

    private fun request(url: String) = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMinutes(5))
        .header("User-Agent", "ManhwaRecommender/0.1 (personal, non-commercial)").GET().build()

    private fun whenText(ms: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))
}

fun sha256(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}
