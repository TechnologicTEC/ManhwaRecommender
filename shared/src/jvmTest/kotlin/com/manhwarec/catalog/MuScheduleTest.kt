package com.manhwarec.catalog

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MuScheduleTest {
    private val today = 20_000
    private fun c(id: Int, pop: Int = 10, status: String? = "FINISHED", start: Int? = null, seen: Int? = today - 1) =
        MuCandidate(id, pop, status, start, seen)

    @Test fun ongoingNewAndPopularAreDaily() {
        val cands = listOf(
            c(1, status = "RELEASING"),
            c(2, start = today - 30),
            c(3, start = today - 200),
            c(4, pop = 9_999),
            c(5),
        )
        val plan = MuSchedule.plan(cands, today, MuScheduleOptions(topN = 1, rotationDays = 1000))
        assertEquals(listOf(4, 1, 2), plan.daily)
        assertTrue(3 !in plan.all && 5 !in plan.all)
    }

    @Test fun neverFetchedSeriesGoFirstTime() {
        val plan = MuSchedule.plan(listOf(c(10, seen = null), c(11)), today, MuScheduleOptions(topN = 0, rotationDays = 1000))
        assertEquals(listOf(10), plan.firstTime)
        assertEquals(listOf(10), plan.all)
    }

    @Test fun restRotatesSoEverySeriesIsFetchedOnceAWeek() {
        val cands = (1..700).map { c(it) }
        val counts = HashMap<Int, Int>()
        for (day in today until today + 7) {
            val plan = MuSchedule.plan(cands.map { it.copy(lastObservedDay = day - 1) }, day, MuScheduleOptions(topN = 0))
            assertTrue(plan.daily.isEmpty() && plan.firstTime.isEmpty() && plan.overdue.isEmpty())
            assertTrue(plan.rotation.size in 99..101, "day ${day - today}: ${plan.rotation.size}")
            plan.rotation.forEach { counts.merge(it, 1, Int::plus) }
        }
        assertEquals(700, counts.size)
        assertTrue(counts.values.all { it == 1 })
    }

    @Test fun missedRotationIsOverdue() {
        // Not in today's rotation bucket, but last seen 9 days ago (MangaUpdates was down on its day).
        val id = (1..7).first { it.mod(7) != today.mod(7) }
        val plan = MuSchedule.plan(listOf(c(id, seen = today - 9), c(id + 7, seen = today - 3)), today, MuScheduleOptions(topN = 0))
        assertEquals(listOf(id), plan.overdue)
    }

    @Test fun capDropsLowestPriorityFirst() {
        val cands = listOf(c(1, status = "RELEASING"), c(2, status = "RELEASING"), c(3, seen = null), c(4, seen = null))
        val plan = MuSchedule.plan(cands, today, MuScheduleOptions(topN = 0, rotationDays = 1000, maxPerRun = 3))
        assertEquals(listOf(1, 2), plan.daily)
        assertEquals(1, plan.firstTime.size)
        assertEquals(1, plan.dropped)
    }

    @Test fun aSmallerBudgetLeavesTheRestForLater() {
        val cands = (1..5).map { c(it, status = "RELEASING") }
        val plan = MuSchedule.plan(cands, today, MuScheduleOptions(topN = 0), budget = 2)
        assertEquals(2, plan.all.size)
        assertEquals(3, plan.dropped)
        // Nothing left at all (manhwa used the whole night): an empty plan, not an error.
        assertTrue(MuSchedule.plan(cands, today, MuScheduleOptions(topN = 0), budget = -4).all.isEmpty())
    }
}
