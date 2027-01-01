package com.manhwarec.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manhwarec.model.SeriesKind
import com.manhwarec.rec.RecResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Manhwa | Manga switch, and By Genre's "first came out" years: what they show and what a tap does. */
@RunWith(AndroidJUnit4::class)
class KindAndYearsTest {
    @get:Rule val rule = createComposeRule()

    // --- Manhwa | Manga ---

    @Test fun kindSwitchStartsOnManhwaAndPicksManga() {
        val picked = mutableListOf<SeriesKind>()
        rule.setContent {
            AppTheme {
                var kind by remember { mutableStateOf(SeriesKind.MANHWA) }
                KindSwitch(kind, onSelect = { kind = it; picked += it })
            }
        }
        rule.onNodeWithText("Manhwa").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("Manga").assertIsDisplayed().assertIsNotSelected()
        rule.onNodeWithText("Manga").performClick()
        assertEquals(listOf(SeriesKind.MANGA), picked)
        rule.onNodeWithText("Manga").assertIsSelected()
        rule.onNodeWithText("Manhwa").assertIsNotSelected()
    }

    @Test fun kindSwitchPicksManhwaBack() {
        val picked = mutableListOf<SeriesKind>()
        rule.setContent { AppTheme { KindSwitch(SeriesKind.MANGA, onSelect = { picked += it }) } }
        rule.onNodeWithText("Manga").assertIsSelected()
        rule.onNodeWithText("Manhwa").performClick()
        assertEquals(listOf(SeriesKind.MANHWA), picked)
    }

    // --- the count line above the By Genre list ---

    @Test fun countLineNamesGenresAndYears() {
        assertEquals("Top 20 of 340 with Action and Fantasy", genreCountLine(20, 340, linkedSetOf("Action", "Fantasy"), true, null, null))
        assertEquals("Top 20 of 340 with Action or Fantasy", genreCountLine(20, 340, linkedSetOf("Action", "Fantasy"), false, null, null))
        assertEquals("Top 12 of 12 with Action", genreCountLine(12, 12, setOf("Action"), true, null, null))
        assertEquals("Top 20 of 340 with Action and Fantasy, from 2019–2023", genreCountLine(20, 340, linkedSetOf("Action", "Fantasy"), true, 2019, 2023))
        assertEquals("Top 20 of 340 with Action, from 2020", genreCountLine(20, 340, setOf("Action"), true, 2020, 2020))
        assertEquals("Top 20 of 340 with Action, since 2020", genreCountLine(20, 340, setOf("Action"), true, 2020, null))
        assertEquals("Top 20 of 340 with Action, up to 2015", genreCountLine(20, 340, setOf("Action"), true, null, 2015))
    }

    @Test fun countLineWithYearsOnly() {
        // The pool is written the phone's way ("1,204" in English).
        assertEquals("Top 20 of ${thousands(1204)} since 2020", genreCountLine(20, 1204, emptySet(), true, 2020, null))
        assertEquals("Top 20 of 340 up to 2015", genreCountLine(20, 340, emptySet(), true, null, 2015))
        assertEquals("Top 20 of 340 from 2019–2023", genreCountLine(20, 340, emptySet(), false, 2019, 2023))
    }

    // --- keeping From and To in order ---

    @Test fun pickingOneEndPastTheOtherMovesTheOther() {
        // From later than To: To comes along.
        assertEquals(2022 to 2022, yearsAfterPick(2022, 2019, changedFrom = true))
        // To earlier than From: From comes along.
        assertEquals(2015 to 2015, yearsAfterPick(2020, 2015, changedFrom = false))
    }

    @Test fun aRangeInOrderAndOpenEndsAreLeftAlone() {
        assertEquals(2019 to 2023, yearsAfterPick(2019, 2023, changedFrom = true))
        assertEquals(2019 to 2023, yearsAfterPick(2019, 2023, changedFrom = false))
        assertEquals(2020 to 2020, yearsAfterPick(2020, 2020, changedFrom = true))
        assertEquals(2022 to null, yearsAfterPick(2022, null, changedFrom = true))
        assertEquals(null to 2015, yearsAfterPick(null, 2015, changedFrom = false))
        assertEquals(null to null, yearsAfterPick(null, null, changedFrom = true))
    }

