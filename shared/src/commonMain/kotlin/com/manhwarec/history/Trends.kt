package com.manhwarec.history

import kotlin.math.abs

/** One real reading of a number on a day. */
data class Reading(val day: Int, val value: Double)

/**
 * How much a number moved over a window, scaled to exactly [windowDays] when the readings at
 * hand are a little further apart or closer together (missing days).
 */
data class Change(val absolute: Double, val percent: Double?, val spanDays: Int)

object Trends {
    /** How far the starting reading may sit from the ideal day, per window length. */
    fun defaultSlack(windowDays: Int): Int = if (windowDays <= 7) 2 else 7

    /**
     * Change over [windowDays] ending at the latest reading on or before [today].
     *
     * - The end reading must be at most [maxEndAgeDays] old, otherwise the number is stale: null.
     * - The start reading is the one closest to (end − window), within ±[slack] days; on a tie the
     *   earlier one wins. No reading there (a gap in history, or too little history): null.
     * - The result is scaled to the window, so a 9-day span is reported as a 7-day change.
     * - Percent is null when the start value is 0 or below.
     */
    fun change(
        readings: List<Reading>,
        today: Int,
        windowDays: Int,
        slack: Int = defaultSlack(windowDays),
        maxEndAgeDays: Int = 2,
    ): Change? {
        val sorted = readings.filter { it.day <= today }.sortedBy { it.day }
        val end = sorted.lastOrNull() ?: return null
        if (today - end.day > maxEndAgeDays) return null
        val target = end.day - windowDays
        val start = sorted.filter { it.day < end.day && abs(it.day - target) <= slack }
            .minWithOrNull(compareBy<Reading> { abs(it.day - target) }.thenBy { it.day }) ?: return null
        val span = end.day - start.day
        val scale = windowDays.toDouble() / span
        val absolute = (end.value - start.value) * scale
        val percent = if (start.value > 0) (end.value / start.value - 1.0) * 100.0 * scale else null
        return Change(absolute, percent, span)
    }

    /**
     * The last [days] daily values ending at [today], oldest first; days without a real reading
     * are null so a chart can show the gap instead of inventing a value.
     */
    fun dailySeries(readings: List<Reading>, today: Int, days: Int = 90): List<Double?> {
        val first = today - days + 1
        val byDay = readings.filter { it.day in first..today }.associate { it.day to it.value }
        return (first..today).map { byDay[it] }
    }
}
