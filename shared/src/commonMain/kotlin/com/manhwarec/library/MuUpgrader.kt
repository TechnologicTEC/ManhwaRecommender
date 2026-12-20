package com.manhwarec.library

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.manhwarec.catalog.catalogJson
import com.manhwarec.currentTimeMillis
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.db.LibraryTombstoneEntity
import com.manhwarec.db.SeriesIdsEntity
import com.manhwarec.db.UserDatabase
import com.manhwarec.matching.bestSimilarity
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord
import com.manhwarec.resolve.IdResolver

/** A series you kept under its MangaUpdates ID that has now been moved to its AniList entry. */
data class MuUpgrade(
    val muKey: String,
    val alKey: String,
    val title: String,
    /** The AniList entry was already in your library too; the two were combined into one. */
    val merged: Boolean,
    /** Only a removal was moved (the series wasn't in your library). */
    val removedOnly: Boolean = false,
)

/**
 * A series AniList didn't have is kept under its MangaUpdates ID ("mu:<id>"). Once AniList adds it,
 * the catalogue links that MangaUpdates ID to an AniList series (through MangaDex's cross-site
 * links), and the same series could show up twice: recommended, or added again from search.
 *
 * This moves such an entry to its AniList key ("al:<id>"), keeping your status, rating, chapters read,
 * notes and dates. If the AniList entry is already in your library, the two are combined (see [combine]).
 * A removed MangaUpdates-only series stays removed under its AniList key (so it isn't recommended).
 * Every title you knew it by moves too, so a re-import of the same MangaFire row lands on the AniList entry.
 *
 * A link is only trusted when it points to exactly one AniList series and the titles agree.
 */
class MuUpgrader(private val db: UserDatabase, private val now: () -> Long = ::currentTimeMillis) {

    /** MangaUpdates IDs of series kept as MangaUpdates-only, in the library or removed. */
    suspend fun pendingMuIds(): Set<Long> {
        val lib = db.library()
        return (lib.all().map { it.seriesKey } + lib.tombstones().map { it.seriesKey })
            .mapNotNull(SeriesKey::mangaUpdatesIdOf).toSet()
    }

    /**
     * Upgrades every MangaUpdates-only series that [matches] links to exactly one AniList series
     * with agreeing titles. [matches]: MangaUpdates ID -> AniList series linked to it.
     */
    suspend fun upgrade(matches: Map<Long, List<SeriesRecord>>): List<MuUpgrade> {
        val out = mutableListOf<MuUpgrade>()
        for (muId in pendingMuIds()) {
            val record = matches[muId].orEmpty().distinctBy { it.anilistId }.singleOrNull() ?: continue
            val muKey = SeriesKey.mangaUpdates(muId)
            val known = db.library().allTitles().filter { it.seriesKey == muKey }.map { it.title }
            if (known.isEmpty() || bestSimilarity(known, record.titles.all()) < IdResolver.TITLE_AGREEMENT) continue
            out += move(muId, record)
        }
        return out
    }

    private suspend fun move(muId: Long, record: SeriesRecord): MuUpgrade {
        val muKey = SeriesKey.mangaUpdates(muId)
        val alKey = SeriesKey.anilist(record.anilistId)
        val lib = db.library()
        return db.useWriterConnection { conn ->
            conn.immediateTransaction {
                val t = now()
                val muEntry = lib.get(muKey)
                val alEntry = lib.get(alKey)
                val tombstones = lib.tombstones().associateBy { it.seriesKey }
                var merged = false
                if (muEntry != null) {
                    val moved = muEntry.copy(seriesKey = alKey, anilistId = record.anilistId, muSeriesId = muId)
                    lib.delete(muKey)
                    lib.upsert(if (alEntry == null) moved else combine(alEntry, moved).also { merged = true })
                    // It's in your library, so an older removal of the AniList entry no longer applies.
                    lib.removeTombstone(alKey)
                } else if (alEntry == null) {
                    // Removed while MangaUpdates-only: keep it removed (and out of recommendations) under its AniList key.
                    tombstones[muKey]?.let { lib.addTombstone(LibraryTombstoneEntity(alKey, it.removedAt)) }
                }
                lib.removeTombstone(muKey)

                val muIds = lib.ids(muKey)
                val alIds = lib.ids(alKey)
                val manual = muIds?.resolvedBy == "manual" || alIds?.resolvedBy == "manual"
                val muTitles = lib.allTitles().filter { it.seriesKey == muKey }
                // AniList's titles and metadata, with AniList's display title.
                ImportService(db).storeSeries(alKey, record, null, null, null, muId, muIds?.muSlug, "via_mangadex", 0.95, t)
                lib.upsertIds(SeriesIdsEntity(
                    seriesKey = alKey, anilistId = record.anilistId,
                    malId = record.idMal ?: alIds?.malId ?: muIds?.malId, muSeriesId = muId,
                    muSlug = muIds?.muSlug ?: alIds?.muSlug, mangadexUuid = alIds?.mangadexUuid ?: muIds?.mangadexUuid,
                    // Your earlier answer ("keep it as MangaUpdates-only") now means this AniList series.
                    resolvedBy = if (manual) "manual" else alIds?.resolvedBy ?: "via_mangadex",
                    confidence = if (manual) 1.0 else alIds?.confidence ?: 0.95,
                ))
                lib.insertTitles(muTitles.map { it.copy(id = 0, seriesKey = alKey, isDisplay = false) })
                lib.deleteTitles(muKey)
                lib.deleteIds(muKey)
                lib.deleteMeta(muKey)
                lib.moveFeedback(muKey, alKey)
                // When it became Tried moves too (a mark the AniList entry already has wins).
                lib.triedMarks().firstOrNull { it.seriesKey == muKey }?.let { m ->
                    if (lib.triedMarks().none { it.seriesKey == alKey }) lib.upsertTriedMark(m.copy(seriesKey = alKey))
                    lib.deleteTriedMark(muKey)
                }
                MuUpgrade(muKey, alKey, record.displayTitle, merged, removedOnly = muEntry == null)
            }
        }
    }

