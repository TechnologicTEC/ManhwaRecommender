package com.manhwarec.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.split
import com.github.ajalt.clikt.parameters.types.int
import com.manhwarec.catalog.BuildOptions
import com.manhwarec.catalog.CatalogueBuilder
import com.manhwarec.importer.CsvFormatException
import com.manhwarec.importer.parseMangaFireCsv
import com.manhwarec.library.ImportService
import com.manhwarec.library.ReviewChoice
import com.manhwarec.library.ReviewService
import com.manhwarec.library.excludedAnilistIds
import com.manhwarec.library.libraryItems
import com.manhwarec.library.manualChoices
import com.manhwarec.matching.TitleIndex
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.Recommendation
import com.manhwarec.rec.Recommender
import com.manhwarec.rec.SeriesStatusFilter
import com.manhwarec.rec.evaluate
import com.manhwarec.rec.tuneWeights
import com.manhwarec.resolve.IdResolver
import kotlinx.coroutines.runBlocking
import java.io.File
import java.security.MessageDigest

/** Base for commands: opens the app context, runs the body, closes everything. */
abstract class MrCommand(name: String, private val helpText: String) : CliktCommand(name) {
    override fun help(context: Context) = helpText
    abstract suspend fun AppContext.body()
    /** Where the databases live; data/local unless a command says otherwise. */
    open fun dataDir(root: File): File = File(root, "data/local")
    /** Whether a failing source may be answered from expired cached responses. */
    open val staleFallback: Boolean = true
    override fun run() {
        val root = AppContext.findRoot()
        AppContext(root, { echo(it) }, dataDir(root), staleFallback).use { ctx -> runBlocking { ctx.body() } }
    }
}

class ImportCmd : MrCommand("import", "Import a MangaFire CSV export (default: the newest file in data/import).") {
    private val file by argument(help = "CSV file").optional()

    override suspend fun AppContext.body() {
        val f = file?.let(::File) ?: importDir.listFiles { x -> x.extension.equals("csv", true) }?.maxByOrNull { it.lastModified() }
        if (f == null || !f.exists()) { echo("No CSV found. Put your MangaFire export in data/import/ or pass its path."); throw ProgramResult(1) }
        val text = f.readText(Charsets.UTF_8)
        val rows = try { parseMangaFireCsv(text) } catch (e: CsvFormatException) { echo("Can't read ${f.name}: ${e.message}"); throw ProgramResult(1) }
        echo("Importing ${rows.size} rows from ${f.name}")
        val catalog = catalog()
        val libTitles = userDb.library().allTitles().groupBy({ it.seriesKey }, { it.title })
        val catalogTitles = catalog.series.mapKeys { SeriesKey.anilist(it.key) }
            .mapValues { (k, s) -> listOf(s.record.displayTitle) + catalog.titles[s.anilistId].orEmpty() + libTitles[k].orEmpty() }
        val index = TitleIndex(libTitles + catalogTitles)
        val resolver = IdResolver(anilist, { mangaUpdates.series(it) }, mdIndex(catalog), index, userDb.manualChoices(),
            log = { echo(it) }, muSearch = { mangaUpdates.search(it) })
        val report = ImportService(userDb) { echo(it) }.import(rows, f.name, sha256(text), resolver)
        upgradeMangaUpdatesOnly()

        echo("")
        echo("Rows: ${report.total}  |  added ${report.added}  |  chapters raised ${report.raised}  |  unchanged ${report.unchanged}" +
            "  |  skipped (you removed them) ${report.skippedRemoved}" +
            (if (report.leftOut > 0) "  |  left out (your earlier choice) ${report.leftOut}" else "") +
            "  |  to review ${report.review}")
        echo("Matched by: " + report.viaCounts.entries.joinToString { "${it.key} ${it.value}" })
        report.raisedLines.take(20).forEach { echo("  raised: $it") }
        if (report.review > 0) {
            echo("")
            echo("Needs your review (run: mr review):")
            report.reviewLines.forEach { echo("  - $it") }
        }
        if (catalog.series.isEmpty()) echo("\nNext: mr sync  (downloads the series catalogue built each night)")
    }
}

class ReviewCmd : MrCommand("review", "Confirm or pick the right series for doubtful import rows.") {
    private val list by option("--list", help = "Only list open items").flag()

