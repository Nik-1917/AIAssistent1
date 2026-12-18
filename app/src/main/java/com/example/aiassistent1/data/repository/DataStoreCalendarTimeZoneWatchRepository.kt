package com.example.aiassistent1.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.aiassistent1.domain.interfaces.CalendarTimeZoneWatchRepository
import com.example.aiassistent1.domain.model.CalendarTimeZoneWatchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

private val Context.calendarTimeZoneWatchDataStore by preferencesDataStore("calendar_time_zone_watch")
fun Context.calendarTimeZoneWatchStore(): DataStore<Preferences> = calendarTimeZoneWatchDataStore

/** Isolated from event policy: a failed world-clock write cannot block calendar commands. */
class DataStoreCalendarTimeZoneWatchRepository(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) : CalendarTimeZoneWatchRepository {
    private val mutableState = MutableStateFlow(CalendarTimeZoneWatchState(isLoaded = false))
    override val state = mutableState.asStateFlow()
    private val writes = Mutex()
    private var restored = false

    init { scope.launch { update { it } } }

    override suspend fun setEnabled(enabled: Boolean) = update { it.copy(enabled = enabled) }

    override suspend fun addZone(zoneId: String) = update { previous ->
        val id = ZoneId.of(zoneId).id
        if (id in previous.zoneIds) previous else {
            require(previous.zoneIds.size < CalendarTimeZoneWatchState.MAX_ZONES) {
                "Можно наблюдать не больше 12 поясов. Удалите один, чтобы добавить другой."
            }
            previous.copy(zoneIds = previous.zoneIds + id)
        }
    }

    override suspend fun removeZone(zoneId: String) = update { it.copy(zoneIds = it.zoneIds - zoneId) }

    private suspend fun update(change: (CalendarTimeZoneWatchState) -> CalendarTimeZoneWatchState) {
        writes.withLock {
            try {
                val previous = if (restored) state.value else read()
                val next = change(previous).copy(isLoaded = true, error = null)
                if (!restored || next != previous.copy(error = null)) {
                    store.edit { preferences ->
                        preferences[ENABLED] = next.enabled
                        // A string preserves user order; zone IDs cannot contain a newline.
                        preferences[ZONES] = next.zoneIds.joinToString("\n")
                    }
                }
                restored = true
                mutableState.value = next
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = state.value.copy(isLoaded = true, error =
                    if (error is IllegalArgumentException) error.message
                    else "Не удалось сохранить наблюдаемые пояса. Повторите действие.")
            }
        }
    }

    private suspend fun read(): CalendarTimeZoneWatchState {
        val preferences = store.data.first()
        val zones = preferences[ZONES].orEmpty().lineSequence()
            .mapNotNull { runCatching { ZoneId.of(it).id }.getOrNull() }
            .distinct().take(CalendarTimeZoneWatchState.MAX_ZONES).toList()
        return CalendarTimeZoneWatchState(enabled = preferences[ENABLED] ?: false, zoneIds = zones)
    }

    private companion object {
        val ENABLED = booleanPreferencesKey("watch_enabled")
        val ZONES = stringPreferencesKey("watched_zone_ids")
    }
}
