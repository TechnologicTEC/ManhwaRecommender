package com.manhwarec.resolve

import com.manhwarec.catalog.MdIndex
import com.manhwarec.importer.CsvRow
import com.manhwarec.importer.LinkParser
import com.manhwarec.matching.MatchCandidate
import com.manhwarec.matching.TitleIndex
import com.manhwarec.matching.MatchResult
import com.manhwarec.matching.bestMatch
import com.manhwarec.matching.bestSimilarity
import com.manhwarec.matching.normalizeTitle

import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesKind
import com.manhwarec.model.SeriesRecord
import com.manhwarec.sources.AniListApi
import com.manhwarec.sources.MuSearchHit
import com.manhwarec.sources.MuSeries
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** IDs taken from a row's links. */
data class RowLinks(val al: Int?, val mal: Int?, val muSlug: String?, val mu: Long?) {
    val hasAny get() = al != null || mal != null || mu != null

    companion object {
        fun of(row: CsvRow): RowLinks {
            val slug = LinkParser.muSlug(row.muUrl)
            return RowLinks(LinkParser.anilistId(row.alUrl), LinkParser.malId(row.malUrl), slug, slug?.let(LinkParser::muSlugToId))
        }
    }
}

enum class ResolvedVia(val label: String) {
    LINK("link"), VIA_MAL("via_mal"), VIA_MANGADEX("via_mangadex"), FUZZY("fuzzy"), MANUAL("manual")
}

enum class ReviewReason(val explain: String) {
    NO_LINKS("Row has no links; no confident title match"),
    CONFLICT("Row's links point to different series"),
    LOW_CONFIDENCE("No confident title match"),
    UNKNOWN_STATUS("MangaFire status isn't one of the five known values"),
    NOT_ON_ANILIST("Not found on AniList"),
    DUPLICATE("Same series as another row"),
}

@Serializable
data class ReviewCandidate(
    val anilistId: Int? = null,
    val muSeriesId: Long? = null,
    val title: String,
    val score: Double,
    val note: String = "",
)

sealed interface Resolution {
    data class Resolved(val record: SeriesRecord, val via: ResolvedVia, val confidence: Double) : Resolution
    data class NeedsReview(
        val reason: ReviewReason,
        val detail: String,
        val candidates: List<ReviewCandidate>,
        /** For [ReviewReason.UNKNOWN_STATUS] only: the series the row did resolve to, when it was only the status that was missing. */
        val statusOnly: Resolved? = null,
    ) : Resolution
}

data class ResolvedRow(
    val row: CsvRow,
    val links: RowLinks,
    val mu: MuSeries?,
    val status: LibraryStatus?,
    val resolution: Resolution,
)

/**
 * Turns export rows into AniList series. Identity comes from links; a row is only accepted when its
 * links agree with each other (and with MangaDex's cross-links). Titles are used only for rows with
 * no usable link, and only a confident, unambiguous match is accepted — everything else goes to review.
 */
