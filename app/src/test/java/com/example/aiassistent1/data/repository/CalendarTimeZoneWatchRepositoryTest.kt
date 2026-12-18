package com.example.aiassistent1.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.aiassistent1.domain.model.CalendarCreationMode
import com.example.aiassistent1.domain.model.CalendarTimeZoneWatchState
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.ZoneId

class CalendarTimeZoneWatchRepositoryTest {
    @Test fun selectionOrderAndDisabledListSurviveRestart() = runTest {
        val store = TestPreferencesDataStore()
        val first = DataStoreCalendarTimeZoneWatchRepository(store, backgroundScope)
        first.setEnabled(true)
        first.addZone("Asia/Tokyo")
        first.addZone("Europe/Samara")
        first.addZone("Asia/Kolkata")
        first.setEnabled(false)

        val reopened = DataStoreCalendarTimeZoneWatchRepository(store, backgroundScope)
        reopened.setEnabled(true)
        assertEquals(listOf("Asia/Tokyo", "Europe/Samara", "Asia/Kolkata"), reopened.state.value.zoneIds)
        reopened.removeZone("Europe/Samara")
        reopened.setEnabled(false)
        val again = DataStoreCalendarTimeZoneWatchRepository(store, backgroundScope)
        // A no-op removal also waits for the durable preferences to load.
        again.removeZone("Europe/Moscow")
        assertFalse(again.state.value.enabled)
        assertEquals(listOf("Asia/Tokyo", "Asia/Kolkata"), again.state.value.zoneIds)
    }

    @Test fun simultaneousAddsNeverExceedTwelveAndDuplicatesDoNotConsumeSlots() = runTest {
        val repository = DataStoreCalendarTimeZoneWatchRepository(TestPreferencesDataStore(), backgroundScope)
        repository.setEnabled(true)
        val candidates = ZoneId.getAvailableZoneIds().sorted().take(20)
        candidates.map { launch { repository.addZone(it) } }.forEach { it.join() }
        val selected = repository.state.value.zoneIds
        assertEquals(CalendarTimeZoneWatchState.MAX_ZONES, selected.size)
        assertNotNull(repository.state.value.error)
        repository.addZone(selected.first())
        assertEquals(selected, repository.state.value.zoneIds)
        assertNull(repository.state.value.error)
        repository.removeZone(selected.first())
        repository.addZone(candidates.last())
        assertEquals(selected.drop(1) + candidates.last(), repository.state.value.zoneIds)
    }

    @Test fun malformedStoredListIsSanitizedWithoutChangingEventPreferences() = runTest {
        val candidates = ZoneId.getAvailableZoneIds().sorted().take(15)
        val store = TestPreferencesDataStore(preferencesOf(
            booleanPreferencesKey("watch_enabled") to true,
            stringPreferencesKey("watched_zone_ids") to (listOf("invalid-zone", "", candidates.first()) + candidates).joinToString("\n"),
        ))
        val repository = DataStoreCalendarTimeZoneWatchRepository(store, backgroundScope)
        repository.setEnabled(true)
        assertEquals(candidates.take(12), repository.state.value.zoneIds)
        assertNull(repository.state.value.error)
        repository.addZone("invalid-zone")
        assertEquals(candidates.take(12), repository.state.value.zoneIds)
        assertNotNull(repository.state.value.error)
    }

    @Test fun failedWatchWriteKeepsSavedListAndAllEventModesUsable() = runTest {
        val delegate = TestPreferencesDataStore()
        var fail = false
        val store = object : DataStore<Preferences> by delegate {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                if (fail) throw IOException("test write failure")
                return delegate.updateData(transform)
            }
        }
        val watches = DataStoreCalendarTimeZoneWatchRepository(store, backgroundScope)
        watches.setEnabled(true)
        watches.addZone("Asia/Tokyo")
        val policy = DataStoreCalendarTimeZoneRepository(TestPreferencesDataStore(), backgroundScope) { ZoneId.of("Europe/Moscow") }
        policy.selectZone("Europe/Samara")
        policy.selectHomeZone("Europe/Berlin")
        fail = true
        for (mode in CalendarCreationMode.entries) {
            policy.selectCreationMode(mode)
            val before = policy.state.value
            watches.addZone("Asia/Kolkata")
            assertEquals(listOf("Asia/Tokyo"), watches.state.value.zoneIds)
            assertNotNull(watches.state.value.error)
            val context = policy.snapshot()
            assertEquals(before, policy.state.value)
            assertEquals(before.zoneId, context.zoneId)
            assertEquals(before.inputZoneId, context.inputZoneId)
            assertEquals(mode.timeMode, context.timeMode)
        }
        val reopened = DataStoreCalendarTimeZoneWatchRepository(delegate, backgroundScope)
        reopened.setEnabled(true)
        assertEquals(listOf("Asia/Tokyo"), reopened.state.value.zoneIds)
        fail = false
        watches.addZone("Asia/Kolkata")
        assertEquals(listOf("Asia/Tokyo", "Asia/Kolkata"), watches.state.value.zoneIds)
        assertNull(watches.state.value.error)
    }
}
