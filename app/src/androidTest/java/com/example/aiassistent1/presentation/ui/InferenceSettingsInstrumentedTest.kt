package com.example.aiassistent1.presentation.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.aiassistent1.domain.model.*
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InferenceSettingsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstSetupWaitsForLaunchAndExplicitTestBeforeShowingResults() {
        val report = mutableStateOf(PerformanceBenchmark())
        val file = "calendar-assistant-v12.67-Qwen3-0.6B-Q4_K_M.gguf"
        val state = mutableStateOf(ChatUiState(modelAvailability = ModelAvailability.Missing, showPerformanceBenchmark = true))
        var picked = false
        var starts = 0
        var closed = 0
        var confirmed = 0
        compose.setContent { MaterialTheme {
            PerformanceBenchmarkDialog(state.value.copy(performanceBenchmark = report.value),
                { starts++ }, {}, {}, { picked = true }, { confirmed++ }, {}, { closed++ }, {}, {}, {})
        } }
        val title = compose.onNodeWithText("Тест производительности").fetchSemanticsNode().boundsInRoot
        val close = compose.onNodeWithContentDescription("Закрыть окно теста")
        assertEquals(title.top, close.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("Проверка совместимости с вашим устройством").assertIsDisplayed()
        compose.onNodeWithText("Выбрать модель").assertDoesNotExist()
        compose.onNodeWithText("Тестировать").assertDoesNotExist()
        close.performClick()
        compose.runOnIdle {
            report.value = report.value.withCandidates(listOf(InferenceBackend.CPU, InferenceBackend.VULKAN))
        }
        compose.onNodeWithText("CPU · Vulkan").assertIsDisplayed()
        compose.onNodeWithText("OpenCL", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Выбрать модель").performClick()
        compose.runOnIdle {
            assertEquals(true, picked)
            report.value = report.value.copy(modelName = file)
            state.value = state.value.copy(selectedModel = file, modelAvailability = ModelAvailability.Available,
                modelStartup = ModelStartup.Loading(file))
            assertEquals(true, state.value.copy(performanceBenchmark = report.value).needsModelLaunchBeforeBenchmark)
        }
        compose.onNodeWithText("Тестировать").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(modelStartup = ModelStartup.Ready) }
        compose.onNodeWithText("Тестировать").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, starts)
            // A saved checkpoint must also wait for a button press when its model becomes ready again.
            report.value = report.value.copy(modelName = file)
                .withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, 800, 20_040, "Hello!"))
        }
        compose.runOnIdle { assertEquals(0, starts) }
        compose.onNodeWithText("Тестировать").performClick()
        compose.runOnIdle {
            assertEquals(1, starts)
            state.value = state.value.copy(modelStartup = ModelStartup.Loading(file, forBenchmark = true))
            report.value = report.value.withMeasurement(BackendMeasurement(InferenceBackend.VULKAN,
                BenchmarkPhase.GENERATING, 900, startedMillis = System.nanoTime() / 1_000_000 - 15_000))
        }
        compose.onNodeWithText("Тестировать").assertDoesNotExist()
        compose.onNodeWithText("Выбран: CPU").assertExists()
        compose.onNodeWithText("Vulkan · Ожидаем ответ").assertExists()
        compose.onNodeWithText("Qwen3-0.6B-Q4_K_M").assertExists()
        compose.onNodeWithText("Загрузка 0,8 с · Запрос 20,0 с").assertExists()
        compose.onNodeWithText("Лимит", substring = true, ignoreCase = true).assertDoesNotExist()
        compose.runOnIdle {
            report.value = report.value.withMeasurement(BackendMeasurement(InferenceBackend.VULKAN,
                BenchmarkPhase.ANSWERED, 900, 15_350, "Hello!"))
        }
        compose.onNodeWithText("Выбран: Vulkan").assertExists()
        compose.onNodeWithText("Готово").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(modelStartup = ModelStartup.Ready) }
        compose.onNodeWithText("Готово").performClick()
        compose.runOnIdle {
            assertEquals(1, starts)
            assertEquals(1, closed)
            assertEquals(1, confirmed)
        }
    }

    @Test fun rowButtonsRunOnlyTheRequestedDeviceAndManualChoiceOverridesTheFastest() {
        val report = PerformanceBenchmark("a.gguf").withCandidates(InferenceBackend.entries)
            .withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, 100, 500))
        val state = mutableStateOf(ChatUiState(performanceBenchmark = report, showPerformanceBenchmark = true,
            selectedModel = "a.gguf", modelAvailability = ModelAvailability.Available, modelStartup = ModelStartup.Ready))
        var started: InferenceBackend? = null
        var stopped = false
        var saved: InferenceBackend? = null
        compose.setContent { MaterialTheme {
            PerformanceBenchmarkDialog(state.value, onStart = { error("Unexpected full test") }, onSelect = {},
                onDelete = {}, onImport = {}, onCheckCompatibility = {}, onClose = {},
                onDone = { saved = state.value.benchmarkSelection },
                onPlay = { backend ->
                    started = backend
                    state.value = state.value.copy(modelStartup = ModelStartup.Loading("a.gguf", true),
                        benchmarkDraft = report.withMeasurement(BackendMeasurement(backend, BenchmarkPhase.GENERATING,
                            startedMillis = System.nanoTime() / 1_000_000)))
                },
                onStop = {
                    stopped = true
                    state.value = state.value.copy(modelStartup = ModelStartup.Ready, benchmarkDraft = null)
                },
                onChoose = { state.value = state.value.copy(manualBenchmarkChoice = it) })
        } }
        compose.onNodeWithContentDescription("Выбрать мощность CPU").assertIsSelected()
        compose.onNodeWithContentDescription("Тестировать Vulkan").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(InferenceBackend.VULKAN, started) }
        compose.onNodeWithContentDescription("Тестировать CPU").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Тестировать Vulkan").assertDoesNotExist()
        compose.onNodeWithContentDescription("Выбрать мощность OpenCL").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Остановить тест Vulkan").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Тестировать Vulkan").assertIsEnabled()
        compose.onNodeWithContentDescription("Выбрать мощность OpenCL").assertIsSelected()
        compose.onNodeWithContentDescription("Выбрать мощность CPU").assertIsNotSelected()
        compose.onNodeWithText("Выбран: OpenCL").assertExists()
        compose.runOnIdle { assertEquals(true, stopped); assertEquals(null, saved) }
        compose.onNodeWithText("Готово").performClick()
        compose.runOnIdle { assertEquals(InferenceBackend.OPENCL, saved) }
    }

    @Test fun gpuLabelUsesTheActualApiAndLayerCount() {
        val actual = mutableStateOf(InferenceExecution(backend = InferenceBackend.OPENCL,
            deviceName = "Adreno", offloadedLayers = 29, totalLayers = 29))
        compose.setContent { MaterialTheme {
            InferenceSettingsControls(ComputeMode.AUTO, {}, true, actual.value)
        } }
        compose.onNodeWithText("GPU · OpenCL").assertExists()
        compose.onNodeWithText("29 из 29").assertExists()
        compose.runOnIdle { actual.value = actual.value.copy(offloadedLayers = 1) }
        compose.onNodeWithText("GPU + CPU · OpenCL").assertExists()
        compose.runOnIdle { actual.value = actual.value.copy(backend = InferenceBackend.VULKAN) }
        compose.onNodeWithText("GPU + CPU · Vulkan").assertExists()
    }

    @Test fun computeInformationOpensFromItsOwnSettingsEntry() {
        var savedMode: ComputeMode? = null
        var opened = false
        val mode = mutableStateOf(ComputeMode.AUTO)
        compose.setContent {
            MaterialTheme {
                ModelSettingsDialog(
                    profiles = ModelParameterProfiles(
                        calendar = ModelProfile.CALENDAR.defaults.copy(computeMode = mode.value),
                        chat = ModelProfile.CHAT.defaults.copy(computeMode = mode.value)),
                    initialProfile = ModelProfile.CHAT, paramsLoaded = true,
                    hideCurrentMonth = true, onHideCurrentMonthChange = {},
                    hideCurrentYear = false, onHideCurrentYearChange = {}, smoothResponseEnabled = true,
                    dialogueModeEnabled = false, autoPlaybackEnabled = false, speechRate = 1f,
                    onDismiss = {}, onParamsChange = { _, _ -> error("Compute choice must not save a profile") },
                    onComputeModeChange = { savedMode = it; mode.value = it },
                    onOpenPerformanceBenchmark = { opened = true },
                    onSmoothResponseChange = {}, onDialogueModeChange = {}, onAutoPlaybackChange = {},
                    onSpeechRateChange = {},
                    inferenceExecution = InferenceExecution(backend = InferenceBackend.CPU,
                        modelName = "test.gguf", fallbackReason = "Тестовый отказ GPU"),
                )
            }
        }
        compose.onNodeWithText("Вычисления").performClick()
        compose.onNodeWithText("Календарь").assertDoesNotExist()
        compose.onNodeWithText("Чат и выжимки").assertDoesNotExist()
        compose.onNodeWithText("Вычислитель для следующих запросов").assertIsDisplayed()
        compose.onNodeWithText("Фактически используется").assertExists()
        compose.onNodeWithText("Тестовый отказ GPU").assertExists()
        compose.onNode(hasText("CPU") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(ComputeMode.CPU, savedMode) }
        compose.onNode(hasText("CPU") and hasClickAction()).assertIsSelected()
        compose.onNode(hasText("Авто") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(ComputeMode.AUTO, savedMode) }
        compose.onNodeWithText("Тест при первом запуске").assertDoesNotExist()
        compose.onNodeWithText("Выбран:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Тестирование мощностей").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, opened) }
    }
}
