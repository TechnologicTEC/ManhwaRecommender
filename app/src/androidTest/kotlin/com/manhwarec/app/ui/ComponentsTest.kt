package com.manhwarec.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.catalog.SeriesTrend
import com.manhwarec.history.Day
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.rec.Recommendation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sin

/** The v2 building blocks: what they show, and that taps reach the right action. */
@RunWith(AndroidJUnit4::class)
class ComponentsTest {
    @get:Rule val rule = createComposeRule()

    private fun rec(title: String, reasons: List<String>) = Recommendation(
        series = CatalogSeries(
            SeriesRecord(anilistId = 1, titles = SeriesTitles(english = title), country = "KR", status = "RELEASING",
                startYear = 2021, genres = listOf("Action", "Fantasy")),
            stats = null, muSeriesId = null,
        ),
        score = 1.0, components = emptyMap(), reasons = reasons,
    )

    @Test fun chipShowsWhetherItIsChosen() {
        rule.setContent {
            AppTheme {
                var on by remember { mutableStateOf(false) }
                PillChip("Ongoing", selected = on, onClick = { on = !on })
            }
        }
        rule.onNodeWithText("Ongoing").assertIsNotSelected().performClick()
        rule.onNodeWithText("Ongoing").assertIsSelected()
    }

    @Test fun segmentedControlPicksOne() {
        var picked = -1
        rule.setContent {
            AppTheme {
                var sel by remember { mutableIntStateOf(0) }
                SegmentedPills(listOf("Has all of them", "Has any"), sel, onSelect = { sel = it; picked = it })
            }
        }
        rule.onNodeWithText("Has all of them").assertIsSelected()
        rule.onNodeWithText("Has any").performClick()
        assertEquals(1, picked)
        rule.onNodeWithText("Has any").assertIsSelected()
    }

    @Test fun heroShowsThePickWithItsReasonsAndActions() {
        var added = 0
        var hidden = 0
        var opened = 0
        rule.setContent {
            AppTheme {
                RecHeroCard(
                    rec("The Last Night Blade", listOf("Similar to Hollow Crown", "Readers of A -> B recommend it")),
                    onOpen = { opened++ }, onAdd = { added++ }, onNotInterested = { hidden++ },
                )
            }
        }
        rule.onNodeWithText("#1 PICK FOR YOU").assertIsDisplayed()
        rule.onNodeWithText("The Last Night Blade").assertIsDisplayed()
        rule.onNodeWithText("Action · Fantasy · 2021 · ongoing").assertIsDisplayed()
        rule.onNodeWithText("Readers of A → B recommend it").assertIsDisplayed()
        rule.onNodeWithText("Add to library").performClick()
        rule.onNodeWithContentDescription("Not interested").performClick()
        rule.onNodeWithText("The Last Night Blade").performClick()
        assertEquals(listOf(1, 1, 1), listOf(added, hidden, opened))
    }

    @Test fun tileMenuOffersAddAndNotInterested() {
        var added = 0
        var hidden = 0
        rule.setContent {
            AppTheme { RecTile(2, rec("Spring Petal Letters", listOf("Matches your taste: Romance")), {}, { added++ }, { hidden++ }) }
        }
        rule.onNodeWithText("#2").assertIsDisplayed()
        rule.onNodeWithText("Matches your taste: Romance").assertIsDisplayed()
        rule.onNodeWithContentDescription("More for Spring Petal Letters").performClick()
        rule.onNodeWithText("Not interested").performClick()
        rule.onNodeWithContentDescription("More for Spring Petal Letters").performClick()
        rule.onNodeWithText("Add to library").performClick()
        assertEquals(listOf(1, 1), listOf(added, hidden))
    }

    /** Draws the trend chart in both themes and saves the pictures (to look at), checking it renders at all. */
    @Test fun trendChartDraws() {
        val start = Day.of(2026, 9, 18)
        val values = (0 until 90).map { i -> if (i % 11 == 5) null else 116_000.0 + i * 60 + sin(i / 4.0) * 900 }
        val trend = SeriesTrend(SeriesTrend.POPULARITY, start, values)
        var dark by mutableStateOf(false)
        rule.setContent {
            AppTheme(dark = dark) {
                Box(Modifier.testTag("chart").background(MaterialTheme.colorScheme.surface).padding(16.dp)) { TrendChart(trend) }
            }
        }
        save("trend-light")
        dark = true
        save("trend-dark")
    }

    private fun save(name: String) {
        rule.waitForIdle()
        Thread.sleep(800) // the chart animates in
        val bitmap = rule.onNodeWithTag("chart").captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.externalCacheDir ?: return
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
