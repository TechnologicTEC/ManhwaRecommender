package com.manhwarec.rec

import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord

/** A library series as the recommender sees it. */
data class LibraryItem(
    val seriesKey: String,
    val anilistId: Int?,
    val title: String,
    val status: LibraryStatus,
    val rating: Int?,
    val chaptersRead: Int,
    val record: SeriesRecord?,
)

/**
 * How strongly a library series pulls recommendations towards (+) or away from (−) similar series.
 * Your rating, when given, dominates. Without one, the status decides. A Completed series counts in
 * full whatever its chapter count; a low or zero chapter count never means anything.
 */
fun libraryWeight(item: LibraryItem, cfg: RecConfig = RecConfig()): Double {
    val base = cfg.statusWeights[item.status] ?: DEFAULT_STATUS_WEIGHTS[item.status] ?: 0.0
    if (item.rating != null) {
        val fromRating = (item.rating.coerceIn(1, 10) - 5.5) / 4.5 * cfg.ratingScale
        val nudge = when {
            base > 0 -> cfg.ratingStatusNudge
            base < 0 -> -cfg.ratingStatusNudge
            else -> 0.0
        }
        return fromRating + nudge
    }
    // Only Dropped: a Tried series was by definition only sampled, so how far you got says nothing.
    if (item.status == LibraryStatus.DROPPED) {
        val total = item.record?.chapters
        if (item.chaptersRead > 0 && total != null && total > 0) {
            // Reading far before dropping softens the negative a little; it can never flip it.
            val depth = (item.chaptersRead.toDouble() / total).coerceIn(0.0, 1.0)
            return base + cfg.dropDepthMax * depth
        }
    }
    return base
}

fun LibraryStatus.reasonLabel(rating: Int?): String = when {
    rating != null -> "rated $rating"
    this == LibraryStatus.COMPLETED -> "finished"
    this == LibraryStatus.READING -> "reading"
    this == LibraryStatus.ON_HOLD -> "on hold"
    this == LibraryStatus.TRIED -> "tried"
    this == LibraryStatus.DROPPED -> "dropped"
    else -> "plan to read"
}
