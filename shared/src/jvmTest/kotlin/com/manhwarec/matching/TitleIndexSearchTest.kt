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
}
