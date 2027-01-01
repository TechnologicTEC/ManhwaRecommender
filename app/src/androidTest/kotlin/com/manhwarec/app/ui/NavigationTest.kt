package com.manhwarec.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manhwarec.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v2 navigation: four tabs, and Import reached from the empty Library and from Settings. Runs on the
 * debug build (its own app id), whose library is empty.
 */
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private fun tab(label: String) = rule.onNode(isTab and hasText(label))

    @Test fun fourTabsAndNoImportTab() {
        rule.onAllNodes(isTab).assertCountEquals(4)
        listOf("For You", "Genres", "Library", "Settings").forEach { tab(it).assertExists() }
        rule.onAllNodes(isTab and hasText("Import")).assertCountEquals(0)
        tab("For You").assertIsSelected()
    }

    /** The app opens on manhwa, and the "first came out" years belong to Genres only. */
    @Test fun forYouOpensOnManhwaAndHasNoYearFilter() {
        rule.onNodeWithText("Manhwa").assertIsSelected()
        rule.onNodeWithText("Manga").assertIsNotSelected()
        rule.onAllNodesWithText("First came out").assertCountEquals(0)
        rule.onAllNodesWithText("From: Any").assertCountEquals(0)
    }

    @Test fun emptyLibraryOpensImport() {
        tab("Library").performClick()
        rule.onNodeWithText("Your library is empty").assertExists()
        rule.onNodeWithText("Import MangaFire CSV").performClick()
        rule.onNodeWithText("Choose CSV file").assertExists()
        rule.onAllNodes(isTab).assertCountEquals(0) // a pushed screen: no tab bar
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Your library is empty").assertExists()
        tab("Library").assertIsSelected()
    }

    @Test fun settingsOpensImportAndItsSections() {
        tab("Settings").performClick()
        rule.onNodeWithText("Import from MangaFire").performClick()
        rule.onNodeWithText("Choose CSV file").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Recommender weights").performClick()
        rule.onNodeWithText("Which weights recommendations use").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Not interested").performClick()
        rule.onAllNodesWithText("Not interested").assertCountEquals(1) // the page title
        rule.onNodeWithContentDescription("Back").performClick()
        tab("Settings").assertIsSelected()
    }

    @Test fun settingsOpensSortDroppedAndOnHold() {
        tab("Settings").performClick()
        rule.onNodeWithText("Sort dropped & on-hold").performClick()
        rule.onNodeWithText("Dropped & on-hold").assertExists()
        rule.onNodeWithText("Nothing to sort").assertExists() // the debug build's library is empty
        rule.onAllNodes(isTab).assertCountEquals(0)
        rule.onNodeWithContentDescription("Back").performClick()
        tab("Settings").assertIsSelected()
    }
}
