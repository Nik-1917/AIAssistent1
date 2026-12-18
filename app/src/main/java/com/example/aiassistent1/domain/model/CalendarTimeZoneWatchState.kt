package com.example.aiassistent1.domain.model

/** Display preferences only; never used to choose an event's time zone or time mode. */
data class CalendarTimeZoneWatchState(
    val enabled: Boolean = false,
    val zoneIds: List<String> = emptyList(),
    val isLoaded: Boolean = true,
    val error: String? = null,
) {
    companion object {
        const val MAX_ZONES = 12
    }
}
