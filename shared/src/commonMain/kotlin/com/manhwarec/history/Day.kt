package com.manhwarec.history

import com.manhwarec.currentTimeMillis

/**
 * Calendar days as plain numbers (days since 1970-01-01, UTC), so history maths is simple
 * subtraction. Stored in the databases as ISO text ("2026-12-17") so the files stay readable.
 */
object Day {
    private const val MS_PER_DAY = 86_400_000L

    fun today(nowMs: Long = currentTimeMillis()): Int = nowMs.floorDiv(MS_PER_DAY).toInt()

    /** Days since 1970-01-01 for a calendar date (proleptic Gregorian). */
    fun of(year: Int, month: Int, day: Int): Int {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    fun iso(day: Int): String {
        val z = day + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }

    fun parse(iso: String): Int {
        val parts = iso.trim().split('-')
        require(parts.size == 3) { "Not a date: $iso" }
        return of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
    }
}