    override suspend fun AppContext.body() {
        val svc = ReviewService(userDb, { id -> anilist.byIds(listOf(id)).firstOrNull() }, { mangaUpdates.series(it) })
        val items = svc.open()
        if (items.isEmpty()) { echo("Nothing to review."); return }
        echo("${items.size} item(s) to review.\n")
        for ((n, item) in items.withIndex()) {
            val row = svc.row(item)
            val cands = svc.candidates(item)
            echo(plain("[${n + 1}/${items.size}] \"${row.title}\"  (CSV line ${row.line}, ${row.folder}, ${row.chapters} ch)"))
            echo("    ${item.reason}: ${item.detail}")
            cands.forEachIndexed { i, c ->
                val where = c.anilistId?.let { "https://anilist.co/manga/$it" } ?: c.muSeriesId?.let { "https://mangaupdates.com/series/${it.toString(36).padStart(7, '0')}" } ?: ""
                val score = if (c.score > 0) " match ${"%.2f".format(c.score)}" else ""
                echo("    ${i + 1}) ${c.title}  $where$score${if (c.note.isNotEmpty()) "  (${c.note})" else ""}")
            }
            if (list) { echo(""); continue }
            while (true) {
                val input = ask("    Choose 1-${cands.size}, an AniList ID or link, s = skip for now, x = leave out, q = quit: ")
                val choice: ReviewChoice? = when {
                    input.equals("q", true) -> return
                    input.equals("s", true) || input.isEmpty() -> null
                    input.equals("x", true) -> ReviewChoice.Dismiss
                    input.toIntOrNull()?.let { it in 1..cands.size } == true -> {
                        val c = cands[input.toInt() - 1]
                        if (c.anilistId != null) ReviewChoice.Pick(c.anilistId!!, askStatusIfNeeded(row.folder))
                        else ReviewChoice.KeepMangaUpdatesOnly(c.muSeriesId!!, askStatusIfNeeded(row.folder))
                    }
                    else -> (Regex("""anilist\.co/manga/(\d+)""").find(input)?.groupValues?.get(1) ?: input).toIntOrNull()
                        ?.let { ReviewChoice.Pick(it, askStatusIfNeeded(row.folder)) }
                        ?: run { echo("    Didn't understand that."); continue }
                }
                if (choice != null) echo("    " + svc.apply(item, choice))
                break
            }
            echo("")
        }
    }

    private fun ask(question: String): String {
        echo(question, trailingNewline = false)
        return readlnOrNull()?.trim() ?: "q"
    }

    private fun askStatusIfNeeded(folder: String): LibraryStatus? {
        if (LibraryStatus.fromMangaFire(folder) != null) return null
        val s = ask("    Status? r = Reading, c = Completed, h = On-hold, d = Dropped, p = Plan to Read: ").lowercase()
        return when (s) { "r" -> LibraryStatus.READING; "c" -> LibraryStatus.COMPLETED; "h" -> LibraryStatus.ON_HOLD
            "d" -> LibraryStatus.DROPPED; "p" -> LibraryStatus.PLAN_TO_READ; else -> null }
    }
}

class FetchCmd : MrCommand("fetch", "Build the local series catalogue from AniList, MangaDex and MangaUpdates.") {
    private val muTop by option("--mu-top", help = "How many popular series get MangaUpdates stats (1 request each)").int().default(600)
    private val popular by option("--popular", help = "Most popular Korean series to take from AniList (max 5000)").int().default(5000)
    private val newest by option("--newest", help = "Newest Korean series to take from AniList").int().default(1000)

    override suspend fun AppContext.body() {
        val lib = userDb.library()
        val libIds = lib.all().mapNotNull { it.anilistId }.toSet()
        val knownMu = lib.allIds().filter { it.anilistId != null && it.muSeriesId != null }.associate { it.anilistId!! to it.muSeriesId!! }
        val started = System.currentTimeMillis()
        val report = CatalogueBuilder(anilist, mangaDex, listOf(mangaDex, mangaUpdates), catalogDb) { echo(it) }
            .build(BuildOptions(popular, newest, libIds, knownMu, muTop))
        echo("")
        echo("Catalogue: ${report.seriesCount} series (${report.koreanCount} Korean); " +
            "MangaUpdates stats for ${report.withMangaUpdates}, MangaDex stats for ${report.withMangaDex}.")
        echo("Sources: " + report.sourceHealth.entries.joinToString { "${it.key} ${if (it.value) "ok" else "FAILED"}" })
        report.errors.forEach { (k, v) -> echo("  $k: $v") }
        echo("Took ${(System.currentTimeMillis() - started) / 60000} min.")
    }
}

