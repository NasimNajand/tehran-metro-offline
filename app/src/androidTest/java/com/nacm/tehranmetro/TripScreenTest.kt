package com.nacm.tehranmetro

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class TripScreenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitForRoutes() {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("RECOMMENDED").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun searchStationThenPlanAndInspectStops() {
        waitForRoutes()
        compose.onNodeWithContentDescription("Origin, Abdol Abad").performScrollTo().performClick()
        compose.onNodeWithText("Search English or فارسی").performTextInput("Tajrish")
        compose.onNodeWithContentDescription("Select Tajrish").performClick()
        compose.onNodeWithText("Find route").performScrollTo().performClick()
        waitForRoutes()
        compose.onNodeWithText("Your journey").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Show stops +").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Hide stops −").assertIsDisplayed()
    }

    @Test
    fun prioritiesAndSwapInvalidateOldResults() {
        waitForRoutes()
        compose.onNodeWithText("Fewest Transfers").performScrollTo().performClick()
        compose.onAllNodesWithText("RECOMMENDED").assertCountEquals(0)
        compose.onNodeWithContentDescription("Swap origin and destination").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Origin, Ali Abad").assertExists()
        compose.onNodeWithText("Find route").performScrollTo().performClick()
        waitForRoutes()
        compose.onNodeWithText("RECOMMENDED").performScrollTo().assertIsDisplayed()
    }
}
