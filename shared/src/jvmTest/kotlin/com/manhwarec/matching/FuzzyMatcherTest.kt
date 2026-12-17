package com.manhwarec.matching

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FuzzyMatcherTest {
    @Test fun leadingTheAndApostrophes() {
        assertEquals(1.0, titleSimilarity("The Novel's Extra", "Novel's Extra"))
        assertEquals(1.0, titleSimilarity("The Novel’s Extra", "novels extra"))
    }

    @Test fun yearSuffixIgnored() {
        assertEquals(1.0, titleSimilarity("Reverend Insanity (2025)", "Reverend Insanity"))
    }

    @Test fun subsetIsNeverAutoAccepted() {
        assertTrue(titleSimilarity("Solo Leveling", "Solo Leveling: Ragnarok") <= 0.9)
        val r = bestMatch(listOf("Solo Leveling"), listOf(MatchCandidate("al:2", listOf("Solo Leveling: Ragnarok"))))
        assertFalse(r.confident)
    }

    @Test fun tieIsNotConfident() {
        val r = bestMatch(
            listOf("The Reaper"),
            listOf(MatchCandidate("al:1", listOf("The Reaper")), MatchCandidate("al:2", listOf("Reaper"))),
        )
        assertEquals(1.0, r.score)
        assertFalse(r.confident)
    }

    @Test fun uniqueExactMatchIsConfident() {
        val r = bestMatch(
            listOf("Paranoid Mage"),
            listOf(MatchCandidate("al:1", listOf("Paranoid Mage", "Pyeonjipjeok Mabeopsa")), MatchCandidate("al:2", listOf("Paranoid"))),
        )
        assertEquals("al:1", r.best?.key)
        assertTrue(r.confident)
    }

    @Test fun unrelatedTitlesScoreLow() {
        assertTrue(titleSimilarity("Eleceed", "A Business Proposal") < 0.5)
    }
}
