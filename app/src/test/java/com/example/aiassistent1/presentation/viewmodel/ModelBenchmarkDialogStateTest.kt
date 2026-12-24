package com.example.aiassistent1.presentation.viewmodel

import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelBenchmarkDialogStateTest {
    private val file = "selected.gguf"
    private val report = PerformanceBenchmark(file).withCandidates(listOf(InferenceBackend.CPU))
    private val ready = ChatUiState(
        selectedModel = file, modelAvailability = ModelAvailability.Available, modelStartup = ModelStartup.Ready,
        benchmarkResolved = true, performanceBenchmark = report, showPerformanceBenchmark = true,
    )

    @Test fun pendingBenchmarkWaitsForSettingsToClose() {
        val settings = ready.copy(showModelSettings = true)
        assertFalse(settings.shouldShowPerformanceBenchmark)
        assertTrue(settings.canOpenPerformanceBenchmark)
        assertTrue(settings.copy(showModelSettings = false).shouldShowPerformanceBenchmark)
    }

    @Test fun confirmingKeepsTheTestVisibleWhileTheChosenBackendStarts() {
        val switching = ready.copy(savingBenchmark = true, modelStartup = ModelStartup.Loading(file))
        assertTrue(switching.shouldShowPerformanceBenchmark)
        assertFalse(switching.canTestModel)
        assertFalse(switching.canOpenPerformanceBenchmark)
        assertFalse(switching.copy(modelStartup = ModelStartup.Loading("other.gguf")).shouldShowPerformanceBenchmark)
        assertFalse(switching.copy(modelStartup = ModelStartup.Failed("load failed")).shouldShowPerformanceBenchmark)
    }

    @Test fun unavailableFilesAndReportsCannotOpenOrRunTests() {
        for (state in listOf(
            ready.copy(modelAvailability = ModelAvailability.Checking),
            ready.copy(modelAvailability = ModelAvailability.Missing),
            ready.copy(modelState = ModelState.Importing(0.5f)),
            ready.copy(benchmarkResolved = false),
            ready.copy(selectedModel = "", performanceBenchmark = PerformanceBenchmark()),
            ready.copy(performanceBenchmark = PerformanceBenchmark()),
            ready.copy(selectedModel = "another.gguf"),
            ready.copy(benchmarkDraft = report.copy(modelName = "previous.gguf")),
        )) {
            assertFalse(state.canOpenPerformanceBenchmark)
            assertFalse(state.shouldShowPerformanceBenchmark)
            assertFalse(state.canTestModel)
        }
    }

    @Test fun anExplicitRequestWaitsForStartupAndKeepsAnOngoingTrialVisible() {
        for (startup in listOf(ModelStartup.Idle, ModelStartup.StartDeclined, ModelStartup.Failed("load failed"))) {
            val idle = ready.copy(modelStartup = startup)
            assertTrue(idle.canOpenPerformanceBenchmark)
            assertFalse(idle.shouldShowPerformanceBenchmark)
        }
        val loading = ready.copy(modelStartup = ModelStartup.Loading(file))
        assertFalse(loading.canOpenPerformanceBenchmark)
        assertFalse(loading.shouldShowPerformanceBenchmark)
        assertTrue(ready.shouldShowPerformanceBenchmark)
        assertTrue(ready.canTestModel)

        val running = ready.copy(modelStartup = ModelStartup.Loading(file, forBenchmark = true))
        assertTrue(running.shouldShowPerformanceBenchmark)
        assertFalse(running.canTestModel)
        assertFalse(running.copy(modelStartup = ModelStartup.Loading("previous.gguf", true)).shouldShowPerformanceBenchmark)

        val confirmed = ready.copy(performanceBenchmark = report.copy(priority = InferenceBackend.CPU),
            showPerformanceBenchmark = false)
        assertFalse(confirmed.needsPerformanceBenchmark)
        assertFalse(confirmed.shouldShowPerformanceBenchmark)
        assertTrue(confirmed.canOpenPerformanceBenchmark)
    }
}
