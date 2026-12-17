package com.manhwarec.library

import com.manhwarec.catalog.catalogJson
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.ImportRowEntity
import com.manhwarec.db.ImportRunEntity
import com.manhwarec.db.ReviewItemEntity
import com.manhwarec.db.SeriesIdsEntity
import com.manhwarec.db.SeriesMetaCacheEntity
import com.manhwarec.db.SeriesTitleEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.importer.CsvRow
import com.manhwarec.matching.normalizeTitle
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord
import com.manhwarec.resolve.IdResolver
import com.manhwarec.resolve.Resolution
import com.manhwarec.resolve.ResolvedRow
import com.manhwarec.resolve.ResolvedVia
import com.manhwarec.resolve.ReviewCandidate
import com.manhwarec.resolve.ReviewReason
import com.manhwarec.resolve.RowLinks
import com.manhwarec.sources.MuSeries
import kotlinx.serialization.builtins.ListSerializer

data class ImportReport(
    val runId: Long,
    val total: Int,
    val added: Int,
    val raised: Int,
    val unchanged: Int,
    val skippedRemoved: Int,
    val review: Int,
    val viaCounts: Map<String, Int>,
    val reviewLines: List<String>,
    val raisedLines: List<String>,
    /** Rows you chose to leave out at an earlier review, skipped without asking again. */
    val leftOut: Int = 0,
)

/** Imports an export into the library following the re-import rules, sending doubtful rows to review. */
class ImportService(private val db: UserDatabase, private val log: (String) -> Unit = {}) {

