package com.manhwarec.library

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.FeedbackEntity
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.LibraryTombstoneEntity
import com.manhwarec.db.SeriesIdsEntity
import com.manhwarec.db.SeriesMetaCacheEntity
import com.manhwarec.db.SeriesTitleEntity
import com.manhwarec.db.TriedMarkEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.matching.normalizeTitle
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A JSON copy of your library: entries, removed series, IDs, every known title, cached metadata and feedback. */
@Serializable
data class LibraryBackup(
    val app: String = APP,
    val format: Int = FORMAT,
    val exportedAt: Long,
    val entries: List<Entry>,
    val removed: List<Removed> = emptyList(),
    val ids: List<Ids> = emptyList(),
    val titles: List<Title> = emptyList(),
    val meta: List<Meta> = emptyList(),
    val feedback: List<Feedback> = emptyList(),
    /** When series became Tried and their numbers then (2.2). Older versions ignore it; older backups lack it. */
    val tried: List<Tried> = emptyList(),
) {
    @Serializable data class Entry(
        val seriesKey: String, val anilistId: Int? = null, val muSeriesId: Long? = null, val status: String,
        val chaptersRead: Int = 0, val rating: Int? = null, val statusSource: String = "import", val chaptersSource: String = "import",
        val addedAt: Long, val updatedAt: Long, val ratingUpdatedAt: Long? = null, val notes: String? = null,
    )
    @Serializable data class Removed(val seriesKey: String, val removedAt: Long)
    @Serializable data class Ids(
        val seriesKey: String, val anilistId: Int? = null, val malId: Int? = null, val muSeriesId: Long? = null,
        val muSlug: String? = null, val mangadexUuid: String? = null, val resolvedBy: String, val confidence: Double,
    )
    @Serializable data class Title(val seriesKey: String, val title: String, val source: String, val isDisplay: Boolean = false)
    @Serializable data class Meta(val seriesKey: String, val recordJson: String, val fetchedAt: Long)
    @Serializable data class Feedback(val seriesKey: String, val kind: String, val createdAt: Long)
    @Serializable data class Tried(
        val seriesKey: String, val triedAt: Long, val baselineAt: Long? = null, val alMean: Int? = null,
        val alPopularity: Int? = null, val muBayesian: Double? = null, val muVotes: Int? = null,
        val mdFollows: Int? = null, val chapters: Int? = null,
    )

    companion object {
        const val APP = "ManhwaRecommender"
        const val FORMAT = 1
    }
}

data class RestoreReport(
    val added: Int,
    val raised: Int,
    val unchanged: Int,
    /** In the backup, but you removed them on this device. */
    val skippedRemoved: Int,
    val invalid: Int,
) {
    val summary: String get() = "Added $added, chapters raised for $raised, unchanged $unchanged" +
        (if (skippedRemoved > 0) ", skipped $skippedRemoved you removed here" else "") +
        (if (invalid > 0) ", ignored $invalid unreadable" else "") + "."
}

class BackupFormatException(message: String) : Exception(message)

