package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PageSwipeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun swipingAcrossClickableContentPreservesTapsAndVerticalScrolling() {
        val scroll = ScrollState(0)
        var taps = 0
        val swipes = mutableListOf<String>()
        compose.setContent {
            Box(Modifier.size(240.dp).testTag("page").pageSwipe(
                onSwipeLeft = { swipes.add("left") },
                onSwipeRight = { swipes.add("right") },
            ).verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(800.dp).clickable { taps++ })
            }
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput { click() }
        page.performTouchInput { swipe(centerRight, centerLeft) }
        page.performTouchInput { swipe(centerLeft, centerRight) }
        page.performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals(1, taps)
            assertEquals(listOf("left", "right"), swipes)
            assertTrue(scroll.value > 0)
        }
    }

    @Test fun onlyCompletedSingleFingerHorizontalSwipesNavigate() {
        var transitions = 0
        compose.setContent {
            Box(Modifier.size(240.dp).testTag("page").pageSwipe({ transitions++ }, { transitions++ }))
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput { swipe(center, center + Offset(width * 0.15f, 0f)) }
        page.performTouchInput { swipe(topLeft, bottomRight) }
        page.performTouchInput {
            down(center)
            advanceEventTime(1_500)
            moveTo(centerLeft)
            up()
        }
        page.performTouchInput {
            down(center)
            moveTo(centerRight)
            moveTo(center)
            up()
        }
        page.performTouchInput {
            down(center)
            moveTo(centerLeft)
            cancel()
        }
        page.performTouchInput {
            down(0, center)
            down(1, topCenter)
            moveTo(0, centerRight)
            up(1)
            up(0)
        }
        compose.runOnIdle { assertEquals(0, transitions) }
    }
}
