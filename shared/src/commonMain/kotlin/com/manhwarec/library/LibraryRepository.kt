package com.manhwarec.library

import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.catalogJson
import com.manhwarec.db.UserDatabase
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import com.manhwarec.model.SeriesRecord
import com.manhwarec.rec.LibraryItem

/** Library entries joined with their AniList metadata (from the library's cache, else the catalogue). */
suspend fun UserDatabase.libraryItems(catalog: LoadedCatalog?): List<LibraryItem> {
    val lib = library()
    val meta = lib.allMeta().associate { it.seriesKey to catalogJson.decodeFromString(SeriesRecord.serializer(), it.recordJson) }
    val display = lib.allTitles().filter { it.isDisplay }.associate { it.seriesKey to it.title }
    return lib.all().map { e ->
        val record = meta[e.seriesKey] ?: e.anilistId?.let { catalog?.series?.get(it)?.record }
        LibraryItem(
            seriesKey = e.seriesKey,
            anilistId = e.anilistId,
            title = record?.displayTitle ?: display[e.seriesKey] ?: e.seriesKey,
            status = LibraryStatus.valueOf(e.status),
            rating = e.rating,
            chaptersRead = e.chaptersRead,
            record = record,
        )
    }
}

/** Series never to recommend besides the library itself: ones you removed or marked "not interested". */
suspend fun UserDatabase.excludedAnilistIds(): Set<Int> {
    val lib = library()
    val removed = lib.tombstones().mapNotNull { SeriesKey.anilistIdOf(it.seriesKey) }
    val notInterested = lib.feedback().filter { it.kind == FeedbackKind.NOT_INTERESTED.name }.mapNotNull { SeriesKey.anilistIdOf(it.seriesKey) }
    return (removed + notInterested).toSet()
}