class LibraryBackupService(private val db: UserDatabase, private val now: () -> Long = ::currentTimeMillis) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(): String {
        val lib = db.library()
        val backup = LibraryBackup(
            exportedAt = now(),
            entries = lib.all().map { LibraryBackup.Entry(it.seriesKey, it.anilistId, it.muSeriesId, it.status, it.chaptersRead, it.rating,
                it.statusSource, it.chaptersSource, it.addedAt, it.updatedAt, it.ratingUpdatedAt, it.notes) },
            removed = lib.tombstones().map { LibraryBackup.Removed(it.seriesKey, it.removedAt) },
            ids = lib.allIds().map { LibraryBackup.Ids(it.seriesKey, it.anilistId, it.malId, it.muSeriesId, it.muSlug, it.mangadexUuid, it.resolvedBy, it.confidence) },
            titles = lib.allTitles().map { LibraryBackup.Title(it.seriesKey, it.title, it.source, it.isDisplay) },
            meta = lib.allMeta().map { LibraryBackup.Meta(it.seriesKey, it.recordJson, it.fetchedAt) },
            feedback = lib.feedback().map { LibraryBackup.Feedback(it.seriesKey, it.kind, it.createdAt) },
            tried = lib.triedMarks().map { LibraryBackup.Tried(it.seriesKey, it.triedAt, it.baselineAt, it.alMean,
                it.alPopularity, it.muBayesian, it.muVotes, it.mdFollows, it.chapters) },
        )
        return json.encodeToString(LibraryBackup.serializer(), backup)
    }

    fun parse(text: String): LibraryBackup {
        val b = try { json.decodeFromString(LibraryBackup.serializer(), text) } catch (e: Exception) {
            throw BackupFormatException("This isn't a library backup from this app (${e.message?.take(120)})")
        }
        if (b.app != LibraryBackup.APP) throw BackupFormatException("This backup is from \"${b.app}\", not this app")
        if (b.format > LibraryBackup.FORMAT) throw BackupFormatException("This backup was made by a newer version of the app; update it first")
        return b
    }

    /**
     * Merges a backup into the library with the re-import rules: a series you don't have is added
     * exactly as backed up (status, rating, chapters); one you already have only gets its chapters
     * raised, never lowered, and its status and rating are never changed; one you removed on this
     * device stays removed.
     *
     * A series the backup holds as MangaUpdates-only ("mu:<id>") that has since moved to its AniList entry
     * on this device (see [MuUpgrader]) is treated as that AniList entry, as a re-import does.
     */
    suspend fun restore(backup: LibraryBackup): RestoreReport {
        val lib = db.library()
        val t = now()
        val tombstoned = lib.tombstones().map { it.seriesKey }.toSet()
        val upgraded = lib.allIds().filter { it.anilistId != null && it.muSeriesId != null }
            .associate { SeriesKey.mangaUpdates(it.muSeriesId!!) to it.seriesKey }
        val muHere = lib.all().map { it.seriesKey }.filter { SeriesKey.mangaUpdatesIdOf(it) != null }.toSet()
        /** The key this device keeps the series under. */
        fun keyHere(key: String): String =
            if (key in muHere || key in tombstoned) key else upgraded[key] ?: key
        var added = 0; var raised = 0; var unchanged = 0; var skipped = 0; var invalid = 0
        val kept = mutableSetOf<String>()

        for (e in backup.entries) {
            val status = LibraryStatus.entries.firstOrNull { it.name == e.status }
            if (status == null || e.seriesKey.isBlank()) { invalid++; continue }
            val key = keyHere(e.seriesKey)
            val anilistId = SeriesKey.anilistIdOf(key) ?: e.anilistId
            val existing = lib.get(key)
            if (existing == null) {
                if (key in tombstoned) { skipped++; continue }
                lib.upsert(LibraryEntryEntity(key, anilistId, e.muSeriesId, status.name, e.chaptersRead.coerceAtLeast(0),
                    e.rating?.takeIf { it in 1..10 }, e.statusSource, e.chaptersSource, e.addedAt, e.updatedAt, e.ratingUpdatedAt, e.notes))
                added++
            } else {
                when (val o = LibraryMerger.merge(existing, false, key, anilistId, e.muSeriesId, status, e.chaptersRead, t)) {
                    is MergeOutcome.Raised -> { lib.upsert(o.entry); raised++ }
                    else -> unchanged++
                }
            }
            // Its IDs, titles and metadata are restored only when it was restored under the backup's own key.
            if (key == e.seriesKey) kept += key
        }

        val inLibrary = lib.all().map { it.seriesKey }.toSet()
        backup.removed.map { it.copy(seriesKey = keyHere(it.seriesKey)) }
            .filter { it.seriesKey !in inLibrary && it.seriesKey !in tombstoned }
            .forEach { lib.addTombstone(LibraryTombstoneEntity(it.seriesKey, it.removedAt)) }

        val haveIds = lib.allIds().map { it.seriesKey }.toSet()
        backup.ids.filter { it.seriesKey !in haveIds && it.seriesKey in kept }.forEach {
            lib.upsertIds(SeriesIdsEntity(it.seriesKey, it.anilistId, it.malId, it.muSeriesId, it.muSlug, it.mangadexUuid, it.resolvedBy, it.confidence))
        }
        lib.insertTitles(backup.titles.filter { it.seriesKey in kept && it.title.isNotBlank() }
            .map { SeriesTitleEntity(seriesKey = it.seriesKey, title = it.title, normalised = normalizeTitle(it.title), source = it.source, isDisplay = it.isDisplay) })
        val haveMeta = lib.allMeta().map { it.seriesKey }.toSet()
        backup.meta.filter { it.seriesKey !in haveMeta && it.seriesKey in kept }
            .forEach { lib.upsertMeta(SeriesMetaCacheEntity(it.seriesKey, it.recordJson, it.fetchedAt)) }
        val haveFeedback = lib.feedback().map { it.seriesKey to it.kind }.toSet()
        backup.feedback.map { it.copy(seriesKey = keyHere(it.seriesKey)) }.filter { (it.seriesKey to it.kind) !in haveFeedback }.distinct()
            .forEach { lib.addFeedback(FeedbackEntity(seriesKey = it.seriesKey, kind = it.kind, createdAt = it.createdAt)) }
        // A mark this device already has wins: it knows best when you tried the series here.
        val haveMarks = lib.triedMarks().map { it.seriesKey }.toSet()
        val libraryNow = lib.all().map { it.seriesKey }.toSet()
        backup.tried.map { it.copy(seriesKey = keyHere(it.seriesKey)) }
            .filter { it.seriesKey !in haveMarks && it.seriesKey in libraryNow }.distinctBy { it.seriesKey }
            .forEach { lib.upsertTriedMark(TriedMarkEntity(it.seriesKey, it.triedAt, it.baselineAt, it.alMean, it.alPopularity,
                it.muBayesian, it.muVotes, it.mdFollows, it.chapters)) }

        return RestoreReport(added, raised, unchanged, skipped, invalid)
    }
}
