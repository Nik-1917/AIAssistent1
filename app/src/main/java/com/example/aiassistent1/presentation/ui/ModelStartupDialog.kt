package com.example.aiassistent1.presentation.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.DeviceMemorySnapshot
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.InferenceExecution
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.StoredModel
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import com.example.aiassistent1.presentation.viewmodel.startupUsesGpu
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ModelStartupDialog(
    state: ChatUiState,
    onStart: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onImport: () -> Unit,
    onCancelWait: () -> Unit = {},
    onCancelComputeMode: () -> Unit = {},
    execution: InferenceExecution = InferenceExecution(),
    elapsedMillis: () -> Long = SystemClock::elapsedRealtime,
) {
    val startup = state.modelStartup
    val loading = startup as? ModelStartup.Loading
    val waiting = loading?.waitingForWorker == true && state.modelState != ModelState.Loading
    val retryAt = loading?.retryAtElapsedMillis
    // A progress event must not reopen a dialog closed by the user.
    val dialogState = loading?.copy(waitingForWorker = false, retryAtElapsedMillis = null,
        stage = ModelLoadStage.INITIALIZING) ?: startup
    var dismissed by rememberSaveable(dialogState, state.selectedModel, state.modelStartupDialogRequestId) {
        mutableStateOf(false)
    }
    val confirming = state.confirmingComputeMode
    if (state.showModelSettings || (startup == ModelStartup.Ready && !confirming) || state.isProcessing || dismissed ||
        state.modelAvailability != ModelAvailability.Available
    ) return
    val dismiss = {
        dismissed = true
        if (confirming) onCancelComputeMode()
    }
    val importing = state.modelState as? ModelState.Importing
    val fileName = loading?.fileName ?: state.selectedModel
    val modelLabel = startupModelLabel(LocalContext.current, fileName, state.availableModels)
    val isImporting = loading == null && importing != null
    val status = if (!isImporting && modelLabel.isNotBlank()) key(fileName) { rememberStartupStatus(state) } else null
    // During a load the worker identifies its target before allocating weights. Ignore old runs.
    val useGpu = if (status != null && loading != null && state.modelState == ModelState.Loading &&
        execution.modelName == fileName && execution.backend == null) execution.checkingGpu else status?.useGpu
    var choosing by rememberSaveable { mutableStateOf(false) }
    var actionRowHeightPx by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ModelDialogTitle(
                    if (isImporting) "Импортируем модель" else "ИИ не запущен",
                    "Закрыть окно запуска ИИ",
                    onClose = dismiss,
                )
                if (!isImporting && modelLabel.isNotBlank()) Text(
                    text = when {
                        confirming && state.pendingComputeMode == ComputeMode.AUTO -> "Выбран: Авто"
                        confirming -> "Выбран: CPU"
                        useGpu == true -> "Выбран: GPU"
                        useGpu == false -> "Выбран: CPU"
                        else -> "" // Reserve the line while settings and the first RAM sample arrive.
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
        text = {
            val width = Modifier.fillMaxWidth()
            Column(
                modifier = width.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    loading == null && importing != null -> LinearProgressIndicator(
                        progress = { importing.progress }, modifier = Modifier.fillMaxWidth(),
                    )
                    else -> {
                        when {
                            retryAt != null -> {
                                Text("Android временно ограничил запуск модели.")
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Ожидание запуска ИИ…")
                                    ModelRetryCountdown(retryAt, elapsedMillis)
                                }
                            }
                            waiting && loading.stage == ModelLoadStage.INITIALIZING -> Text("Пробуем запустить ИИ…")
                            startup == ModelStartup.StartDeclined -> Text("Android временно ограничил запуск модели. Попробуйте позже.")
                            else -> ModelLoadStatus(state.modelStartedBefore, loading?.stage)
                        }
                        if (modelLabel.isNotBlank()) {
                            Text(
                                text = "Выбрана модель:\n$modelLabel",
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                            )
                            ModelStartupMemoryStatus(status?.memoryText)
                        }
                        if (startup is ModelStartup.Failed) {
                            Text(
                                startup.message,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (waiting) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                    TextButton(onClick = onCancelWait) { Text("Отменить") }
                }
            } else if (loading != null) {
                val actionHeight = with(LocalDensity.current) { actionRowHeightPx.toDp() }.coerceAtLeast(48.dp)
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Запуск модели" },
                    )
                }
            } else if (importing == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().onSizeChanged { actionRowHeightPx = it.height },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (confirming) {
                        TextButton(onClick = dismiss) { Text("Отменить") }
                    } else Box(Modifier.weight(1.5f, fill = false)) {
                        TextButton(
                            onClick = { choosing = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(start = 0.dp, top = 4.dp, end = 8.dp, bottom = 4.dp),
                        ) {
                            Text("Выбрать модель", maxLines = 1, autoSize = actionLabelSize)
                        }
                        ModelPickerMenu(
                            expanded = choosing, onDismiss = { choosing = false }, modelState = state.modelState,
                            selectedModel = state.selectedModel, availableModels = state.availableModels,
                            onSelectModel = onSelect, onDeleteModel = onDelete, onLoadModel = onImport,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                        enabled = state.modelAvailability != ModelAvailability.Checking,
                        onClick = { if (state.selectedModel.isNotBlank()) onStart() else choosing = true },
                        contentPadding = actionPadding,
                    ) {
                        Text("Запустить", maxLines = 1, autoSize = actionLabelSize)
                    }
                }
            }
        },
    )
}

@Composable
private fun ModelLoadStatus(startedBefore: Boolean, stage: ModelLoadStage?) {
    val style = MaterialTheme.typography.bodyMedium
    // Reserve one line so replacing the buttons with progress doesn't move the model label.
    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!startedBefore) Text("Первый запуск может занять до минуты.")
        Box(Modifier.fillMaxWidth().heightIn(min = lineHeight)) {
            if (stage != null) Text(
                text = when (stage) {
                    ModelLoadStage.INITIALIZING -> "Инициализация ИИ…"
                    ModelLoadStage.PREPARING_GPU -> "Подготовка графического процессора…"
                    ModelLoadStage.LOADING_MODEL -> "Загрузка модели…"
                    ModelLoadStage.PREPARING_CONTEXT -> "Подготовка контекста…"
                    ModelLoadStage.VERIFYING -> "Проверка готовности ИИ…"
                    ModelLoadStage.LOADING_CACHE -> "Загрузка кэша…"
                    ModelLoadStage.CREATING_CACHE -> "Создание кэша…"
                    ModelLoadStage.SAVING_CACHE -> "Сохранение кэша…"
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = style, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp),
            )
        }
    }
}