    // --- "left out" note ---

    @Test fun leftOutNoteSaysWhatWasSkippedAndWhy() {
        assertEquals("", RecResult(emptyList(), 100, 0).leftOutNote())
        assertEquals(" (3 left out: chapter count unknown)", RecResult(emptyList(), 100, 3).leftOutNote())
        assertEquals(" (12 left out: year unknown)", RecResult(emptyList(), 100, 0, skippedUnknownYear = 12).leftOutNote())
        assertEquals(
            " (3 left out: chapter count unknown; 12 left out: year unknown)",
            RecResult(emptyList(), 100, 3, skippedUnknownYear = 12).leftOutNote(),
        )
    }

    // --- the year pickers ---

    @Test fun yearRowStartsOpenAtBothEnds() {
        rule.setContent { AppTheme { YearRow(null, null, 2018..2021) { _, _ -> } } }
        rule.onNodeWithText("First came out").assertIsDisplayed()
        rule.onNodeWithText("From: Any").assertIsDisplayed().assertIsNotSelected()
        rule.onNodeWithText("To: Any").assertIsDisplayed().assertIsNotSelected()
        // Nothing to clear yet.
        rule.onAllNodesWithText("Any year").assertCountEquals(0)
    }

    @Test fun aChosenYearShowsOnItsChipAndAnyYearClearsBoth() {
        val changes = mutableListOf<Pair<Int?, Int?>>()
        rule.setContent { AppTheme { YearRow(2020, null, 2018..2021) { from, to -> changes += from to to } } }
        rule.onNodeWithText("From: 2020").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("To: Any").assertIsNotSelected()
        rule.onNodeWithText("Any year").performClick()
        assertEquals(listOf<Pair<Int?, Int?>>(null to null), changes)
    }

    @Test fun pickingAYearFromTheMenuReportsIt() {
        val changes = mutableListOf<Pair<Int?, Int?>>()
        rule.setContent { AppTheme { YearRow(null, null, 2018..2021) { from, to -> changes += from to to } } }
        rule.onNodeWithText("From: Any").performClick()
        // Every year of the catalogue's range is offered, plus "Any".
        listOf("Any", "2021", "2020", "2019", "2018").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("2020").performClick()
        rule.onNodeWithText("To: Any").performClick()
        rule.onNodeWithText("2019").performClick()
        assertEquals(listOf<Pair<Int?, Int?>>(2020 to null, null to 2019), changes)
    }

    @Test fun pickingFromLaterThanToMovesTo() {
        val changes = mutableListOf<Pair<Int?, Int?>>()
        rule.setContent { AppTheme { YearRow(null, 2019, 2018..2021) { from, to -> changes += from to to } } }
        rule.onNodeWithText("To: 2019").assertIsSelected()
        rule.onNodeWithText("From: Any").performClick()
        rule.onNodeWithText("2021").performClick()
        assertEquals(listOf<Pair<Int?, Int?>>(2021 to 2021), changes)
    }

    @Test fun anyInTheMenuOpensThatEndOnly() {
        val changes = mutableListOf<Pair<Int?, Int?>>()
        rule.setContent { AppTheme { YearRow(2019, 2021, 2018..2021) { from, to -> changes += from to to } } }
        rule.onNodeWithText("From: 2019").performClick()
        rule.onNodeWithText("Any").performClick()
        assertEquals(listOf<Pair<Int?, Int?>>(null to 2021), changes)
    }

    @Test fun aSavedYearOutsideTheCatalogueIsStillOffered() {
        rule.setContent { AppTheme { YearRow(1999, null, 2018..2019) { _, _ -> } } }
        rule.onNodeWithText("From: 1999").performClick()
        listOf("2019", "2018", "1999").forEach { rule.onNodeWithText(it).assertExists() }
    }
}