class RecommendCmd : MrCommand("recommend", "Your top recommendations, overall or within main genres.") {
    private val genres by option("--genre", "-g", help = "Main genre(s), comma-separated, e.g. Action,Fantasy").split(",").default(emptyList())
    private val any by option("--any", help = "Series needs any of the genres, not all").flag()
    private val ongoing by option("--ongoing", help = "Only ongoing series").flag()
    private val completed by option("--completed", help = "Only completed series").flag()
    private val minChapters by option("--min-chapters", help = "Only series with at least this many chapters").int()
    private val limit by option("--limit", "-n").int().default(20)
    private val why by option("--why", help = "Show the score breakdown").flag()

    override suspend fun AppContext.body() {
        val catalog = catalog()
        if (catalog.series.isEmpty()) { echo("No catalogue yet. Run: mr sync  (or mr fetch to build one locally)"); throw ProgramResult(1) }
        val cfg = config()
        val rec = Recommender(catalog.series.values, cfg)
        val library = userDb.libraryItems(catalog)
        if (library.isEmpty()) echo("Your library is empty (run mr import), so these are generic picks.\n")

        val known = rec.genreOrder(library).map { it.genre }
        val chosen = genres.map { g -> g.trim() }.filter { it.isNotEmpty() }.map { g ->
            known.firstOrNull { it.equals(g, true) } ?: run {
                echo("Unknown genre \"$g\". Main genres: ${known.joinToString()}"); throw ProgramResult(1)
            }
        }
        if (ongoing && completed) { echo("Pick one of --ongoing / --completed."); throw ProgramResult(1) }
        val filter = RecFilter(chosen.toSet(), !any,
            if (ongoing) SeriesStatusFilter.ONGOING else if (completed) SeriesStatusFilter.COMPLETED else null, minChapters)
        val result = rec.recommend(library, userDb.excludedAnilistIds(), filter, limit)

        val heading = if (chosen.isEmpty()) "Top ${result.items.size} for you" else
            "Top ${result.items.size} in ${chosen.joinToString(if (any) " or " else " + ")}"
        echo("$heading  (from ${result.poolSize} Korean series you haven't read)")
        if (result.skippedUnknownChapters > 0) echo("(${result.skippedUnknownChapters} skipped: chapter count unknown)")
        echo("")
        result.items.forEachIndexed { i, r -> printRec(i + 1, r) }
    }

    private fun printRec(n: Int, r: Recommendation) {
        val s = r.series.record
        val status = when (s.status) { "RELEASING" -> "ongoing"; "FINISHED" -> "completed"; "HIATUS" -> "on hiatus"; "CANCELLED" -> "cancelled"; else -> s.status?.lowercase() ?: "?" }
        val chapters = (s.chapters ?: r.series.stats?.muLatestChapter)?.let { " | $it ch" } ?: ""
        val genres = s.genres.take(4).joinToString("/")
        echo(plain("%2d. %s  [%s%s | %s]".format(n, s.displayTitle, status, chapters, genres)))
        echo(plain("    " + r.reasons.joinToString("  |  ")))
        echo("    https://anilist.co/manga/${s.anilistId}")
        if (why) echo("    score %.3f: ".format(r.score) + r.components.entries.joinToString { "${it.key} ${"%.2f".format(it.value)}" })
    }
}

class GenresCmd : MrCommand("genres", "Main genres, ordered by how much of your history falls in each.") {
    override suspend fun AppContext.body() {
        val catalog = catalog()
        if (catalog.series.isEmpty()) { echo("No catalogue yet. Run: mr sync  (or mr fetch to build one locally)"); throw ProgramResult(1) }
        val order = Recommender(catalog.series.values, config()).genreOrder(userDb.libraryItems(catalog))
        order.forEach { echo("%-14s %5.1f%% of your history   (%d series in catalogue)".format(it.genre, it.share * 100, it.catalogueCount)) }
    }
}