    companion object {
        /**
         * Combines two library entries for the same series: the status from the one changed most recently
         * (but Plan to Read never replaces a real reading status, since a copy added from a recommendation
         * usually starts as Plan to Read), the rating given most recently, the higher chapter count, the
         * earliest "added" date.
         */
        fun combine(a: LibraryEntryEntity, b: LibraryEntryEntity): LibraryEntryEntity {
            val read = listOf(a, b).filter { it.status != LibraryStatus.PLAN_TO_READ.name }.ifEmpty { listOf(a, b) }
            val newer = read.maxBy { it.updatedAt }
            val rated = listOf(a, b).filter { it.rating != null }.maxByOrNull { it.ratingUpdatedAt ?: 0L }
            val moreChapters = if (b.chaptersRead > a.chaptersRead) b else a
            val notes = listOfNotNull(a.notes, b.notes).filter { it.isNotBlank() }.distinct().joinToString("\n").ifEmpty { null }
            return a.copy(
                muSeriesId = a.muSeriesId ?: b.muSeriesId,
                status = newer.status, statusSource = newer.statusSource,
                chaptersRead = moreChapters.chaptersRead, chaptersSource = moreChapters.chaptersSource,
                rating = rated?.rating, ratingUpdatedAt = rated?.ratingUpdatedAt,
                addedAt = minOf(a.addedAt, b.addedAt), updatedAt = maxOf(a.updatedAt, b.updatedAt),
                notes = notes,
            )
        }
    }
}

/**
 * AniList series the catalogue links to each MangaUpdates ID: its own mapping and MangaDex's
 * cross-site links. Only series the catalogue holds are returned (their full record is needed).
 */
suspend fun CatalogDatabase.anilistForMangaUpdates(muIds: Set<Long>): Map<Long, List<SeriesRecord>> {
    if (muIds.isEmpty()) return emptyMap()
    val dao = catalog()
    val ids = muIds.toList()
    val pairs = dao.xrefsByMu(ids).mapNotNull { x -> x.muSeriesId?.let { it to x.anilistId } } +
        dao.mdLinksByMu(ids).mapNotNull { l -> l.muSeriesId?.let { mu -> l.anilistId?.let { mu to it } } }
    if (pairs.isEmpty()) return emptyMap()
    val records = dao.seriesByIds(pairs.map { it.second }.distinct())
        .associate { it.anilistId to catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
    return pairs.groupBy({ it.first }, { it.second }).mapValues { (_, al) -> al.distinct().mapNotNull { records[it] } }
        .filterValues { it.isNotEmpty() }
}

/** One line about what [upgradeMangaUpdatesOnly] did, or null when it did nothing. */
fun describeUpgrades(done: List<MuUpgrade>): String? = if (done.isEmpty()) null else
    "Now on AniList, so moved to its AniList entry (status, rating and chapters kept): " +
        done.joinToString(", ") { "\"${it.title}\"" + if (it.merged) " (combined with the copy already in your library)" else "" } + "."

/** Finds and upgrades MangaUpdates-only library series AniList now has (see [MuUpgrader]). */
suspend fun UserDatabase.upgradeMangaUpdatesOnly(catalog: CatalogDatabase): List<MuUpgrade> {
    val upgrader = MuUpgrader(this)
    val pending = upgrader.pendingMuIds()
    if (pending.isEmpty()) return emptyList()
    return upgrader.upgrade(catalog.anilistForMangaUpdates(pending))
}