    suspend fun import(rows: List<CsvRow>, fileName: String, fileHash: String, resolver: IdResolver): ImportReport {
        val lib = db.library()
        val imports = db.imports()
        val now = currentTimeMillis()
        val runId = imports.insertRun(ImportRunEntity(fileName = fileName, fileHash = fileHash, importedAt = now, totalRows = rows.size))
        val resolved = resolver.resolve(rows)
        val tombstones = lib.tombstones().map { it.seriesKey }.toSet()
        val openReview = imports.openReview()
        val answered = imports.answered()
        // Rows you left out at an earlier review, with the reasons they were asked about then.
        val leftOutRows = answered.filter { it.dismissed }.groupBy({ RowIdentity.of(decodeRow(it.rawJson)) }, { it.reason })
        // Rows you kept as MangaUpdates-only at an earlier review ("mu:<id>"). Picks of AniList series are
        // remembered by the resolver instead (manualChoices), since they resolve to a full AniList record.
        val keptMuOnly = answered.filter { !it.dismissed && SeriesKey.mangaUpdatesIdOf(it.resolvedSeriesKey ?: "") != null }
            .associate { RowIdentity.of(decodeRow(it.rawJson)) to it.resolvedSeriesKey!! }
        // MangaUpdates-only series since moved to their AniList entry (MuUpgrader): "mu:<id>" -> "al:<id>".
        val upgraded = lib.allIds().filter { it.anilistId != null && it.muSeriesId != null }
            .associate { SeriesKey.mangaUpdates(it.muSeriesId!!) to it.seriesKey }

        var added = 0; var raised = 0; var unchanged = 0; var skipped = 0; var review = 0; var leftOut = 0
        val via = mutableMapOf<String, Int>()
        val reviewLines = mutableListOf<String>(); val raisedLines = mutableListOf<String>()
        val rowLog = mutableListOf<ImportRowEntity>()

        /** Saves a merge result, counts it and returns its log label. */
        suspend fun record(outcome: MergeOutcome, title: String): String = when (outcome) {
            is MergeOutcome.Added -> { lib.upsert(outcome.entry); added++; "added" }
            is MergeOutcome.Raised -> {
                lib.upsert(outcome.entry); raised++
                raisedLines += "$title: ${outcome.from} → ${outcome.to}"; "raised"
            }
            MergeOutcome.Unchanged -> { unchanged++; "unchanged" }
            MergeOutcome.SkippedRemoved -> { skipped++; "skipped_removed" }
        }

        /** Status for merging: the row's own, else the library entry's (re-imports never change it). Null = removed or new. */
        suspend fun statusFor(r: ResolvedRow, key: String): LibraryStatus? =
            r.status ?: lib.get(key)?.let { e -> LibraryStatus.entries.firstOrNull { it.name == e.status } }

        for (r in resolved) {
            val rawJson = catalogJson.encodeToString(CsvRow.serializer(), r.row)
            // You said to leave this row out. Leaving out a duplicate only means "not this second copy",
            // so an identical row that resolves cleanly is still merged.
            val leftOutFor = leftOutRows[RowIdentity.of(r.row)]
            if (leftOutFor != null && (r.resolution is Resolution.NeedsReview || leftOutFor.any { it != ReviewReason.DUPLICATE.name })) {
                leftOut++
                rowLog += ImportRowEntity(runId = runId, line = r.row.line, rawJson = rawJson, outcome = "left_out", seriesKey = null, message = null)
                continue
            }
            // You kept this row as MangaUpdates-only before and it still has no AniList match: merge it into that entry.
            val keptKey = keptMuOnly[RowIdentity.of(r.row)]
            // Once AniList has it, the entry lives under its AniList key; merge there, never re-create the old one.
            val muKey = keptKey?.let { k -> if (lib.get(k) == null && k !in tombstones) upgraded[k] ?: k else k }
            if (muKey != null && r.resolution is Resolution.NeedsReview) {
                val status = statusFor(r, muKey)
                if (status != null || muKey in tombstones) {
                    val outcome = if (status == null) MergeOutcome.SkippedRemoved else LibraryMerger.merge(lib.get(muKey), muKey in tombstones,
                        muKey, SeriesKey.anilistIdOf(muKey), r.links.mu ?: SeriesKey.mangaUpdatesIdOf(muKey), status, r.row.chapters, now)
                    val label = record(outcome, r.row.title)
                    via[ResolvedVia.MANUAL.label] = (via[ResolvedVia.MANUAL.label] ?: 0) + 1
                    rowLog += ImportRowEntity(runId = runId, line = r.row.line, rawJson = rawJson, outcome = label, seriesKey = muKey, message = null)
                    continue
                }
            }
            // A row asked about only for its MangaFire status needs no answer when the series is already in
            // your library (or you removed it): re-imports never change status, so it merges like any other.
            val resolution = r.resolution.let { res ->
                val known = (res as? Resolution.NeedsReview)?.statusOnly
                val knownKey = known?.let { SeriesKey.anilist(it.record.anilistId) }
                if (known != null && knownKey != null && (knownKey in tombstones || lib.get(knownKey) != null)) known else res
            }
            when (val res = resolution) {
                is Resolution.Resolved -> {
                    val rec = res.record
                    val key = SeriesKey.anilist(rec.anilistId)
                    // Status only matters for a new entry; without one this row is a series you removed.
                    val status = statusFor(r, key)
                    val outcome = if (status == null) MergeOutcome.SkippedRemoved
                        else LibraryMerger.merge(lib.get(key), key in tombstones, key, rec.anilistId, r.links.mu, status, r.row.chapters, now)
                    val label = record(outcome, rec.displayTitle)
                    if (outcome !is MergeOutcome.SkippedRemoved) {
                        storeSeries(key, rec, r.mu, r.row.title, r.links.mal, r.links.mu, r.links.muSlug, res.via.label, res.confidence, now)
                    }
                    via[res.via.label] = (via[res.via.label] ?: 0) + 1
                    rowLog += ImportRowEntity(runId = runId, line = r.row.line, rawJson = rawJson, outcome = label, seriesKey = key, message = null)
                    // A row that now resolves cleanly clears any older review item for it.
                    openReview.filter { it.rawTitle == r.row.title }.forEach { imports.updateReview(it.copy(dismissed = true)) }
                }
                is Resolution.NeedsReview -> {
                    review++
                    openReview.filter { it.rawTitle == r.row.title }.forEach { imports.updateReview(it.copy(dismissed = true)) }
                    imports.insertReview(
                        ReviewItemEntity(
                            runId = runId, line = r.row.line, rawJson = rawJson, rawTitle = r.row.title,
                            reason = res.reason.name, detail = res.detail,
                            candidatesJson = catalogJson.encodeToString(ListSerializer(ReviewCandidate.serializer()), res.candidates),
                        )
                    )
                    reviewLines += "line ${r.row.line} \"${r.row.title}\": ${res.detail}"
                    rowLog += ImportRowEntity(runId = runId, line = r.row.line, rawJson = rawJson, outcome = "review:${res.reason.name}", seriesKey = null, message = res.detail)
                }
            }
        }
        imports.insertRows(rowLog)
        imports.updateRun(ImportRunEntity(runId, fileName, fileHash, now, rows.size, added, raised, unchanged, skipped, review))
        return ImportReport(runId, rows.size, added, raised, unchanged, skipped, review, via, reviewLines, raisedLines, leftOut)
    }

    private fun decodeRow(rawJson: String) = catalogJson.decodeFromString(CsvRow.serializer(), rawJson)

    /**
     * What a remembered answer is tied to: the row's title and links. Chapters and folder don't count,
     * so the row is asked about again only if its title or links change (for example, it gains a link).
     */
    private data class RowIdentity(val title: String, val links: RowLinks) {
        companion object {
            fun of(row: CsvRow) = RowIdentity(row.title.trim(), RowLinks.of(row))
        }
    }