class IdResolver(
    private val anilist: AniListApi,
    private val muLookup: suspend (Long) -> MuSeries?,
    private val md: MdIndex,
    private val titleIndex: TitleIndex,
    /** Earlier manual choices: [manualKey] of the MangaFire title -> AniList ID. Used only when the row's own links don't settle it. */
    private val manual: Map<String, Int> = emptyMap(),
    private val log: (String) -> Unit = {},
    /** MangaUpdates title search, to offer MangaUpdates-only matches for rows AniList doesn't know. */
    private val muSearch: suspend (String) -> List<MuSearchHit> = { emptyList() },
    /**
     * Country of each catalogue comic (AniList ID -> "KR", "JP"…), so a manhwa can win a tie without asking
     * AniList. Novels and one-shots must be left out: they're never "the manhwa".
     */
    private val countries: Map<Int, String> = emptyMap(),
    /** AniList IDs already in the library. A tie that involves one of them is never settled automatically. */
    private val inLibrary: Set<Int> = emptySet(),
) {
    private val muCache = mutableMapOf<Long, MuSeries?>()
    private val recCache = mutableMapOf<Int, SeriesRecord?>()
    /** AniList IDs that rows of this import point at by link, or that earlier rows resolved to. */
    private val claimed = mutableSetOf<Int>()

    suspend fun resolve(rows: List<CsvRow>): List<ResolvedRow> {
        val links = rows.map(RowLinks::of)
        claimed += links.mapNotNull { it.al }
        anilist.byIds(links.mapNotNull { it.al } + manual.values).forEach { recCache[it.anilistId] = it }
        val malIds = links.filter { it.al == null || recCache[it.al] == null }.mapNotNull { it.mal }
        val byMal = if (malIds.isEmpty()) emptyMap() else
            anilist.byMalIds(malIds).filter { it.format != "NOVEL" && it.idMal != null }.associateBy { it.idMal!! }
        byMal.values.forEach { recCache[it.anilistId] = it }

        val withMu = links.mapNotNull { it.mu }.distinct()
        if (withMu.isNotEmpty()) log("MangaUpdates: looking up ${withMu.size} series (about ${withMu.size}s the first time)...")
        withMu.forEachIndexed { i, id ->
            mu(id)
            if ((i + 1) % 25 == 0) log("  ${i + 1} / ${withMu.size}")
        }

        val seen = mutableMapOf<Int, Int>()
        return rows.zip(links).map { (row, l) ->
            val muSeries = l.mu?.let { mu(it) }
            var res = resolveOne(row, l, muSeries, byMal)
            if (res is Resolution.Resolved) {
                claimed += res.record.anilistId
                val prev = seen.putIfAbsent(res.record.anilistId, row.line)
                if (prev != null) {
                    res = Resolution.NeedsReview(ReviewReason.DUPLICATE, "Same series as CSV line $prev",
                        listOf(candidate(res.record, row.title)))
                }
            }
            val status = LibraryStatus.fromMangaFire(row.folder)
            if (status == null) {
                val cands = when (res) {
                    is Resolution.Resolved -> listOf(candidate(res.record, row.title))
                    is Resolution.NeedsReview -> res.candidates
                }
                res = Resolution.NeedsReview(ReviewReason.UNKNOWN_STATUS, "MangaFire status \"${row.folder}\"", cands,
                    statusOnly = res as? Resolution.Resolved)
            }
            ResolvedRow(row, l, muSeries, status, res)
        }
    }

    private suspend fun resolveOne(row: CsvRow, l: RowLinks, mu: MuSeries?, byMal: Map<Int, SeriesRecord>): Resolution {
        // The row's own AniList link, else its MAL link. When the links agree, that's the series, whatever
        // was answered earlier for some other row with a similar title.
        val alRec = l.al?.let { recCache[it] }
        val malRec = if (alRec == null) l.mal?.let { byMal[it] } else null
        val linked = alRec ?: malRec
        val problems = linked?.let { crossCheck(it, row, l, mu) }.orEmpty()
        if (linked != null && problems.isEmpty()) {
            return if (alRec != null) Resolution.Resolved(alRec, ResolvedVia.LINK, 1.0) else Resolution.Resolved(linked, ResolvedVia.VIA_MAL, 0.98)
        }

        // Your answer at an earlier review of this row (its links were missing or disagreed).
        manual[manualKey(row.title)]?.let { id -> record(id)?.let { return Resolution.Resolved(it, ResolvedVia.MANUAL, 1.0) } }

        val brokenAl = if (l.al != null && alRec == null) "AniList link ${l.al} doesn't exist. " else ""
        if (linked != null) {
            return Resolution.NeedsReview(ReviewReason.CONFLICT, brokenAl + problems.joinToString("; "), conflictCandidates(linked, row, l, mu))
        }

        if (l.mu != null) {
            val als = md.alByMu[l.mu].orEmpty()
            if (als.size == 1) {
                val rec = record(als.single())
                if (rec != null) {
                    val score = bestSimilarity(mu?.allTitles ?: listOf(row.title), rec.titles.all() + row.title)
                    // MangaDex's pairing is trusted only if the row's other links don't contradict it.
                    if (score >= TITLE_AGREEMENT && crossCheck(rec, row, l, mu).isEmpty()) {
                        return Resolution.Resolved(rec, ResolvedVia.VIA_MANGADEX, 0.95)
                    }
                }
            }
        }
        return fuzzy(row, l, mu, brokenAl)
    }

    private suspend fun fuzzy(row: CsvRow, l: RowLinks, mu: MuSeries?, prefix: String): Resolution {
        val queries = (listOf(row.title) + mu?.allTitles.orEmpty()).filter { it.isNotBlank() }.distinct()
        val local = titleIndex.candidates(queries, minScore = 0.7)
        val searchTerms = (listOf(row.title, row.title.replace(YEAR_SUFFIX, "")) + listOfNotNull(mu?.title))
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val searched = searchTerms.flatMap { q ->
            try { anilist.search(q, 8) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }.filter { it.format != "NOVEL" }
        searched.forEach { recCache[it.anilistId] = it }
        val cands = local + searched.filter { r -> bestSimilarity(queries, r.titles.all()) >= 0.7 }.map { MatchCandidate(SeriesKey.anilist(it.anilistId), listOf(it.displayTitle) + it.titles.all()) }
        val result = preferManhwa(bestMatch(queries, cands), l)
        var yearNote = ""
        var linkProblems = emptyList<String>()
        if (result.confident) {
            val id = SeriesKey.anilistIdOf(result.best!!.key)
            val rec = id?.let { record(it) }
            val clash = rec?.let { yearClash(row, mu, it) }
            // A title match never outranks the row's links: a MAL or MangaUpdates link that points
            // elsewhere means this is a different series with the same name.
            linkProblems = if (rec != null && clash == null) crossCheck(rec, row, l, mu) else emptyList()
            if (rec != null && clash == null && linkProblems.isEmpty()) return Resolution.Resolved(rec, ResolvedVia.FUZZY, result.score)
            if (clash != null) yearNote = " $clash"
            if (linkProblems.isNotEmpty()) yearNote += " Title matches \"${rec!!.displayTitle}\", but: ${linkProblems.joinToString("; ")}."
        }
        val review = result.ranked.take(5).mapNotNull { (c, score) ->
            val id = SeriesKey.anilistIdOf(c.key) ?: return@mapNotNull null
            ReviewCandidate(id, null, recCache[id]?.displayTitle ?: titleIndex.displayTitle(c.key) ?: c.titles.first(), score)
        }.toMutableList()
        if (l.mu != null) {
            review += ReviewCandidate(null, l.mu, mu?.title ?: row.title, 0.0, "keep as MangaUpdates-only")
        } else {
            val hits = try { muSearch(row.title.replace(YEAR_SUFFIX, "").trim()) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            hits.filter { it.type != null && it.type !in setOf("Novel", "Doujinshi") }
                .map { h -> h to bestSimilarity(listOf(row.title), listOfNotNull(h.title, h.hitTitle)) }
                .filter { it.second >= 0.7 }.sortedByDescending { it.second }.take(3)
                .forEach { (h, score) ->
                    review += ReviewCandidate(null, h.seriesId, "${h.title} (${listOfNotNull(h.type, h.year).joinToString(", ")})",
                        score, "MangaUpdates only - not on AniList")
                }
        }
        val reason = when {
            linkProblems.isNotEmpty() -> ReviewReason.CONFLICT
            result.ranked.isEmpty() && review.isNotEmpty() && review.none { it.anilistId != null } -> ReviewReason.NOT_ON_ANILIST
            !l.hasAny -> ReviewReason.NO_LINKS
            else -> ReviewReason.LOW_CONFIDENCE
        }
        val best = result.best?.let { " Best guess scored ${fmt(result.score)}" + (if (result.runnerUp != null) ", next ${fmt(result.runnerUpScore)}" else "") + "." } ?: ""
        return Resolution.NeedsReview(reason, (prefix + reason.explain + "." + best + yearNote).trim(), review)
    }

    /** Problems found when comparing a row's links with what the sites say. Empty = consistent. */
    private fun crossCheck(rec: SeriesRecord, row: CsvRow, l: RowLinks, mu: MuSeries?): List<String> {
        val problems = mutableListOf<String>()
        val id = rec.anilistId
        if (l.mal != null) {
            if (rec.idMal != null && rec.idMal != l.mal) {
                problems += "AniList $id is MAL ${rec.idMal}, but the MAL link is ${l.mal}"
            } else if (rec.idMal == null) {
                val mdMal = md.malByAl[id].orEmpty()
                if (mdMal.isNotEmpty() && l.mal !in mdMal) problems += "MangaDex pairs AniList $id with MAL ${mdMal.joinToString()}, not ${l.mal}"
            }
        }
        if (l.mu != null) {
            val mdAls = md.alByMu[l.mu].orEmpty()
            val mdMus = md.muByAl[id].orEmpty()
            when {
                mdAls.isNotEmpty() && id !in mdAls ->
                    problems += "MangaDex pairs this MangaUpdates entry with AniList ${mdAls.joinToString()}, not $id"
                mdMus.isNotEmpty() && l.mu !in mdMus ->
                    problems += "MangaDex pairs AniList $id with a different MangaUpdates entry"
                mdAls.isEmpty() && mdMus.isEmpty() && mu != null -> {
                    val score = bestSimilarity(mu.allTitles, rec.titles.all() + row.title)
                    if (score < TITLE_AGREEMENT) {
                        problems += "MangaUpdates calls it \"${mu.title}\" but AniList calls it \"${rec.displayTitle}\" (title match ${fmt(score)})"
                    }
                }
            }
        }
        return problems
    }

    /** A title match is not enough when the years say these are different releases (e.g. a 2025 remake). */
    private fun yearClash(row: CsvRow, mu: MuSeries?, rec: SeriesRecord): String? {
        val start = rec.startYear ?: return null
        val claimed = YEAR_SUFFIX.find(row.title)?.groupValues?.get(1)?.toIntOrNull() ?: mu?.year ?: return null
        return if (kotlin.math.abs(claimed - start) > 1) "Title matches \"${rec.displayTitle}\" but that started in $start, not $claimed." else null
    }

    private suspend fun conflictCandidates(rec: SeriesRecord, row: CsvRow, l: RowLinks, mu: MuSeries?): List<ReviewCandidate> {
        val out = mutableListOf(candidate(rec, row.title, "from the AniList link"))
        if (l.mal != null && rec.idMal != l.mal) {
            try { anilist.byMalIds(listOf(l.mal)).firstOrNull()?.let { out += candidate(it, row.title, "from the MAL link") } }
            catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        if (l.mu != null) {
            md.alByMu[l.mu].orEmpty().filter { it != rec.anilistId }.forEach { id ->
                record(id)?.let { out += candidate(it, row.title, "MangaDex's match for the MangaUpdates link") }
            }
            out += ReviewCandidate(null, l.mu, mu?.title ?: row.title, 0.0, "keep as MangaUpdates-only")
        }
        return out.distinctBy { it.anilistId to it.muSeriesId }
    }

    private fun candidate(rec: SeriesRecord, title: String, note: String = "") =
        ReviewCandidate(rec.anilistId, null, rec.displayTitle, bestSimilarity(listOf(title), rec.titles.all()), note)

    /**
     * Manhwa first: when a Korean comic ties for the best title match and everything else that close is
     * known to be a comic from another country (a manga with the same name), the match is the manhwa
     * rather than a question for the review list. Kept deliberately narrow, because a wrong guess quietly
     * adds the wrong series. It is left exactly as it was (review) when:
     *  - the row has any link: a link to the Japanese series would be ignored by a title-only choice;
     *  - one of the tied series is already in the library, or another row of this import is that series
     *    (by its link, or resolved earlier): this row may well be the other one of the pair;
     *  - there are two Korean series, a country isn't known, or one is a novel or one-shot;
     *  - the manhwa only comes close to the best score.
     * The usual checks (year, the row's links) still apply to the manhwa afterwards.
     */
    private fun preferManhwa(result: MatchResult, links: RowLinks): MatchResult {
        if (links.hasAny) return result
        if (result.best == null || result.confident || result.score < MatchResult.ACCEPT_SCORE) return result
        val close = result.ranked.takeWhile { result.score - it.second < MatchResult.ACCEPT_MARGIN }
        if (close.size !in 2..6) return result
        val ids = close.map { (c, _) -> SeriesKey.anilistIdOf(c.key) }
        if (ids.any { it == null || it in inLibrary || it in claimed }) return result
        // Only what's already known (this import's lookups and the catalogue): no extra requests for a tie-break.
        val from = ids.map { id ->
            val rec = recCache[id]
            if (rec != null && rec.format in NOT_COMICS) null else rec?.country ?: countries[id]
        }
        if (from.any { it == null }) return result
        val manhwa = close.filterIndexed { i, _ -> from[i] == SeriesKind.MANHWA.country }.singleOrNull() ?: return result
        if (manhwa.second < result.score) return result
        val others = result.ranked.filter { it !== manhwa }
        val next = others.firstOrNull { it !in close }
        return MatchResult(manhwa.first, manhwa.second, next?.first, next?.second ?: 0.0, listOf(manhwa) + others)
    }

    private suspend fun record(id: Int): SeriesRecord? {
        if (id in recCache) return recCache[id]
        val r = try { anilist.byIds(listOf(id)).firstOrNull() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        recCache[id] = r
        return r
    }

    private suspend fun mu(id: Long): MuSeries? {
        if (id in muCache) return muCache[id]
        val r = try { muLookup(id) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            log("  MangaUpdates $id: ${e.message}"); null
        }
        muCache[id] = r
        return r
    }

    companion object {
        /** Minimum title agreement between two sites before their link pairing is trusted. */
        const val TITLE_AGREEMENT = 0.80
        /** AniList formats that are never "the manhwa" or "the manga" (the recommender leaves them out too). */
        val NOT_COMICS = setOf("NOVEL", "ONE_SHOT")

        /**
         * How an earlier answer is remembered: the row's MangaFire title exactly (ignoring case and outer
         * spaces). Not the looser [normalizeTitle], which drops "(2025)" and "The " and would carry an
         * answer about a remake over to the original.
         */
        fun manualKey(mangafireTitle: String): String = mangafireTitle.trim().lowercase()
        private val YEAR_SUFFIX = Regex("""\s*[(\[]\s*(\d{4})\s*[)\]]\s*$""")
        private fun fmt(d: Double) = ((d * 100).toInt() / 100.0).toString()
    }
}

