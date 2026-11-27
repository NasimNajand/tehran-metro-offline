package com.nacm.tehranmetro

import android.view.View
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.nacm.tehranmetro.trip.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class LocalizationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun switchBothWaysPreservesTripAndLocalizesDirectionsDigitsAndRtl() {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("RECOMMENDED").fetchSemanticsNodes().isNotEmpty() }
        val model = ViewModelProvider(compose.activity)[TripViewModel::class.java]
        compose.runOnIdle {
            model.chooseStation(true, "sa7683369")
            model.chooseStation(false, "sa7643579")
            model.chooseBucket(DepartureBucket.MIDDAY)
            model.changeWeight(2, .73f)
            model.findRoutes()
        }
        compose.waitUntil(15_000) { !model.state.value.dirty && !model.state.value.searching }
        val before = model.state.value
        compose.onNodeWithTag("language_fa").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("متروی تهران").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("origin").assertContentDescriptionEquals("مبدأ، تجریش", "خط ۱")
        compose.onAllNodesWithText("Tajrish").assertCountEquals(0)
        compose.onAllNodesWithText("RECOMMENDED").assertCountEquals(0)
        compose.onNodeWithText("پیشنهاد اول").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val after = ViewModelProvider(compose.activity)[TripViewModel::class.java].state.value
            assertEquals(before.origin, after.origin)
            assertEquals(before.destination, after.destination)
            assertEquals(before.weights, after.weights)
            assertEquals(before.bucket, after.bucket)
            assertEquals(before.recommendations.map { it.journey }, after.recommendations.map { it.journey })
            assertEquals(View.LAYOUT_DIRECTION_RTL, compose.activity.resources.configuration.layoutDirection)
            val fa = TripText(compose.activity, Locale.forLanguageTag("fa"))
            assertEquals("۳ دقیقه", fa.duration(125))
            assertEquals("۴۵ ثانیه", fa.duration(45))
            assertTrue(fa.percent(.73).contains("۷۳"))
            assertFalse(fa.percent(.73).any { it in '0'..'9' })
            assertTrue(fa.interval("07:00–09:30").contains("۰۷:۰۰–۰۹:۳۰"))
        }
        compose.onNodeWithTag("origin").performScrollTo().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.search_stations)).performTextInput("ولی عصر")
        compose.onNodeWithContentDescription("انتخاب میدان ولیعصر").assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.search_stations)).performTextReplacement("ولي‌عصر")
        compose.onNodeWithContentDescription("انتخاب میدان ولیعصر").assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.search_stations)).performTextReplacement("Tajrish")
        compose.onNodeWithContentDescription("انتخاب تجریش").assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.close)).performClick()
        compose.onNodeWithTag("language_en").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("TEHRAN METRO").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("origin").assertContentDescriptionEquals("Origin, Tajrish", "Line 1")
        compose.runOnIdle {
            assertEquals(View.LAYOUT_DIRECTION_LTR, compose.activity.resources.configuration.layoutDirection)
            val en = TripText(compose.activity, Locale.ENGLISH)
            assertEquals("3 min", en.duration(125))
            assertEquals("45 sec", en.duration(45))
            assertEquals("73%", en.percent(.73))
            assertEquals(before.weights, ViewModelProvider(compose.activity)[TripViewModel::class.java].state.value.weights)
        }
    }
}
