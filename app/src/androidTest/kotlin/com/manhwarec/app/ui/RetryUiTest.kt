package com.manhwarec.app.ui

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.rec.RetryPick
import com.manhwarec.rec.RetryResult
import com.manhwarec.rec.RetrySignal
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Worth another try card and its For You section. */
@RunWith(AndroidJUnit4::class)
class RetryUiTest {
    @get:Rule val rule = createComposeRule()

    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun pick(id: Int, title: String) = RetryPick(
        series = CatalogSeries(
            SeriesRecord(anilistId = id, titles = SeriesTitles(english = title), country = "KR", status = "RELEASING", startYear = 2021),
            stats = null, muSeriesId = null,
        ),
        seriesKey = "al:$id", score = 1.0, triedAt = now - 125 * day, signals = setOf(RetrySignal.RATED), changed = true,
        reasons = listOf("Now rated 8.7 on MangaUpdates (was 8.2)", "42 new chapters since you tried it"),
    )

    @Test fun retryCardShowsReasonsAndActions() {
        rule.setContent { AppTheme { RetryCard(pick(1, "Lookism"), now, {}, {}, {}, {}) } }
        rule.onNodeWithText("Lookism").assertIsDisplayed()
        rule.onNodeWithText("Tried 4 months ago").assertIsDisplayed()
        rule.onNodeWithText("Now rated 8.7 on MangaUpdates (was 8.2)").assertIsDisplayed()
        rule.onNodeWithText("42 new chapters since you tried it").assertIsDisplayed()
        rule.onNodeWithText("Start reading again").assertIsDisplayed()
        rule.onNodeWithText("Not now").assertIsDisplayed()
    }

    @Test fun actionsReachTheirCallbacks() {
        val calls = mutableListOf<String>()
        rule.setContent {
            AppTheme { RetryCard(pick(1, "Lookism"), now, { calls += "open" }, { calls += "read" }, { calls += "later" }, { calls += "never" }) }
        }
        rule.onNodeWithText("Start reading again").performClick()
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithContentDescription("More for Lookism").performClick()
        rule.onNodeWithText("Don't suggest again").performClick()
        rule.onNodeWithText("Lookism").performClick()
        assertEquals(listOf("read", "later", "never", "open"), calls)
    }

    @Test fun sectionHiddenWhenEmpty() {
        rule.setContent {
            AppTheme {
                LazyVerticalGrid(GridCells.Fixed(2)) {
                    retrySection(RetryResult(emptyList(), triedInCatalogue = 3, coolingOff = 1), now, onSeeAll = {}, onOpen = {}, onRead = {}, onLater = {}, onNever = {})
                }
            }
        }
        rule.onNodeWithText("Worth another try").assertDoesNotExist()
    }

    @Test fun sectionShowsThreeAndSeeAll() {
        var seeAll = 0
        rule.setContent {
            AppTheme {
                LazyVerticalGrid(GridCells.Fixed(2)) {
                    retrySection(RetryResult((1..5).map { pick(it, "Series $it") }, 5, 0), now, onSeeAll = { seeAll++ }, onOpen = {}, onRead = {}, onLater = {}, onNever = {})
                }
            }
        }
        rule.onNodeWithText("Worth another try").assertIsDisplayed()
        rule.onNodeWithText("Series 1").assertIsDisplayed()
        rule.onNodeWithText("Series 4").assertDoesNotExist()
        rule.onNodeWithText("See all (5)").performClick()
        assertEquals(1, seeAll)
    }
}
