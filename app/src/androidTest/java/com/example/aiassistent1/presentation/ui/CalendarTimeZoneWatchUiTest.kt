package com.example.aiassistent1.presentation.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.data.repository.DataStoreCalendarTimeZoneWatchRepository
import com.example.aiassistent1.domain.interfaces.SystemCalendarTimeZoneRepository
import com.example.aiassistent1.domain.model.CalendarCreationMode
import com.example.aiassistent1.domain.model.CalendarTimeZoneState
import com.example.aiassistent1.domain.model.CalendarTimeZoneWatchState
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant
import java.util.UUID

class CalendarTimeZoneWatchUiTest {
    @get:Rule val compose = createComposeRule()
    private val scopes = mutableListOf<CoroutineScope>()
    private val twelve = listOf("Europe/Kaliningrad", "Europe/Moscow", "Europe/Samara", "Asia/Yekaterinburg",
        "Asia/Omsk", "Asia/Novosibirsk", "Asia/Krasnoyarsk", "Asia/Irkutsk", "Asia/Yakutsk",
        "Asia/Vladivostok", "Asia/Magadan", "Asia/Kamchatka")

    @After fun closeStores() { scopes.forEach { it.cancel() } }

    @Test fun ordinaryHeaderIsHiddenOnlyInPhoneModeAndShowsAnUpdatingBoldClock() {
        var state by mutableStateOf(CalendarTimeZoneState(deviceZoneId = "Europe/Moscow", selectedZoneId = "Europe/Samara",
            homeZoneId = "Europe/Berlin", creationMode = CalendarCreationMode.PHONE_TIME))
        var now by mutableStateOf(Instant.parse("2026-12-18T11:34:00Z"))
        compose.setContent { MaterialTheme {
            CompositionLocalProvider(LocalCalendarTimeZone provides state, LocalCalendarClock provides now) {
                CalendarTopBar({}, {})
            }
        } }
        compose.onNodeWithTag("calendar_header_zone_Europe/Samara").assertDoesNotExist()
        for (mode in CalendarCreationMode.entries.filter { it != CalendarCreationMode.PHONE_TIME }) {
            compose.runOnIdle { state = state.copy(creationMode = mode) }
            compose.onNodeWithTag("calendar_header_zone_Europe/Samara").assertIsDisplayed()
            compose.onNodeWithText("15:34").assertIsDisplayed()
        }
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("15:34").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(FontWeight.Bold, results.single().layoutInput.style.fontWeight)
        compose.runOnIdle { now = now.plusSeconds(60) }
        compose.onNodeWithText("15:35").assertIsDisplayed()
        compose.onNodeWithText("15:34").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(creationMode = CalendarCreationMode.PHONE_TIME) }
        compose.onNodeWithTag("calendar_header_zone_Europe/Samara").assertDoesNotExist()
    }

    @Test fun watchListWorksInPhoneModeAndNeverDuplicatesTheCalendarZone() {
        var state by mutableStateOf(CalendarTimeZoneState(deviceZoneId = "Europe/Moscow", selectedZoneId = "Europe/Samara"))
        var watch by mutableStateOf(CalendarTimeZoneWatchState(true, listOf("Europe/Samara", "Europe/Moscow")))
        compose.setContent { MaterialTheme {
            CompositionLocalProvider(LocalCalendarTimeZone provides state, LocalCalendarTimeZoneWatch provides watch,
                LocalCalendarClock provides Instant.parse("2026-12-18T11:34:00Z")) {
                CalendarTopBar({}, {})
            }
        } }
        compose.onNodeWithText("15:34").assertIsDisplayed()
        compose.onNodeWithText("14:34").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(creationMode = CalendarCreationMode.LOCAL_TIME) }
        compose.onAllNodesWithTag("calendar_header_zone_Europe/Samara").assertCountEquals(1)
        compose.runOnIdle { watch = watch.copy(enabled = false) }
        compose.onNodeWithText("15:34").assertIsDisplayed()
        compose.onNodeWithText("14:34").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(creationMode = CalendarCreationMode.PHONE_TIME) }
        compose.onNodeWithText("15:34").assertDoesNotExist()
    }

    @Test fun twelveZonesRemainReachableOnAShortScreenWithLargeFonts() {
        compose.setContent { MaterialTheme {
            val density = Density(LocalDensity.current.density, fontScale = 1.5f)
            CompositionLocalProvider(LocalDensity provides density,
                LocalCalendarTimeZone provides CalendarTimeZoneState(deviceZoneId = "Europe/Moscow"),
                LocalCalendarTimeZoneWatch provides CalendarTimeZoneWatchState(true, twelve)) {
                Box(Modifier.width(320.dp).height(360.dp)) {
                    Scaffold(topBar = { CalendarTopBar({}, {}) }) { padding ->
                        Text("Календарь доступен", Modifier.padding(padding))
                    }
                }
            }
        } }
        compose.onNodeWithTag("calendar_header_zone_${twelve.last()}").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Календарь доступен").assertIsDisplayed()
        compose.onNodeWithTag("back_to_chat").assertIsDisplayed()
        compose.onNodeWithText("Чат").assertIsDisplayed()
        screenshot("calendar-watch-short-screen.png")
    }

    @Test fun settingsAddAndRemoveZonesWithoutChangingTheSelectedEventMode() {
        val watches = repository()
        val policy = SystemCalendarTimeZoneRepository()
        runBlocking {
            policy.selectZone("Europe/Samara")
            policy.selectHomeZone("Europe/Berlin")
            policy.selectCreationMode(CalendarCreationMode.LOCAL_TIME)
        }
        val before = policy.state.value
        showSettings(policy, watches)
        compose.onNodeWithTag("calendar_watch_toggle").performScrollTo().performClick()
        compose.waitUntil(5_000) { watches.state.value.enabled }
        compose.onNodeWithTag("calendar_watch_add").performScrollTo().performClick()
        compose.onNodeWithTag("calendar_watch_search").performTextInput("Самара")
        compose.onNodeWithTag("calendar_watch_option_Europe/Samara").performClick()
        compose.waitUntil(5_000) { "Europe/Samara" in watches.state.value.zoneIds }
        compose.onNodeWithTag("calendar_watch_search").performTextReplacement("Москва")
        compose.onNodeWithTag("calendar_watch_option_Europe/Moscow").performClick()
        compose.waitUntil(5_000) { watches.state.value.zoneIds.size == 2 }
        compose.onNodeWithTag("calendar_watch_done").performClick()
        compose.onNodeWithTag("calendar_watch_selected_Europe/Samara").performScrollTo().assertIsDisplayed()
        screenshot("calendar-watch-settings.png")
        compose.onNodeWithTag("calendar_watch_toggle").performScrollTo().performClick()
        compose.waitUntil(5_000) { !watches.state.value.enabled }
        assertEquals(listOf("Europe/Samara", "Europe/Moscow"), watches.state.value.zoneIds)
        compose.onNodeWithTag("calendar_watch_selected_Europe/Samara").assertDoesNotExist()
        compose.onNodeWithTag("calendar_watch_toggle").performClick()
        compose.waitUntil(5_000) { watches.state.value.enabled }
        compose.onNodeWithTag("calendar_watch_remove_Europe/Samara").performScrollTo().performClick()
        compose.waitUntil(5_000) { watches.state.value.zoneIds == listOf("Europe/Moscow") }
        assertEquals(before, policy.state.value)
    }

    @Test fun twelveSelectionsDisableAddingUntilAZoneIsRemoved() {
        val watches = repository()
        runBlocking {
            watches.setEnabled(true)
            twelve.forEach { watches.addZone(it) }
        }
        showSettings(SystemCalendarTimeZoneRepository(), watches)
        compose.onNodeWithTag("calendar_watch_add").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("calendar_watch_remove_${twelve.first()}").performScrollTo().performClick()
        compose.waitUntil(5_000) { watches.state.value.zoneIds.size == 11 }
        compose.onNodeWithTag("calendar_watch_add").performScrollTo().assertIsEnabled()
    }

    private fun showSettings(policy: SystemCalendarTimeZoneRepository, watches: DataStoreCalendarTimeZoneWatchRepository) {
        compose.setContent { MaterialTheme {
            CalendarTimeZoneProvider(policy, watches) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    CalendarTimeModeSettings()
                }
            }
        } }
        compose.waitUntil(5_000) { watches.state.value.isLoaded }
    }

    private fun repository(): DataStoreCalendarTimeZoneWatchRepository {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also(scopes::add)
        return DataStoreCalendarTimeZoneWatchRepository(PreferenceDataStoreFactory.create(scope = scope) {
            File(context.cacheDir, "calendar-watch-${UUID.randomUUID()}.preferences_pb")
        }, scope)
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        File(instrumentation.targetContext.getExternalFilesDir(null), name).outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
