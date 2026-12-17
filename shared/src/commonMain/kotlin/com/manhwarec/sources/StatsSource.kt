package com.manhwarec.sources

/** A catalogue series a stats source should look up. */
data class StatsTarget(val anilistId: Int, val muSeriesId: Long?, val mangadexUuid: String?)

/** Numbers one source contributes; every field is optional. */
data class SourceStats(
    val muBayesian: Double? = null,
    val muVotes: Int? = null,
    val muRankWeek: Int? = null,
    val muRankMonth: Int? = null,
    val muRankYear: Int? = null,
    val muOldRankWeek: Int? = null,
    val muOldRankMonth: Int? = null,
    val muOldRankYear: Int? = null,
    val muListReading: Int? = null,
    val mdFollows: Int? = null,
    val mdBayesian: Double? = null,
    /** Latest chapter number MangaUpdates has seen released. */
    val muLatestChapter: Int? = null,
    /** Extra titles the source knows the series by. */
    val altTitles: List<String> = emptyList(),
) {
    fun merge(o: SourceStats) = SourceStats(
        muBayesian ?: o.muBayesian, muVotes ?: o.muVotes, muRankWeek ?: o.muRankWeek, muRankMonth ?: o.muRankMonth,
        muRankYear ?: o.muRankYear, muOldRankWeek ?: o.muOldRankWeek, muOldRankMonth ?: o.muOldRankMonth,
        muOldRankYear ?: o.muOldRankYear, muListReading ?: o.muListReading, mdFollows ?: o.mdFollows,
        mdBayesian ?: o.mdBayesian, muLatestChapter ?: o.muLatestChapter, (altTitles + o.altTitles).distinct(),
    )
}

/**
 * A source that gave up partway (for example, it stopped answering halfway through the night).
 * [partial] holds the numbers it did fetch; they are real readings, so they are still used.
 */
class SourceFailedException(message: String, val partial: Map<Int, SourceStats>, cause: Throwable? = null) : Exception(message, cause)

/**
 * Every source of series numbers implements this, including any future scraper. The catalogue
 * builder treats each as optional: if one throws, it is marked unhealthy and the rest carry on.
 */
interface StatsSource {
    val id: String
    suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit = { _, _ -> }): Map<Int, SourceStats>
}
