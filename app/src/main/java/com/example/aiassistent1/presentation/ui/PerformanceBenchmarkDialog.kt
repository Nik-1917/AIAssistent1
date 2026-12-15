package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.aiassistent1.domain.model.BackendMeasurement
import com.example.aiassistent1.domain.model.BenchmarkPhase
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun PerformanceBenchmarkDialog(
    state: ChatUiState,
    onStart: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onImport: () -> Unit,
    onDone: () -> Unit,
    onCheckCompatibility: () -> Unit,
    onClose: () -> Unit,
    onPlay: (InferenceBackend) -> Unit,
    onStop: () -> Unit,
    onChoose: (InferenceBackend) -> Unit,
) {
    val report = state.benchmarkReport ?: return
    val importing = state.modelState as? ModelState.Importing
    val busy = state.modelStartup is ModelStartup.Loading || importing != null || state.savingBenchmark
    val selected = state.benchmarkSelection
    val failed = report.finished && report.fastest == null && !busy
    val canChoose = report.compatibilityChecked && report.measurements.isNotEmpty() && !busy
    var choosing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            ModelDialogTitle("Тест производительности", "Закрыть окно теста",
                verticalAlignment = Alignment.Top, fontSize = 20.sp, onClose = onClose)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (report.modelName.isBlank() && importing == null) {
                    Text(buildAnnotatedString {
                        append("Выберите модель для подбора режима максимальной производительности. ")
                        append("(можно поменять вручную в настройках ")
                        appendInlineContent("settings", "⚙")
                        append(".)")
                    }, inlineContent = mapOf("settings" to InlineTextContent(
                        Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)
                    ) { Icon(Icons.Default.Settings, contentDescription = null) }))
                }
                PerformanceBenchmarkResults(state, report, onPlay, onStop, onChoose)
                if (state.canTestModel && selected != null) {
                    OutlinedButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Тестировать") }
                }
                if (importing != null) {
                    Text("Импортируем модель")
                    LinearProgressIndicator(progress = { importing.progress }, modifier = Modifier.fillMaxWidth())
                }
                if (failed) Text("Тест не завершён. Повторите проверку или выберите другую модель.")
            }
        },
        confirmButton = {
            when {
                state.savingBenchmark || (busy && importing == null && report.measurements.none { it.startedMillis != null }) ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                state.canTestModel && selected != null -> Button(onClick = onDone) { Text("Готово") }
                report.compatibilityChecked && report.measurements.isEmpty() ->
                    Button(onClick = onCheckCompatibility) { Text("Повторить") }
                state.canTestModel -> Button(onClick = onStart) {
                    Text(if (failed) "Повторить" else "Тестировать")
                }
            }
        },
        dismissButton = {
            if (canChoose) Box {
                TextButton(onClick = { if (state.availableModels.isEmpty()) onImport() else choosing = true }) {
                    Text("Выбрать модель")
                }
                ModelPickerMenu(choosing, { choosing = false }, state.modelState, state.selectedModel,
                    state.availableModels, onSelect, onDelete, onImport)
            }
        },
    )
}

@Composable
private fun PerformanceBenchmarkResults(
    state: ChatUiState,
    report: PerformanceBenchmark,
    onPlay: (InferenceBackend) -> Unit,
    onStop: () -> Unit,
    onChoose: (InferenceBackend) -> Unit,
) {
    val activeSince = report.measurements.firstNotNullOfOrNull { it.startedMillis }
    val now by produceState(System.nanoTime() / 1_000_000, activeSince) {
        while (activeSince != null) {
            value = System.nanoTime() / 1_000_000
            delay(100)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val showSelection = state.manualBenchmarkChoice != null || report.priority != null ||
            report.showSelection(now) || (activeSince == null && state.benchmarkSelection != null &&
                (state.modelStartup == ModelStartup.Ready || report.finished))
        val selected = state.benchmarkSelection.takeIf { showSelection }
        if (showSelection) {
            Text("Выбран: ${selected?.displayName ?: "определяется…"}",
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (report.modelName.isNotEmpty()) Text(report.displayModelName, style = MaterialTheme.typography.bodySmall)
        Text("Доступные вычислительные мощности:", style = MaterialTheme.typography.titleSmall)
        when {
            !report.compatibilityChecked -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Проверка совместимости с вашим устройством", Modifier.weight(1f, fill = false))
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
            report.measurements.isEmpty() -> Text("Доступных режимов нет")
            report.modelName.isEmpty() -> Text(report.measurements.joinToString(" · ") { it.backend.displayName })
            else -> for (row in report.measurements) {
                HorizontalDivider()
                BenchmarkRow(row, now, selected == row.backend, state.canTestModel,
                    !state.savingBenchmark && state.modelState !is ModelState.Importing, onPlay, onStop, onChoose)
            }
        }
    }
}

@Composable
private fun BenchmarkRow(
    row: BackendMeasurement,
    now: Long,
    selected: Boolean,
    canPlay: Boolean,
    canChoose: Boolean,
    onPlay: (InferenceBackend) -> Unit,
    onStop: () -> Unit,
    onChoose: (InferenceBackend) -> Unit,
) {
    val phase = when (row.phase) {
        BenchmarkPhase.WAITING -> "В очереди"
        BenchmarkPhase.CHECKING -> "Подготовка"
        BenchmarkPhase.LOADING -> "Загружаем модель"
        BenchmarkPhase.GENERATING -> "Ожидаем ответ"
        BenchmarkPhase.ANSWERED -> "Ответ получен"
        BenchmarkPhase.SKIPPED -> "Без результата"
    }
    val running = row.startedMillis != null
    val name = row.backend.displayName
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val blue = if (light) Color(0xFF1565C0) else Color(0xFF90CAF9)
    val green = if (light) Color(0xFF22733C) else Color(0xFF83DA99)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$name · $phase", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        IconButton(enabled = running || canPlay, onClick = { if (running) onStop() else onPlay(row.backend) }) {
            Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                contentDescription = if (running) "Остановить тест $name" else "Тестировать $name",
                tint = if (running || canPlay) blue else blue.copy(alpha = 0.38f))
        }
        RadioButton(
            modifier = Modifier.semantics { contentDescription = "Выбрать мощность $name" },
            selected = selected, enabled = canChoose, onClick = { onChoose(row.backend) },
            colors = RadioButtonDefaults.colors(selectedColor = green, unselectedColor = blue),
        )
    }
    row.startedMillis?.let { started ->
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Прошло ${durationText((now - started).coerceAtLeast(0))}", style = MaterialTheme.typography.bodySmall)
    }
    val timings = listOfNotNull(
        row.loadMillis?.let { "Загрузка ${durationText(it)}" },
        row.answerMillis?.let { "Запрос ${durationText(it)}" },
    )
    if (timings.isNotEmpty()) Text(timings.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    if (row.answer.isNotBlank()) Text(row.answer, style = MaterialTheme.typography.bodySmall)
}

private fun durationText(millis: Long) = String.format(Locale.forLanguageTag("ru"), "%.1f с", millis / 1000.0)
