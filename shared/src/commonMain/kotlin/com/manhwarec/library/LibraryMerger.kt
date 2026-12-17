package com.manhwarec.library

import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.model.LibraryStatus

sealed interface MergeOutcome {
    data class Added(val entry: LibraryEntryEntity) : MergeOutcome
    data class Raised(val from: Int, val to: Int, val entry: LibraryEntryEntity) : MergeOutcome
    data object Unchanged : MergeOutcome
    data object SkippedRemoved : MergeOutcome
}

/**
 * Re-import rules. After the first import the library is the master copy:
 * new series are added; chapters read may only go up; status, rating and everything else you
 * set in the app are never touched; a series you removed is never added back.
 */
object LibraryMerger {
    fun merge(
        existing: LibraryEntryEntity?,
        tombstoned: Boolean,
        seriesKey: String,
        anilistId: Int?,
        muSeriesId: Long?,
        status: LibraryStatus,
        chapters: Int,
        now: Long,
    ): MergeOutcome {
        if (existing == null) {
            if (tombstoned) return MergeOutcome.SkippedRemoved
            return MergeOutcome.Added(
                LibraryEntryEntity(
                    seriesKey = seriesKey, anilistId = anilistId, muSeriesId = muSeriesId, status = status.name,
                    chaptersRead = chapters.coerceAtLeast(0), rating = null, statusSource = SOURCE_IMPORT,
                    chaptersSource = SOURCE_IMPORT, addedAt = now, updatedAt = now,
                )
            )
        }
        if (chapters > existing.chaptersRead) {
            return MergeOutcome.Raised(
                existing.chaptersRead, chapters,
                existing.copy(chaptersRead = chapters, chaptersSource = SOURCE_IMPORT, updatedAt = now),
            )
        }
        return MergeOutcome.Unchanged
    }

    const val SOURCE_IMPORT = "import"
    const val SOURCE_USER = "user"
}
