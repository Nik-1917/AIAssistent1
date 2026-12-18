package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.aiassistent1.domain.interfaces.CalendarTimeZoneWatchRepository
import com.example.aiassistent1.domain.model.CalendarTimeZoneWatchState
import com.example.aiassistent1.presentation.formatting.CalendarTimeZoneLabels
import kotlinx.coroutines.launch
import java.time.ZoneId

@Composable
internal fun CalendarTimeZoneWatchSettings() {
    val repository = LocalCalendarTimeZoneWatches.current ?: return
    val state = LocalCalendarTimeZoneWatch.current
    val now = LocalCalendarClock.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    fun save(action: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch { try { action() } finally { saving = false } }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Row(
            Modifier.fillMaxWidth().testTag("calendar_watch_toggle")
                .toggleable(value = state.enabled, enabled = state.isLoaded && !saving, role = Role.Switch) {
                    save { repository.setEnabled(it) }
                }.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Наблюдать пояса", style = MaterialTheme.typography.bodyLarge)
                Text("Текущее время выбранных поясов под датой календаря",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = state.enabled, onCheckedChange = null, enabled = state.isLoaded && !saving)
        }
        if (state.enabled) {
            Text("Выбрано ${state.zoneIds.size} из ${CalendarTimeZoneWatchState.MAX_ZONES}. Режим времени событий сохраняется.",
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (id in state.zoneIds) {
                val zone = ZoneId.of(id)
                Row(Modifier.fillMaxWidth().padding(start = 8.dp).testTag("calendar_watch_selected_$id"),
                    verticalAlignment = Alignment.CenterVertically) {
                    CalendarTimeZoneClockRow(zone, now, Modifier.weight(1f), MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { save { repository.removeZone(id) } }, enabled = !saving,
                        modifier = Modifier.testTag("calendar_watch_remove_$id")) {
                        Icon(Icons.Default.Close, contentDescription = "Удалить пояс ${CalendarTimeZoneLabels.name(zone, now)}")
                    }
                }
            }
            TextButton(onClick = { choosing = true },
                enabled = state.isLoaded && !saving && state.zoneIds.size < CalendarTimeZoneWatchState.MAX_ZONES,
                modifier = Modifier.testTag("calendar_watch_add")) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Добавить пояс")
            }
            if (state.zoneIds.size == CalendarTimeZoneWatchState.MAX_ZONES) {
                Text("Чтобы добавить другой пояс, удалите один из выбранных.",
                    modifier = Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (choosing) CalendarTimeZoneWatchPicker(repository, state) { choosing = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarTimeZoneWatchPicker(
    repository: CalendarTimeZoneWatchRepository,
    state: CalendarTimeZoneWatchState,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val now = LocalCalendarClock.current
    val options = remember(now) {
        ZoneId.getAvailableZoneIds().map(ZoneId::of).sortedWith(
            compareBy<ZoneId> { it.rules.getOffset(now).totalSeconds }
                .thenBy { CalendarTimeZoneLabels.name(it, now) }.thenBy { it.id })
    }
    val filtered = remember(options, query, now) {
        val needle = query.trim()
        options.filter { needle.isEmpty() || it.id.contains(needle, true) || CalendarTimeZoneLabels.label(it, now).contains(needle, true) }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Наблюдать пояса", style = MaterialTheme.typography.headlineSmall)
            Text("Выбрано ${state.zoneIds.size} из ${CalendarTimeZoneWatchState.MAX_ZONES}",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Город, пояс или UTC") },
                singleLine = true, modifier = Modifier.fillMaxWidth().standardTextEditing().testTag("calendar_watch_search"))
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                if (filtered.isEmpty()) item { Text("Часовой пояс не найден", Modifier.padding(vertical = 16.dp)) }
                items(filtered, key = { it.id }) { zone ->
                    val selected = zone.id in state.zoneIds
                    val enabled = !saving && (selected || state.zoneIds.size < CalendarTimeZoneWatchState.MAX_ZONES)
                    Row(
                        Modifier.fillMaxWidth().testTag("calendar_watch_option_${zone.id}")
                            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox) {
                                saving = true
                                scope.launch {
                                    try {
                                        if (selected) repository.removeZone(zone.id) else repository.addZone(zone.id)
                                    } finally { saving = false }
                                }
                            }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(CalendarTimeZoneLabels.name(zone, now), style = MaterialTheme.typography.bodyLarge)
                            Text("${CalendarTimeZoneLabels.offset(zone, now)} · ${zone.id}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(CalendarTimeZoneLabels.time(zone, now), modifier = Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
                    }
                }
            }
            TextButton(onClick = onDismiss, enabled = !saving,
                modifier = Modifier.align(Alignment.End).testTag("calendar_watch_done")) { Text("Готово") }
        }
    }
}
