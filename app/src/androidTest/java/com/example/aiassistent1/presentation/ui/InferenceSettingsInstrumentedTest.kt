package com.example.aiassistent1.presentation.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.aiassistent1.domain.model.*
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InferenceSettingsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstSetupOffersModelAfterDiscoveryAndShowsInterimAndFinalResults() {
        val report = mutableStateOf(PerformanceBenchmark())
        var picked = false
        var closed = 0
        compose.setContent { MaterialTheme {
            PerformanceBenchmarkDialog(ChatUiState(modelAvailability = ModelAvailability.Missing), report.value,
                {}, {}, {}, { picked = true }, { closed++ }, {})
        } }
        compose.onNodeWithText("Проверка совместимости с вашим устройством").assertIsDisplayed()
        compose.onNodeWithText("Выбрать модель").assertDoesNotExist()
        compose.onNodeWithContentDescription("Закрыть окно теста").performClick()
        compose.runOnIdle {
            report.value = report.value.withCandidates(listOf(InferenceBackend.CPU, InferenceBackend.VULKAN))
        }
        compose.onNodeWithText("CPU · Vulkan").assertIsDisplayed()
        compose.onNodeWithText("OpenCL", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Выбрать модель").performClick()
        compose.runOnIdle {
            report.value = report.value.copy(modelName = "calendar-assistant-v12.67-Qwen3-0.6B-Q4_K_M.gguf")
                .withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, 800, 20_040, "Hello!"))
                .withMeasurement(BackendMeasurement(InferenceBackend.VULKAN, BenchmarkPhase.GENERATING, 900,
                    startedMillis = System.nanoTime() / 1_000_000 - 15_000))
        }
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
        compose.onNodeWithText("Готово").performClick()
        compose.runOnIdle { assertEquals(true, picked); assertEquals(2, closed) }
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
    }
}
