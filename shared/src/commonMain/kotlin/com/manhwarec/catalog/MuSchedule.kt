package com.manhwarec.catalog

/** A catalogue series that has a MangaUpdates ID, with what the schedule needs to know about it. */
data class MuCandidate(
    val anilistId: Int,
    val popularity: Int,
    /** AniList status, e.g. RELEASING or FINISHED. */
    val status: String?,
    /** Start date as a day number, if AniList knows the month. */
    val startDay: Int?,
    /** Day MangaUpdates numbers were last really fetched (null: never). */
    val lastObservedDay: Int?,
)

data class MuScheduleOptions(
    /** The most popular N series are always refreshed daily. */
    val topN: Int = 600,
    /** Series that started this recently are refreshed daily. */
    val newDays: Int = 90,
    /** Everything else is refreshed once in this many days. */
    val rotationDays: Int = 7,
    /** Safety cap on requests per run (~1 per second). Lowest-priority lookups are dropped first. */
    val maxPerRun: Int = 6000,
)

/** Which series get a MangaUpdates lookup today, by tier (in priority order). */
data class MuPlan(
    /** Ongoing, new, or among the most popular. */
    val daily: List<Int>,
    /** Never fetched before (new to the catalogue or newly linked). */
    val firstTime: List<Int>,
    /** Today's share of the weekly rotation. */
    val rotation: List<Int>,
    /** Missed their rotation day (e.g. MangaUpdates was down). */
    val overdue: List<Int>,
    /** Left out because of [MuScheduleOptions.maxPerRun]. */
    val dropped: Int,
) {
    val all: List<Int> get() = daily + firstTime + rotation + overdue
}

/**
 * MangaUpdates is one request per series at ~1 per second, so not everything is fetched every
 * night: series whose numbers move (ongoing, new, popular) daily, the rest once a week, spread
 * evenly by ID so each night does about the same amount of work.
 */
object MuSchedule {
    /**
     * [budget] is how many requests this plan may use (default: the whole [MuScheduleOptions.maxPerRun]).
     * The nightly job plans manhwa first and gives manga what's left.
     */
    fun plan(
        candidates: List<MuCandidate>, today: Int, opts: MuScheduleOptions = MuScheduleOptions(), budget: Int = opts.maxPerRun,
    ): MuPlan {
        val byPop = candidates.sortedWith(compareByDescending<MuCandidate> { it.popularity }.thenBy { it.anilistId })
        val top = byPop.take(opts.topN).map { it.anilistId }.toSet()
        val taken = HashSet<Int>()

        fun isDaily(c: MuCandidate) = c.status == "RELEASING" || c.anilistId in top ||
            (c.startDay != null && today - c.startDay in 0..opts.newDays)

        val daily = byPop.filter(::isDaily).map { it.anilistId }.also { taken += it }
        val firstTime = byPop.filter { it.anilistId !in taken && it.lastObservedDay == null }.map { it.anilistId }.also { taken += it }
        val rotation = byPop.filter { it.anilistId !in taken && it.anilistId.mod(opts.rotationDays) == today.mod(opts.rotationDays) }
            .map { it.anilistId }.also { taken += it }
        val overdue = candidates.filter { it.anilistId !in taken && it.lastObservedDay != null && today - it.lastObservedDay > opts.rotationDays }
            .sortedBy { it.lastObservedDay }.map { it.anilistId }

        var left = budget
        fun cap(ids: List<Int>): List<Int> = ids.take(left.coerceAtLeast(0)).also { left -= it.size }
        val total = daily.size + firstTime.size + rotation.size + overdue.size
        val plan = MuPlan(cap(daily), cap(firstTime), cap(rotation), cap(overdue), 0)
        return plan.copy(dropped = total - plan.all.size)
    }
}