    /** Stores IDs, every known title and AniList metadata for a library series. */
    suspend fun storeSeries(
        key: String, rec: SeriesRecord?, mu: MuSeries?, mangafireTitle: String?,
        malLink: Int?, muId: Long?, muSlug: String?, resolvedBy: String, confidence: Double, now: Long,
    ) {
        val lib = db.library()
        val existingIds = lib.ids(key)
        if (existingIds == null || existingIds.resolvedBy != "manual" || resolvedBy == "manual") {
            lib.upsertIds(SeriesIdsEntity(key, rec?.anilistId, rec?.idMal ?: malLink, muId ?: existingIds?.muSeriesId,
                muSlug ?: existingIds?.muSlug, existingIds?.mangadexUuid, resolvedBy, confidence))
        }
        val display = rec?.displayTitle ?: mu?.title ?: mangafireTitle
        val titles = buildList {
            rec?.titles?.let { t ->
                t.english?.let { add(it to "anilist_english") }
                t.romaji?.let { add(it to "anilist_romaji") }
                t.native?.let { add(it to "anilist_native") }
                t.synonyms.forEach { add(it to "anilist_synonym") }
            }
            mu?.let { m -> add(m.title to "mu_title"); m.associated.forEach { add(it to "mu_associated") } }
            mangafireTitle?.let { add(it to "mangafire") }
        }.filter { it.first.isNotBlank() }
        lib.insertTitles(titles.map { (t, src) -> SeriesTitleEntity(seriesKey = key, title = t, normalised = normalizeTitle(t), source = src, isDisplay = t == display) })
        if (rec != null) lib.upsertMeta(SeriesMetaCacheEntity(key, catalogJson.encodeToString(SeriesRecord.serializer(), rec), now))
    }
}

/** Your answer to one review item. */
sealed interface ReviewChoice {
    /** This is the series (AniList ID). [status] is needed only when the CSV status was unknown. */
    data class Pick(val anilistId: Int, val status: LibraryStatus? = null) : ReviewChoice
    /** Not on AniList yet: keep it under its MangaUpdates ID. */
    data class KeepMangaUpdatesOnly(val muSeriesId: Long, val status: LibraryStatus? = null) : ReviewChoice
    /** Leave it out of the library. */
    data object Dismiss : ReviewChoice
}

class ReviewService(
    private val db: UserDatabase,
    private val fetchRecord: suspend (Int) -> SeriesRecord?,
    private val fetchMu: suspend (Long) -> MuSeries?,
) {
    suspend fun open(): List<ReviewItemEntity> = db.imports().openReview()

    fun candidates(item: ReviewItemEntity): List<ReviewCandidate> =
        catalogJson.decodeFromString(ListSerializer(ReviewCandidate.serializer()), item.candidatesJson)

    fun row(item: ReviewItemEntity): CsvRow = catalogJson.decodeFromString(CsvRow.serializer(), item.rawJson)

    /** Applies a choice and returns a one-line description of what happened. */
    suspend fun apply(item: ReviewItemEntity, choice: ReviewChoice): String {
        val now = currentTimeMillis()
        val row = row(item)
        val links = com.manhwarec.resolve.RowLinks.of(row)
        if (choice == ReviewChoice.Dismiss) {
            db.imports().updateReview(item.copy(dismissed = true, resolvedAt = now))
            return "Left \"${row.title}\" out of the library."
        }
        val status = when (choice) {
            is ReviewChoice.Pick -> choice.status
            is ReviewChoice.KeepMangaUpdatesOnly -> choice.status
            ReviewChoice.Dismiss -> null
        } ?: LibraryStatus.fromMangaFire(row.folder) ?: return "Needs a status: \"${row.folder}\" isn't a known MangaFire status."

        val (key, rec, mu) = when (choice) {
            is ReviewChoice.Pick -> {
                val rec = fetchRecord(choice.anilistId) ?: return "AniList has no series ${choice.anilistId}."
                Triple(SeriesKey.anilist(rec.anilistId), rec, links.mu?.let { fetchMu(it) })
            }
            is ReviewChoice.KeepMangaUpdatesOnly -> Triple(SeriesKey.mangaUpdates(choice.muSeriesId), null, fetchMu(choice.muSeriesId))
            ReviewChoice.Dismiss -> error("handled above")
        }
        val lib = db.library()
        val tombstoned = lib.tombstones().any { it.seriesKey == key }
        val outcome = LibraryMerger.merge(lib.get(key), tombstoned, key, rec?.anilistId, links.mu ?: mu?.seriesId, status, row.chapters, now)
        val message = when (outcome) {
            is MergeOutcome.Added -> { lib.upsert(outcome.entry); "Added \"${rec?.displayTitle ?: mu?.title ?: row.title}\" as ${status.label}." }
            is MergeOutcome.Raised -> { lib.upsert(outcome.entry); "Already in library; chapters raised to ${outcome.to}." }
            MergeOutcome.Unchanged -> "Already in library; nothing changed."
            MergeOutcome.SkippedRemoved -> "You removed this series earlier, so it wasn't added back."
        }
        ImportService(db).storeSeries(key, rec, mu, row.title, links.mal, links.mu ?: mu?.seriesId, links.muSlug, "manual", 1.0, now)
        db.imports().updateReview(item.copy(resolvedSeriesKey = key, resolvedAt = now))
        return message
    }
}

/** Earlier manual review choices, so the same doubtful row isn't asked about again on re-import. */
suspend fun UserDatabase.manualChoices(): Map<String, Int> {
    val manualKeys = library().allIds().filter { it.resolvedBy == "manual" && it.anilistId != null }.associate { it.seriesKey to it.anilistId!! }
    return library().allTitles().filter { it.source == "mangafire" && it.seriesKey in manualKeys }
        .associate { IdResolver.manualKey(it.title) to manualKeys.getValue(it.seriesKey) }
}

