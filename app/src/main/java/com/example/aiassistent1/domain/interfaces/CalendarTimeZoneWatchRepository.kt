package com.example.aiassistent1.domain.interfaces

import com.example.aiassistent1.domain.model.CalendarTimeZoneWatchState
import kotlinx.coroutines.flow.StateFlow

interface CalendarTimeZoneWatchRepository {
    val state: StateFlow<CalendarTimeZoneWatchState>
    suspend fun setEnabled(enabled: Boolean)
    suspend fun addZone(zoneId: String)
    suspend fun removeZone(zoneId: String)
}
