package com.example.aiassistent1.presentation.ui

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.domain.model.ModelAllocationException
import com.example.aiassistent1.domain.model.ModelAllocationFailure
import com.example.aiassistent1.domain.model.StoredModel
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.InferenceExecution
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.ModelParameterProfiles
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ModelStartupDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun computeLabelIsCenteredBelowTitleAndFollowsCurrentLoad() {
        val name = "model.gguf"
        val state = mutableStateOf(ChatUiState(selectedModel = name, modelAvailability = ModelAvailability.Available,
            areModelParamsLoaded = true, modelProfiles = ModelParameterProfiles(
                chat = GenerationParams(computeMode = ComputeMode.CPU))))
        val execution = mutableStateOf(InferenceExecution())
        compose.setContent {
            MaterialTheme {
                ModelStartupDialog(state.value, onStart = {}, onSelect = {}, onDelete = {}, onImport = {},
                    execution = execution.value)
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Выбран: CPU").fetchSemanticsNodes().isNotEmpty() }
        val cpu = compose.onNodeWithText("Выбран: CPU").assertIsDisplayed()
        val bounds = cpu.fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("ИИ не запущен").fetchSemanticsNode().boundsInRoot
        val dialog = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        val hint = compose.onNodeWithText("Первый запуск может занять до минуты.").fetchSemanticsNode().boundsInRoot
        assertTrue(title.bottom <= bounds.top && bounds.bottom <= hint.top)
        assertEquals(dialog.center.x, bounds.center.x, 1f)
        val layouts = mutableListOf<TextLayoutResult>()
        cpu.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        assertEquals(TextAlign.Center, layouts.single().layoutInput.style.textAlign)
        compose.runOnIdle {
            state.value = state.value.copy(modelStartup = ModelStartup.Loading(name), modelState = ModelState.Loading,
                modelProfiles = ModelParameterProfiles())
            execution.value = InferenceExecution(modelName = name, checkingGpu = true)
        }
        val gpu = compose.onNodeWithText("Выбран: GPU").assertIsDisplayed()
        assertEquals(bounds, gpu.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { execution.value = InferenceExecution(modelName = name, checkingGpu = false) }
        cpu.assertIsDisplayed()
        compose.runOnIdle {
            state.value = state.value.copy(modelStartup = ModelStartup.Idle, modelState = ModelState.Importing(0.4f))
        }
        compose.onNodeWithText("Импортируем модель").assertIsDisplayed()
        cpu.assertDoesNotExist()
        gpu.assertDoesNotExist()
    }

    @Test fun allocationFailureDuringSettingsWaitsUntilDismissalAndAllowsRetry() {
        val message = requireNotNull(ModelAllocationException(ModelAllocationFailure.INSUFFICIENT_MEMORY, null).message)
        val state = mutableStateOf(ChatUiState(selectedModel = "model.gguf", modelAvailability = ModelAvailability.Available,
            modelStartup = ModelStartup.Loading("model.gguf")))
        var starts = 0
        compose.setContent {
            MaterialTheme {
                ModelStartupDialog(state.value, onStart = { starts++ }, onSelect = {}, onDelete = {}, onImport = {})
            }
        }
        compose.onNodeWithContentDescription("Закрыть окно запуска ИИ").performClick()
        compose.runOnIdle { state.value = state.value.copy(showModelSettings = true) }
        compose.runOnIdle { state.value = state.value.copy(modelStartup = ModelStartup.Failed(message)) }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { state.value = state.value.copy(showModelSettings = false) }
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.onNodeWithText("Запустить").performClick()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun liveStagesReplaceOneAnotherAndDoNotReopenADismissedDialog() {
        val request = ModelStartup.Loading("model.gguf")
        val state = mutableStateOf(ChatUiState(selectedModel = request.fileName, modelStartup = request,
            modelAvailability = ModelAvailability.Available))
        compose.setContent {
            MaterialTheme {
                ModelStartupDialog(state.value, onStart = {}, onSelect = {}, onDelete = {}, onImport = {})
            }
        }
        fun show(stage: ModelLoadStage) {
            compose.runOnIdle { state.value = state.value.copy(modelStartup = request.copy(stage = stage)) }
        }
        val hint = compose.onNodeWithText("Первый запуск может занять до минуты.")
        val initial = compose.onNodeWithText("Инициализация ИИ…")
        val hintBounds = hint.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val line = initial.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(hintBounds.bottom <= line.top)
        val bounds = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        for ((stage, label) in listOf(
            ModelLoadStage.PREPARING_GPU to "Подготовка графического процессора…",
            ModelLoadStage.LOADING_MODEL to "Загрузка модели…",
            ModelLoadStage.CREATING_CACHE to "Создание кэша…",
            ModelLoadStage.PREPARING_CONTEXT to "Подготовка контекста…",
            ModelLoadStage.VERIFYING to "Проверка готовности ИИ…",
            ModelLoadStage.SAVING_CACHE to "Сохранение кэша…",
        )) {
            show(stage)
            compose.onNodeWithText(label).assertIsDisplayed()
            initial.assertDoesNotExist()
            assertEquals(bounds, compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot)
        }
        compose.runOnIdle { state.value = state.value.copy(modelStartedBefore = true, modelStartup = ModelStartup.Idle) }
        hint.assertDoesNotExist()
        compose.onNodeWithText("Запустить").assertIsDisplayed()
        show(ModelLoadStage.LOADING_CACHE)
        hint.assertDoesNotExist()
        compose.onNodeWithText("Загрузка кэша…").assertIsDisplayed()
        show(ModelLoadStage.CREATING_CACHE)
        compose.onNodeWithText("Загрузка кэша…").assertDoesNotExist()
        compose.onNodeWithText("Создание кэша…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть окно запуска ИИ").performClick()
        show(ModelLoadStage.VERIFYING)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun systemRefusalOffersCancellationThenManualRetry() {
        val state = mutableStateOf(ChatUiState(selectedModel = "model.gguf", modelAvailability = ModelAvailability.Available,
            modelStartup = ModelStartup.Loading("model.gguf", waitingForWorker = true,
                retryAtElapsedMillis = SystemClock.elapsedRealtime() + 30_000)))
        var cancelled = 0
        var starts = 0
        compose.setContent {
            MaterialTheme {
                ModelStartupDialog(state.value, onStart = { starts++ }, onSelect = {}, onDelete = {}, onImport = {},
                    onCancelWait = { cancelled++; state.value = state.value.copy(modelStartup = ModelStartup.Idle) })
            }
        }
        compose.onNodeWithText("Android временно ограничил запуск модели.").assertIsDisplayed()
        compose.onNodeWithText("Ожидание запуска ИИ…").assertIsDisplayed()
        val countdown = compose.onNodeWithText("Повторим попытку автоматически через ", substring = true)
        countdown.assertIsDisplayed()
        compose.onNodeWithText("Запустить").assertDoesNotExist()
        compose.onNodeWithText("Отменить").performClick()
        compose.onNodeWithText("Запустить").assertIsDisplayed()
        countdown.assertDoesNotExist()
        compose.onNodeWithText("Android временно ограничил запуск модели.").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(modelStartup = ModelStartup.StartDeclined) }
        compose.onNodeWithText("Android временно ограничил запуск модели. Попробуйте позже.").assertIsDisplayed()
        countdown.assertDoesNotExist()
        compose.onNodeWithText("Запустить").performClick()
        compose.runOnIdle { assertEquals(1, cancelled); assertEquals(1, starts) }
    }

    @Test fun countdownFollowsDeadlineAndShowsWhenRetryStarts() {
        val clock = compose.mainClock
        val now = { clock.currentTime }
        val waiting = ModelStartup.Loading("model.gguf", waitingForWorker = true)
        val state = ChatUiState(selectedModel = waiting.fileName, modelAvailability = ModelAvailability.Available)
        val startup = mutableStateOf(waiting.copy(retryAtElapsedMillis = now() + 61_000))
        val prefix = "Повторим попытку автоматически через "

        fun show(next: ModelStartup.Loading) {
            compose.runOnIdle { startup.value = next }
            clock.advanceTimeByFrame()
        }

        clock.autoAdvance = false
        try {
            compose.setContent {
                MaterialTheme {
                    ModelStartupDialog(
                        state.copy(modelStartup = startup.value), onStart = {}, onSelect = {},
                        onDelete = {}, onImport = {}, elapsedMillis = now,
                    )
                }
            }
            clock.advanceTimeByFrame()
            compose.onNodeWithText(prefix + "01:01").assertIsDisplayed()
            clock.advanceTimeBy(1_050)
            compose.onNodeWithText(prefix + "01:00").assertIsDisplayed()
            clock.advanceTimeBy(1_000)
            compose.onNodeWithText(prefix + "00:59").assertIsDisplayed()

            show(waiting.copy(retryAtElapsedMillis = now() + 950))
            compose.onNodeWithText(prefix + "00:01").assertIsDisplayed()
            clock.advanceTimeBy(1_100)
            compose.onNodeWithText(prefix, substring = true).assertDoesNotExist()
            show(waiting)
            compose.onNodeWithText("Пробуем запустить ИИ…").assertIsDisplayed()
            compose.onNodeWithText("Ожидание запуска ИИ…").assertDoesNotExist()

            show(waiting.copy(retryAtElapsedMillis = now() + 120_000))
            compose.onNodeWithText(prefix + "02:00").assertIsDisplayed()
            compose.onNodeWithContentDescription("Закрыть окно запуска ИИ").performSemanticsAction(SemanticsActions.OnClick)
            clock.advanceTimeByFrame()
            show(waiting.copy(retryAtElapsedMillis = now() + 5_000))
            compose.onAllNodes(isDialog()).assertCountEquals(0)
        } finally {
            clock.autoAdvance = true
        }
    }

    @Test fun selectedModelStartsOnceAndOnlyReadinessClosesTheDialog() {
        val model = StoredModel("calendar-assistant-v12.67-Qwen3-0.6B-Q8_0.gguf", 639_442_784L)
        val other = StoredModel("Other-1.5B.GGUF", 1_500_000_000L)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelLabel = "Qwen3-06B ${Formatter.formatShortFileSize(context, model.sizeBytes)}"
        val otherLabel = "Other-1.5B ${Formatter.formatShortFileSize(context, other.sizeBytes)}"
        val state = mutableStateOf(ChatUiState(modelAvailability = ModelAvailability.Available,
            availableModels = listOf(other, model)))
        var starts = 0
        compose.setContent {
            MaterialTheme {
                ModelStartupDialog(state.value, onStart = {
                    starts++
                    state.value = state.value.copy(modelStartup = ModelStartup.Loading(state.value.selectedModel))
                }, onSelect = {
                    state.value = state.value.copy(selectedModel = it, modelAvailability = ModelAvailability.Available)
                }, onDelete = {}, onImport = {})
            }
        }
        val hint = compose.onNodeWithText("Первый запуск может занять до минуты.")
        hint.assertIsDisplayed()
        val chooseButton = compose.onNodeWithText("Выбрать модель").assertIsDisplayed()
        val startButton = compose.onNodeWithText("Запустить").assertIsDisplayed()
        val left = chooseButton.fetchSemanticsNode().boundsInRoot
        val right = startButton.fetchSemanticsNode().boundsInRoot
        assertTrue(left.right <= right.left)
        assertEquals(left.center.y, right.center.y, 1f)
        for (label in listOf("Выбрать модель", "Запустить")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            assertEquals(label, 1, layout.lineCount)
            assertFalse(label, layout.hasVisualOverflow)
        }
        startButton.performClick()
        compose.onNodeWithText(other.displayName).performClick()
        compose.onNodeWithText("Выбрана модель:\n$otherLabel").assertIsDisplayed()
        chooseButton.performClick()
        compose.onNodeWithText(model.displayName).performClick()
        val selected = compose.onNodeWithText("Выбрана модель:\n$modelLabel").assertIsDisplayed()
        val memory = compose.onNodeWithText("Доступно оперативной памяти:\n", substring = true).assertIsDisplayed()
        for (node in listOf(selected, memory)) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            assertEquals(TextAlign.Center, layout.layoutInput.style.textAlign)
            assertTrue(layout.layoutInput.text.text.substringAfter('\n').isNotBlank())
        }
        val hintBounds = hint.fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("ИИ не запущен")
        val titleBounds = title.fetchSemanticsNode().boundsInRoot
        val selectedBounds = selected.fetchSemanticsNode().boundsInRoot
        val memoryBounds = memory.fetchSemanticsNode().boundsInRoot
        assertEquals(memoryBounds.center.x, selectedBounds.center.x, 1f)
        assertTrue(selectedBounds.bottom <= memoryBounds.top)
        val buttonBounds = startButton.fetchSemanticsNode().boundsInRoot
        val dialogBounds = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        assertTrue(titleBounds.bottom <= hintBounds.top)
        assertTrue(hintBounds.bottom <= selectedBounds.top)
        startButton.performClick()
        title.assertIsDisplayed()
        hint.assertIsDisplayed()
        selected.assertIsDisplayed()
        startButton.assertDoesNotExist()
        chooseButton.assertDoesNotExist()
        val progress = compose.onNode(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        ))
        progress.assertIsDisplayed()
        val progressBounds = progress.fetchSemanticsNode().boundsInRoot
        assertTrue(progressBounds.top >= buttonBounds.top)
        assertTrue(progressBounds.bottom <= buttonBounds.bottom)
        assertEquals(buttonBounds.center.y, progressBounds.center.y, 1f)
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        assertEquals(dialogBounds, compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot)
        assertEquals(titleBounds, title.fetchSemanticsNode().boundsInRoot)
        assertEquals(hintBounds, hint.fetchSemanticsNode().boundsInRoot)
        assertEquals(selectedBounds, selected.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals(1, starts)
            state.value = state.value.copy(selectedModel = other.fileName)
        }
        selected.assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(modelStartup = ModelStartup.Failed("Ошибка чтения GGUF")) }
        compose.onNodeWithText("Ошибка чтения GGUF").assertIsDisplayed()
        startButton.performClick()
        compose.onNodeWithText("Выбрана модель:\n$otherLabel").assertIsDisplayed()
        progress.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, starts)
            state.value = state.value.copy(modelStartup = ModelStartup.Ready)
        }
        title.assertDoesNotExist()
        hint.assertDoesNotExist()
        chooseButton.assertDoesNotExist()
        progress.assertDoesNotExist()
    }
}
