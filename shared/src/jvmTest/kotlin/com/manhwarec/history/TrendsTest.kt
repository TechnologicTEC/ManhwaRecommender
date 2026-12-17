package com.manhwarec.history

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DayTest {
    @Test fun matchesJavaTimeAcrossLeapYearsAndCenturies() {
        for (iso in listOf("1970-01-01", "2000-02-29", "1900-03-01", "2024-02-29", "2026-12-17", "2100-12-31", "1969-12-31")) {
            val d = LocalDate.parse(iso)
            assertEquals(d.toEpochDay().toInt(), Day.of(d.year, d.monthValue, d.dayOfMonth), iso)
            assertEquals(iso, Day.iso(d.toEpochDay().toInt()))
            assertEquals(d.toEpochDay().toInt(), Day.parse(iso))
        }
        for (n in -800..80_000 step 37) assertEquals(LocalDate.ofEpochDay(n.toLong()).toString(), Day.iso(n))
    }

    @Test fun todayIsUtc() {
        assertEquals(Day.parse("2026-12-17"), Day.today(LocalDate.parse("2026-12-17").toEpochDay() * 86_400_000L + 86_399_999L))
    }
}

class TrendsTest {
    private val today = Day.parse("2026-12-17")
    private fun r(daysAgo: Int, v: Double) = Reading(today - daysAgo, v)

    @Test fun exactWindow() {
        val c = assertNotNull(Trends.change(listOf(r(7, 1000.0), r(3, 1100.0), r(0, 1200.0)), today, 7))
        assertEquals(200.0, c.absolute, 1e-9)
        assertEquals(20.0, c.percent!!, 1e-9)
        assertEquals(7, c.spanDays)
    }

    @Test fun missingStartDayUsesNearestWithinSlackAndScales() {
        // Day 7 is missing; day 9 is the closest (day 4 is outside the ±2 slack).
        val c = assertNotNull(Trends.change(listOf(r(9, 900.0), r(4, 950.0), r(0, 990.0)), today, 7))
        assertEquals(9, c.spanDays)
        assertEquals(90.0 * 7 / 9, c.absolute, 1e-9)
        assertEquals(10.0 * 7 / 9, c.percent!!, 1e-9)
    }

    @Test fun tieOnDistancePrefersTheEarlierReading() {
        val c = assertNotNull(Trends.change(listOf(r(8, 100.0), r(6, 200.0), r(0, 300.0)), today, 7))
        assertEquals(8, c.spanDays)
    }

    @Test fun gapLargerThanSlackGivesNothing() {
        assertNull(Trends.change(listOf(r(12, 1.0), r(3, 2.0), r(0, 3.0)), today, 7))
    }

    @Test fun tooLittleHistoryGivesNothing() {
        assertNull(Trends.change(listOf(r(1, 1.0), r(0, 2.0)), today, 7))
        assertNull(Trends.change(listOf(r(7, 1.0), r(0, 2.0)), today, 30))
        assertNull(Trends.change(emptyList(), today, 7))
    }

    @Test fun staleEndReadingGivesNothing() {
        // MangaDex down for the last 3 days: no current reading, so no change is claimed.
        assertNull(Trends.change(listOf(r(10, 1.0), r(3, 2.0)), today, 7))
        // One or two missing days at the end are fine; the window ends at the last real reading.
        val c = assertNotNull(Trends.change(listOf(r(9, 100.0), r(2, 150.0)), today, 7))
        assertEquals(7, c.spanDays)
    }

    @Test fun readingsAfterTodayAreIgnored() {
        val c = assertNotNull(Trends.change(listOf(r(7, 100.0), r(0, 110.0), Reading(today + 1, 999.0)), today, 7))
        assertEquals(10.0, c.absolute, 1e-9)
    }

    @Test fun zeroStartHasNoPercent() {
        val c = assertNotNull(Trends.change(listOf(r(30, 0.0), r(0, 50.0)), today, 30))
        assertEquals(50.0, c.absolute, 1e-9)
        assertNull(c.percent)
    }

    @Test fun thirtyDayWindowHasWiderSlack() {
        val c = assertNotNull(Trends.change(listOf(r(36, 100.0), r(0, 136.0)), today, 30))
        assertEquals(36, c.spanDays)
        assertNull(Trends.change(listOf(r(38, 100.0), r(0, 136.0)), today, 30))
    }

    @Test fun dailySeriesHasNullsForMissingDays() {
        val s = Trends.dailySeries(listOf(r(4, 1.0), r(2, 3.0), r(0, 5.0), r(200, 9.0)), today, 5)
        assertEquals(listOf(1.0, null, 3.0, null, 5.0), s)
        assertEquals(90, Trends.dailySeries(emptyList(), today).size)
    }

    @Test fun trendRowStartsAtFirstReadingAndNeedsTwo() {
        assertNull(Derived.trendRow(1, "popularity", listOf(r(0, 5.0)), today))
        val row = assertNotNull(Derived.trendRow(1, "popularity", listOf(r(3, 10.0), r(0, 12.5)), today))
        assertEquals(Day.iso(today - 3), row.startDate)
        assertEquals("[10,null,null,12.5]", row.pointsJson)
        assertTrue(row.metric == "popularity")
    }
}
