package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.aiassistent1.calendar.core.domain.CalendarTime
import com.example.aiassistent1.calendar.core.domain.CalendarRepeat
import com.example.aiassistent1.domain.model.CalendarInputTime
import java.time.ZoneId
import com.example.aiassistent1.presentation.viewmodel.CalendarEventDraftUiState
import com.example.aiassistent1.presentation.viewmodel.CalendarEventField
import com.example.aiassistent1.presentation.viewmodel.SavedCalendarEventCardState
import com.example.aiassistent1.presentation.formatting.description
import com.example.aiassistent1.presentation.formatting.CalendarInputTimePresentation

@Composable
internal fun CalendarDraftCard(
    draft: CalendarEventDraftUiState,
    onOpen: () -> Unit,
    onOpenSavedEvent: (String) -> Unit,
    modifier: Modifier = Modifier,
    savedEventState: SavedCalendarEventCardState = SavedCalendarEventCardState.Loading,
    onRetrySavedEvent: () -> Unit = {},
    onDelete: (() -> Unit)? = null,
) {
    val savedEventId = draft.savedEventId
    if (savedEventId != null) {
        SavedCalendarEventCard(draft, savedEventState, onOpenSavedEvent, onRetrySavedEvent, modifier)
        return
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CalendarMonth, contentDescription = null)
                Text(
                    draft.fieldText(CalendarEventField.Title).ifBlank { "Новое событие" },
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text("Черновик", style = MaterialTheme.typography.labelMedium)
            }
            val date = draft.fieldText(CalendarEventField.Date).ifBlank { "Дата не указана" }
            val time = draft.fieldText(CalendarEventField.Time).ifBlank { "Время не указано" }
            Text("${LocalUserDateTimeFormatter.current.value(date)} · $time")
            if (draft.scheduleInput.repeat != CalendarRepeat.NONE)
                Text(draft.scheduleInput.description(includeTimeMode = false), style = MaterialTheme.typography.bodySmall)
            if (draft.inputTimeZoneId != null && draft.timeZoneId != null) {
                CalendarInputTimePreview(
                    start = runCatching { CalendarTime.dateTime("${date}T$time") }.getOrNull(),
                    end = null, source = draft.zoneId, target = ZoneId.of(draft.timeZoneId), mode = draft.scheduleInput.mode,
                )
            } else draft.timeZoneId?.takeIf { draft.scheduleInput.mode != com.example.aiassistent1.calendar.core.domain.CalendarTimeMode.FLOATING }?.let { zone ->
                val zoneId = java.time.ZoneId.of(zone)
                val instant = runCatching { CalendarTime.toEpochMillis(CalendarTime.dateTime("${date}T$time"), zoneId) }
                    .getOrNull()?.let(java.time.Instant::ofEpochMilli) ?: LocalCalendarClock.current
                if (!CalendarInputTimePresentation.sameZone(zoneId, LocalCalendarTimeZone.current.zoneId)) {
                    Text("Пояс события: ${com.example.aiassistent1.presentation.formatting.CalendarTimeZoneLabels.label(zoneId, instant)}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            CalendarNotesText(draft.notes)
            if (draft.missingFields.isNotEmpty()) {
                Text("Не указаны: ${draft.missingFields.joinToString { it.shortLabel() }}", style = MaterialTheme.typography.bodySmall)
            } else {
                Text(
                    "Длительность: ${draft.fieldText(CalendarEventField.DurationMinutes).let { if (it.isBlank()) "Не заполнено" else "$it мин" }} · " +
                        "Ценность: ${draft.fieldText(CalendarEventField.Value).ifBlank { "Не заполнено" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (draft.isSaving) Text("Сохранение события…", style = MaterialTheme.typography.bodySmall)
            else if (draft.saveRequested) Text("Сохранение требует проверки", style = MaterialTheme.typography.bodySmall)
            draft.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpen, modifier = Modifier.weight(1f, fill = false)) {
                    Text(when {
                        draft.saveRequested -> "Проверить сохранение"
                        draft.missingFields.isNotEmpty() -> "Дополнить"
                        else -> "Проверить и создать"
                    })
                }
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        enabled = draft.isEditable,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = Color(0xFF2196F3)),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить черновик")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarDraftListSheet(
    drafts: List<CalendarEventDraftUiState>,
    onOpen: (String) -> Unit,
    onOpenSavedEvent: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
) {
    var deleteRequestId by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f).padding(start = 16.dp, top = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Черновики · ${drafts.size}",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Закрыть список черновиков") }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (drafts.isEmpty()) item { Text("Нет незавершённых событий") }
                items(drafts, key = { it.requestId }) { draft ->
                    CalendarDraftCard(
                        draft,
                        onOpen = { onOpen(draft.requestId) },
                        onOpenSavedEvent = onOpenSavedEvent,
                        onDelete = { deleteRequestId = draft.requestId },
                    )
                }
                item { TextButton(onClick = onDismiss) { Text("Закрыть") } }
            }
        }
    }
    drafts.firstOrNull { it.requestId == deleteRequestId }?.let { draft ->
        CalendarDraftDeleteDialog(
            enabled = draft.isEditable,
            onDelete = {
                deleteRequestId = null
                onDelete(draft.requestId)
            },
            onDismiss = { deleteRequestId = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarDraftEditorSheet(
    draft: CalendarEventDraftUiState,
    onValueChange: (CalendarEventField, String) -> Unit,
    onNotesChange: (String) -> Unit,
    onFormat: (CalendarEventField) -> Unit,
    onVoiceInput: (CalendarEventField) -> Unit,
    onCreate: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    storageError: String? = null,
    onTimeZoneConfirm: (keepMoment: Boolean) -> Unit = {},
    onScheduleChange: (com.example.aiassistent1.domain.model.CalendarScheduleInput) -> Unit = {},
) {
    var confirmDelete by remember(draft.requestId) { mutableStateOf(false) }
    val editable = draft.isEditable && !draft.isFormatting
    val dateFormatter = LocalUserDateTimeFormatter.current
    val currentZone = LocalCalendarTimeZone.current.zoneId
    val needsZoneConfirmation = draft.needsTimeZoneConfirmation(currentZone)
    val inputStart = runCatching {
        CalendarTime.dateTime("${draft.fieldText(CalendarEventField.Date).trim()}T${draft.fieldText(CalendarEventField.Time).trim()}")
    }.getOrNull()
    val targetZone = draft.timeZoneId?.let(ZoneId::of)
    val showsConversion = draft.inputTimeZoneId != null && targetZone != null &&
        CalendarInputTimePresentation.showsConversion(draft.scheduleInput.mode, draft.zoneId, targetZone)
    val dateInput = draft.fieldText(CalendarEventField.Date).trim()
    val dateLabel = if (dateInput.isEmpty()) "Не заполнено" else runCatching {
        dateFormatter.eventEditorDate(CalendarTime.date(dateInput))
    }.getOrDefault("Проверьте дату")
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).imePadding().padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Дата: $dateLabel", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Закрыть редактор") }
            }
            Text("Можно закрыть и продолжить позже", style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("calendar_draft_editor_fields"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    CalendarScheduleControls(draft.scheduleInput, onScheduleChange, editable && !draft.isVoiceInputActive)
                }
                items(CalendarEventField.entries, key = { it.name }) { field ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = draft.fieldText(field), onValueChange = { onValueChange(field, it) },
                            label = { Text(field.label) }, modifier = Modifier.fillMaxWidth().standardTextEditing(),
                            singleLine = true, enabled = editable,
                            supportingText = if (!field.isRequired && draft.fieldText(field).isBlank()) {
                                { Text("Не заполнено") }
                            } else null,
                            trailingIcon = {
                                Row {
                                    if (field != CalendarEventField.Title && draft.fieldText(field).isNotBlank()) {
                                        IconButton(onClick = { onFormat(field) }, enabled = editable && !draft.isVoiceInputActive) {
                                            Icon(Icons.Default.AutoFixHigh, "Распознать: ${field.shortLabel()}")
                                        }
                                    }
                                    IconButton(onClick = { onVoiceInput(field) }, enabled = editable) {
                                        val listening = draft.isVoiceInputActive && draft.activeField == field
                                        Icon(if (listening) Icons.Default.MicOff else Icons.Default.Mic, "Голосовой ввод: ${field.shortLabel()}")
                                    }
                                }
                            },
                        )
                        if (draft.isFormatting && draft.formattingField == field) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp))
                                Text("Распознавание значения…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        // Keep the conversion beside its input; a hidden preview adds no list row.
                        if (field == CalendarEventField.Time && draft.inputTimeZoneId != null && targetZone != null) {
                            val resolved = runCatching { draft.resolveInputs() }.getOrNull()
                            val end = runCatching {
                                resolved?.endsAt?.let(CalendarTime::dateTime) ?: resolved?.durationMinutes?.let { minutes ->
                                    inputStart?.let { start ->
                                        if (draft.scheduleInput.mode == com.example.aiassistent1.calendar.core.domain.CalendarTimeMode.FLOATING) start.plusMinutes(minutes.toLong())
                                        else java.time.Instant.ofEpochMilli(CalendarTime.toEpochMillis(start, draft.zoneId))
                                            .atZone(draft.zoneId).plusMinutes(minutes.toLong()).toLocalDateTime()
                                    }
                                }
                            }.getOrNull()
                            CalendarInputTimePreview(inputStart, end, draft.zoneId, targetZone, draft.scheduleInput.mode)
                        }
                        if (field == CalendarEventField.Time && needsZoneConfirmation) {
                            if (draft.saveRequested) {
                                Text("Исходный часовой пояс неизвестен. Сначала проверьте результат предыдущего сохранения.",
                                    style = MaterialTheme.typography.bodySmall)
                            } else {
                                CalendarTimeZoneConfirmation(
                                    sourceZone = targetZone, currentZone = currentZone,
                                    localStart = runCatching { inputStart?.let { CalendarInputTime.convert(it, draft.zoneId, targetZone ?: draft.zoneId) } }.getOrNull(),
                                    enabled = editable && !draft.isVoiceInputActive,
                                    onKeepMoment = { onTimeZoneConfirm(true) }, onUseCurrent = { onTimeZoneConfirm(false) },
                                    preserveInputZone = draft.inputTimeZoneId != null,
                                )
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = draft.notes.orEmpty(), onValueChange = onNotesChange, enabled = editable,
                            label = { Text("Примечание (необязательно)") }, modifier = Modifier.fillMaxWidth().standardTextEditing(), minLines = 2,
                            supportingText = if (draft.notes.isNullOrBlank()) { { Text("Не заполнено") } } else null,
                        )
                        val end = if (draft.timeZoneId == null) draft.endsAt
                            else runCatching { draft.resolveInputs().endDisplayText() }.getOrNull()
                        end?.takeIf { !showsConversion }?.let {
                            Text("Окончание: ${LocalUserDateTimeFormatter.current.value(it)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    if (draft.saveRequested && !draft.isSaving) {
                        Text("Повторите сохранение, чтобы проверить результат предыдущей попытки.")
                    }
                    if (draft.missingFields.isNotEmpty()) Text("Заполните: ${draft.missingFields.joinToString { it.shortLabel() }}")
                }
            }
            draft.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            storageError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = onCreate, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                enabled = !draft.isSaving && !draft.isFormatting && !draft.isVoiceInputActive && draft.missingFields.isEmpty() &&
                    (!needsZoneConfirmation || draft.saveRequested),
            ) { Text(if (draft.isSaving) "Сохранение…" else if (draft.saveRequested) "Повторить сохранение" else "Создать событие") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { confirmDelete = true }, enabled = draft.isEditable) {
                    Text("Удалить черновик", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Готово") }
            }
        }
    }
    if (confirmDelete) {
        CalendarDraftDeleteDialog(
            enabled = draft.isEditable,
            onDelete = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun CalendarDraftDeleteDialog(enabled: Boolean, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Удалить черновик?") },
        text = { Text("Черновик и связанный ответ ассистента будут удалены из чата. Ваш запрос останется.") },
        confirmButton = { TextButton(onClick = onDelete, enabled = enabled) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Оставить") } },
    )
}

private fun CalendarEventField.shortLabel(): String = when (this) {
    CalendarEventField.Title -> "название"
    CalendarEventField.Date -> "дата"
    CalendarEventField.Time -> "время"
    CalendarEventField.DurationMinutes -> "длительность"
    CalendarEventField.Value -> "ценность"
}
