package com.manhwarec.matching

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TitleIndexSearchTest {
    private val index = TitleIndex(mapOf(
        "al:1" to listOf("Tower of God", "Sinui Tap", "신의 탑"),
        "al:2" to listOf("Omniscient Reader", "Jeonjijeok Dokja Sijeom"),
        "al:3" to listOf("The Tower Defense"),
        "al:4" to listOf("Your Ryan", "Dangsinui Ryan"),
    ))

    @Test fun findsByAnyAliasAndShortestFirst() {
        assertEquals(listOf("al:1", "al:3"), index.search("tower"))
        assertEquals(listOf("al:4", "al:1"), index.search("sinui"))
        assertEquals(listOf("al:1"), index.search("신의"))
    }

    @Test fun forgivesTypos() {
        assertEquals(listOf("al:2"), index.search("omniscient readr"))
        assertEquals(listOf("al:2"), index.search("omniscent reader"))
    }

    @Test fun nothingForNonsense() {
        assertTrue(index.search("zzqx").isEmpty())
        assertTrue(index.search("  ").isEmpty())
    }

    @Test fun respectsTheLimit() = assertEquals(1, index.search("tower", limit = 1).size)

    @Test fun tiesListTheFavouredSeriesFirstWithoutChangingAnythingElse() {
        val entries = linkedMapOf(
            "al:10" to listOf("Blade of Dawn"),   // manga, listed first in the catalogue
            "al:11" to listOf("Blade of Dusk"),   // manhwa, same length
            "al:12" to listOf("Blade"),           // manga, shorter: still first
        )
        assertEquals(listOf("al:12", "al:10", "al:11"), TitleIndex(entries).search("blade"))
        assertEquals(listOf("al:12", "al:11", "al:10"), TitleIndex(entries, first = setOf("al:11")).search("blade"))
        val twins = linkedMapOf("al:20" to listOf("Twin Blade"), "al:21" to listOf("Twin Blade"))
        assertEquals(listOf("al:21", "al:20"), TitleIndex(twins, first = setOf("al:21")).candidates(listOf("Twin Blade")).map { it.key })
        assertEquals(listOf("al:20", "al:21"), TitleIndex(twins).candidates(listOf("Twin Blade")).map { it.key })
    }
}