private data class StartupStatus(val memoryText: String?, val useGpu: Boolean?)

@Composable
private fun rememberStartupStatus(state: ChatUiState): StartupStatus? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(state)
    val status by produceState<StartupStatus?>(null, context, lifecycle, state.areModelParamsLoaded) {
        val manager = context.getSystemService(ActivityManager::class.java)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val ui = current
                // Don't count the model's own allocations against its pre-load estimate.
                val frozen = value?.useGpu.takeIf { ui.modelStartup is ModelStartup.Loading }
                value = withContext(Dispatchers.IO) {
                    val memory = try {
                        val info = ActivityManager.MemoryInfo()
                        manager?.getMemoryInfo(info)
                        if (info.totalMem > 0 && info.availMem in 0..info.totalMem) {
                            DeviceMemorySnapshot(info.totalMem, info.availMem, info.threshold, info.lowMemory,
                                is64Bit = Process.is64Bit())
                        } else null
                    } catch (_: RuntimeException) {
                        null
                    }
                    val text = memory?.let {
                        String.format(Locale.ROOT, "%.1f\u00a0ГБ\u00a0из\u00a0%.1f\u00a0ГБ",
                            it.availableBytes / 1_000_000_000.0, it.totalBytes / 1_000_000_000.0)
                    }
                    StartupStatus(text, frozen ?: ui.startupUsesGpu(memory))
                }
                delay(1_000L)
            }
        }
    }
    return status
}

@Composable
private fun ModelStartupMemoryStatus(memoryText: String?) {
    Text(
        text = "Доступно оперативной памяти:\n${memoryText ?: "нет данных"}",
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ModelRetryCountdown(retryAt: Long, elapsedMillis: () -> Long) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember(retryAt, elapsedMillis) { mutableLongStateOf(elapsedMillis()) }
    LaunchedEffect(retryAt, elapsedMillis, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = elapsedMillis()
                val remaining = retryAt - now
                if (remaining <= 0L) break
                // Sleep until the displayed second changes, even after a late frame or a return from Home.
                delay((remaining - 1) % 1_000 + 1)
            }
        }
    }
    val remaining = retryAt - now
    if (remaining <= 0L) return
    val seconds = (remaining + 999) / 1_000
    val time = "%02d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
    Text(buildAnnotatedString {
        append("Повторим попытку автоматически через ")
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(time) }
    }, style = MaterialTheme.typography.bodyMedium)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ModelDialogTitle(
    title: String,
    closeDescription: String,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    fontSize: TextUnit = TextUnit.Unspecified,
    onClose: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = verticalAlignment) {
        Text(title, Modifier.weight(1f), fontSize = fontSize)
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = closeDescription, modifier = Modifier.size(24.dp))
            }
        }
    }
}

private val actionPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
private val actionLabelSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp)
private val qwen3PointSixBName = Regex("""(?:^|[-_ ])Qwen3-0\.?6B(?:$|[-_ ])""", RegexOption.IGNORE_CASE)

private fun startupModelLabel(context: Context, fileName: String, models: List<StoredModel>): String {
    val model = models.firstOrNull { it.fileName == fileName }
    val fileStem = model?.displayName ?: fileName.substringBeforeLast('.')
    val name = if (qwen3PointSixBName.containsMatchIn(fileStem)) "Qwen3-06B" else fileStem
    return if (model == null) name else "$name ${Formatter.formatShortFileSize(context, model.sizeBytes)}"
}
