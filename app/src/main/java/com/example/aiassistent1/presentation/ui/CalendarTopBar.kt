package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.aiassistent1.domain.model.CalendarCreationMode
import com.example.aiassistent1.presentation.formatting.CalendarTimeZoneLabels
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarTopBar(onNavigateBack: () -> Unit, onOpenChat: () -> Unit) = BoxWithConstraints {
    val maxClockHeight = (maxHeight / 3).coerceAtMost(240.dp)
    val state = LocalCalendarTimeZone.current
    val watch = LocalCalendarTimeZoneWatch.current
    val now = LocalCalendarClock.current
    val watching = watch.isLoaded && watch.enabled && watch.zoneIds.isNotEmpty()
    val zones = buildList {
        if (state.isLoaded && state.creationMode != CalendarCreationMode.PHONE_TIME) add(state.zoneId.id)
        if (watching) addAll(watch.zoneIds)
    }.distinct()
    Column {
        CenterAlignedTopAppBar(
            title = {
                val today = LocalUserDateTimeFormatter.current.today
                val dayOfWeek = today.dayOfWeek.getDisplayName(DateTextStyle.FULL, Locale.forLanguageTag("ru"))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "сегодня $dayOfWeek ${today.dayOfMonth} число",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!watching) zones.forEach { zone ->
                        CalendarTimeZoneClockRow(ZoneId.of(zone), now,
                            Modifier.testTag("calendar_header_zone_$zone"))
                    }
                }
            },
            navigationIcon = {
                FilledTonalIconButton(onClick = onNavigateBack, modifier = Modifier.testTag("back_to_chat")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Вернуться в чат")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            actions = {
                CalendarTimeZoneAction()
                TextButton(onClick = onOpenChat) { Text("Чат") }
            },
        )
        if (watching) {
            // Keep all clocks reachable on short screens and with large system fonts.
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxClockHeight)
                        .testTag("calendar_header_time_zones").verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    zones.forEach { zone ->
                        CalendarTimeZoneClockRow(ZoneId.of(zone), now,
                            Modifier.testTag("calendar_header_zone_$zone"))
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalendarTimeZoneClockRow(
    zone: ZoneId,
    now: Instant,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(CalendarTimeZoneLabels.label(zone, now), modifier = Modifier.weight(1f, fill = false),
            style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(CalendarTimeZoneLabels.time(zone, now), style = style, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}
