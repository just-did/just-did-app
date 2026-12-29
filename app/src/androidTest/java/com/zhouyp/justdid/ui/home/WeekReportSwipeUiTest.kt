package com.zhouyp.justdid.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses actual Compose LazyColumn touch input and the production observer.
 * Only synthetic in-memory rows; no device data, network, theme or DB fixtures.
 */
@RunWith(AndroidJUnit4::class)
class WeekReportSwipeUiTest {
    @get:Rule val compose = createComposeRule()

    private val actions = mutableListOf<WeekReportSwipeDirection>()
    private lateinit var listState: LazyListState
    private val allowed = mutableStateOf(true)
    private val enabled = mutableStateOf(true)

    @Composable
    private fun Fixture(rowCount: Int) {
        val state = rememberLazyListState()
        listState = state
        val observer = if (enabled.value) Modifier.weekReportBoundarySwipe(
            listState = state, gestureKey = enabled.value, ready = { allowed.value },
            onFeedback = {}, onSwitch = { actions.add(it) }
        ) else Modifier
        MaterialTheme {
            LazyColumn(
                state = state,
                reverseLayout = true,
                modifier = Modifier.size(width = 300.dp, height = 320.dp)
                    .testTag("report-feed").then(observer)
            ) {
                items(rowCount) {
                    Box(Modifier.fillMaxWidth().height(48.dp)) { Text("fixture $it") }
                }
            }
        }
    }

    private fun setup(rows: Int) {
        compose.setContent { Fixture(rows) }
        compose.waitForIdle()
    }

    private fun swipeVertical(isUp: Boolean, fraction: Float = .5f, duration: Long = 550L) {
        compose.onNodeWithTag("report-feed").performTouchInput {
            val delta = height * fraction
            val start = Offset(center.x, center.y + if (isUp) delta / 2 else -delta / 2)
            val end = Offset(center.x, center.y + if (isUp) -delta / 2 else delta / 2)
            swipe(start, end, durationMillis = duration)
        }
        compose.waitForIdle()
    }

    private fun assertActions(vararg expected: WeekReportSwipeDirection) {
        compose.runOnIdle { assertEquals(expected.toList(), actions.toList()) }
    }

    @Test fun shortReportSwitchesInBothDirectionsOncePerRelease() {
        setup(1)
        swipeVertical(true)
        swipeVertical(false)
        assertActions(WeekReportSwipeDirection.EARLIER, WeekReportSwipeDirection.LATER)
    }

    @Test fun emptyReportStillReceivesBoundaryGesture() {
        setup(0)
        swipeVertical(true)
        assertActions(WeekReportSwipeDirection.EARLIER)
    }

    @Test fun longerReportScrollsNormallyBeforeAnEdgeSwipe() {
        setup(80)
        // In reverseLayout, down scrolls towards larger indices; from
        // visual bottom it is ordinary list motion, not a switch.
        swipeVertical(false, .45f, 700L)
        compose.runOnIdle { assertTrue(listState.firstVisibleItemIndex > 0) }
        assertActions()
        compose.runOnIdle { listState.requestScrollToItem(35) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(listState.canScrollForward && listState.canScrollBackward) }
        swipeVertical(true, .35f, 700L)
        assertActions()
        // From actual visual bottom/top only the direction beyond that
        // respective edge may switch; normal direction still scrolls.
        compose.runOnIdle { listState.requestScrollToItem(0) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(!listState.canScrollBackward && listState.canScrollForward) }
        swipeVertical(true)
        assertActions(WeekReportSwipeDirection.EARLIER)
        compose.runOnIdle { listState.requestScrollToItem(79) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(!listState.canScrollForward && listState.canScrollBackward) }
        swipeVertical(false)
        assertActions(WeekReportSwipeDirection.EARLIER, WeekReportSwipeDirection.LATER)
    }

    @Test fun diagonalAndShortMotionDoNotSwitch() {
        setup(1)
        compose.onNodeWithTag("report-feed").performTouchInput {
            val start = Offset(width * .2f, height * .2f)
            swipe(start, start + Offset(width * .6f, height * .55f), durationMillis = 500)
        }
        swipeVertical(true, .03f)
        assertActions()
    }

    @Test fun canceledGestureAndBusyOrDisabledFeedDoNotSwitch() {
        setup(1)
        compose.onNodeWithTag("report-feed").performTouchInput {
            down(center)
            moveTo(center + Offset(0f, -height * .35f))
            cancel()
        }
        compose.waitForIdle()
        assertActions()
        compose.runOnIdle { allowed.value = false }
        swipeVertical(true)
        assertActions()
        compose.runOnIdle { allowed.value = true; enabled.value = false }
        swipeVertical(true)
        assertActions()
        compose.runOnIdle { enabled.value = true }
        swipeVertical(true)
        assertActions(WeekReportSwipeDirection.EARLIER)
    }
}