class EvalCmd : MrCommand("eval", "Holdout test: hide some series you liked and check they'd be recommended.") {
    private val folds by option("--folds").int().default(10)
    private val tune by option("--tune", help = "Search for better weights on separate folds, then report").flag()
    private val save by option("--save", help = "With --tune: save the best weights to data/local/rec-config.json").flag()

    override suspend fun AppContext.body() {
        val catalog = catalog()
        if (catalog.series.isEmpty()) { echo("No catalogue yet. Run: mr sync  (or mr fetch to build one locally)"); throw ProgramResult(1) }
        var cfg = config()
        val library = userDb.libraryItems(catalog)
        val probe = Recommender(catalog.series.values, cfg)
        val eligible = catalog.series.values.filter(probe::isEligible).map { it.anilistId }.toSet()
        val popularity = catalog.series.mapValues { it.value.record.popularity ?: 0 }
        if (tune) {
            echo("Tuning weights on $folds separate folds...")
            val results = tuneWeights(probe, library, eligible, cfg, folds)
            val best = results.first()
            val current = tuneWeights(probe, library, eligible, cfg, folds, grid = listOf(cfg.weights)).first()
            echo("  current weights: top20 %.1f%%, top50 %.1f%%".format(current.hitRate20 * 100, current.hitRate50 * 100))
            echo("  best weights:    top20 %.1f%%, top50 %.1f%%  -> %s".format(best.hitRate20 * 100, best.hitRate50 * 100,
                best.weights.asMap().entries.joinToString { "${it.key} %.2f".format(it.value) }))
            cfg = cfg.copy(weights = best.weights)
            if (save) {
                java.io.File(dataDir, "rec-config.json").writeText(
                    kotlinx.serialization.json.Json { prettyPrint = true; encodeDefaults = true }.encodeToString(com.manhwarec.rec.RecConfig.serializer(), cfg))
                echo("  saved to data/local/rec-config.json")
            }
            echo("\nChecking the chosen weights on fresh folds:")
        }
        val rec = Recommender(catalog.series.values, cfg)
        echo("Running $folds folds...")
        val r = evaluate(rec, library, eligible, popularity, cfg, folds)
        echo("")
        echo("Positive series usable for the test: ${r.eligiblePositives}; hidden per fold: ${r.hiddenPerFold}")
        echo("Hidden series found in top 20:  recommender %5.1f%%   popularity-only %5.1f%%".format(r.hitRate20 * 100, r.baselineHitRate20 * 100))
        echo("Hidden series found in top 50:  recommender %5.1f%%   popularity-only %5.1f%%".format(r.hitRate50 * 100, r.baselineHitRate50 * 100))
        echo("Average position of hidden series: top %.1f%% of the pool".format((1 - r.hiddenMeanPercentile) * 100))
        r.droppedMeanPercentile?.let {
            echo("Average position of your Dropped series (${r.droppedCount}): top %.1f%% of the pool (lower in the list is better)".format((1 - it) * 100))
        }
    }
}

class LibraryCmd : MrCommand("library", "Summary of your library.") {
    private val all by option("--all", help = "List every series").flag()

    override suspend fun AppContext.body() {
        val items = userDb.libraryItems(catalog())
        if (items.isEmpty()) { echo("Library is empty. Run: mr import"); return }
        echo("${items.size} series: " + items.groupingBy { it.status.label }.eachCount().entries.joinToString { "${it.key} ${it.value}" })
        echo("Rated: ${items.count { it.rating != null }}; without AniList data: ${items.count { it.record == null }}")
        if (all) items.sortedBy { it.title.lowercase() }.forEach {
            echo("  %-50s %-12s %4d ch%s".format(it.title.take(50), it.status.label, it.chaptersRead, it.rating?.let { r -> "  rated $r" } ?: ""))
        }
    }
}

/** Windows consoles often can't show typographic punctuation; use plain ASCII equivalents. */
fun plain(s: String): String = s
    .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u201C', '"').replace('\u201D', '"')
    .replace('\u2013', '-').replace('\u2014', '-').replace("\u2026", "...").replace('\u00A0', ' ').replace("\u2192", "->")

fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
