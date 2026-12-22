package com.example.aiassistent1.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.example.aiassistent1.domain.interfaces.ModelWorkerStartDeclined
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.ModelState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelStartupControllerTest {
    private class Fixture(scope: TestScope, val saved: SavedStateHandle = SavedStateHandle()) {
        val ui = MutableStateFlow(ChatUiState(selectedModel = "a.gguf", benchmarkResolved = true,
            modelAvailability = ModelAvailability.Available))
        var attempts = 0
        var releases = 0
        var load: suspend () -> Unit = {}
        var release: suspend () -> Unit = {}
        lateinit var progress: (ModelLoadStage) -> Unit
        val controller = ModelStartupController(scope, ui, saved, { name, _, _, onStage ->
            assertEquals("a.gguf", name)
            progress = onStage
            attempts++
            load()
        }, { releases++; release() }, {}, { scope.testScheduler.currentTime })
        val status get() = ui.value.modelStartup
        fun start() = controller.start(ModelStartup.Loading("a.gguf"))
    }

    @Test fun stagesBelongOnlyToTheActiveLoadAndResumeStartsFresh() = runTest {
        val f = Fixture(this)
        val done = CompletableDeferred<Unit>()
        f.load = { done.await() }
        f.start(); runCurrent()
        val previous = f.progress
        previous(ModelLoadStage.LOADING_CACHE)
        assertEquals(ModelLoadStage.LOADING_CACHE, (f.status as ModelStartup.Loading).stage)
        f.controller.onBackgrounded(); runCurrent()
        f.controller.onForegrounded(); runCurrent()
        previous(ModelLoadStage.SAVING_CACHE)
        assertEquals(ModelLoadStage.INITIALIZING, (f.status as ModelStartup.Loading).stage)
        f.progress(ModelLoadStage.CREATING_CACHE)
        assertEquals(ModelLoadStage.CREATING_CACHE, (f.status as ModelStartup.Loading).stage)
        assertFalse(f.ui.value.modelStartedBefore)
        done.complete(Unit); runCurrent()
        f.progress(ModelLoadStage.SAVING_CACHE)
        assertEquals(ModelStartup.Ready, f.status)
        assertTrue(f.ui.value.modelStartedBefore)
    }

    @Test fun leaveHintReleasesOnceBeforeStopAndReturnKeepsManualStart() = runTest {
        val f = Fixture(this)
        repeat(5) {
            f.start(); runCurrent()
            assertEquals(ModelStartup.Ready, f.status)
            f.controller.onAppLeaving(); runCurrent()
            assertEquals(ModelStartup.Idle, f.status)
            assertEquals(it + 1, f.releases)
            f.controller.onBackgrounded(); runCurrent()
            f.controller.onForegrounded(); runCurrent()
            assertEquals(it + 1, f.releases)
            assertEquals(it + 1, f.attempts)
            assertEquals(ModelStartup.Idle, f.status)
        }
    }

    @Test fun leaveHintDuringLoadResumesOnceEvenWithoutStop() = runTest {
        val f = Fixture(this)
        val cleanup = CompletableDeferred<Unit>()
        f.release = { cleanup.await() }
        f.load = { if (f.attempts == 1) awaitCancellation() }
        f.start(); runCurrent()
        f.controller.onAppLeaving(); runCurrent()
        f.controller.onForegrounded(); runCurrent()
        assertEquals(1, f.releases)
        assertEquals(1, f.attempts)
        cleanup.complete(Unit); runCurrent()
        assertEquals(2, f.attempts)
        assertEquals(ModelStartup.Ready, f.status)
    }

    @Test fun leaveHintDoesNotInterruptActiveWorkOrStartWaitingForIt() = runTest {
        val f = Fixture(this)
        val ready = f.ui.value.copy(modelStartup = ModelStartup.Ready)
        for (state in listOf(
            ready.copy(isProcessing = true),
            ready.copy(isStopping = true),
            ready.copy(isVoiceMode = true),
            ready.copy(voiceDraft = VoiceDraftState(isRecording = true)),
            ready.copy(modelState = ModelState.Importing(0.5f)),
            ready.copy(modelStartup = ModelStartup.Loading("a.gguf", forBenchmark = true)),
            ready.copy(modelStartup = ModelStartup.Loading("a.gguf"), isVoiceMode = true),
        )) {
            f.ui.value = state
            f.controller.onAppLeaving(); runCurrent()
            assertFalse(f.controller.backgrounded)
            assertEquals(state, f.ui.value)
            f.ui.value = ready
            runCurrent()
            assertEquals(0, f.releases)
        }
    }

    @Test fun readyInBackgroundReturnsToManualStartAndWaitsForCleanup() = runTest {
        val f = Fixture(this)
        f.start(); runCurrent()
        assertEquals(ModelStartup.Ready, f.status)
        val cleanup = CompletableDeferred<Unit>()
        f.release = { cleanup.await() }
        f.controller.onBackgrounded(); runCurrent()
        assertEquals(ModelStartup.Idle, f.status)
        f.controller.onForegrounded(); runCurrent()
        assertEquals(1, f.attempts)
        f.start(); f.start(); runCurrent()
        assertEquals(1, f.attempts)
        cleanup.complete(Unit); runCurrent()
        assertEquals(2, f.attempts)
        assertEquals(ModelStartup.Ready, f.status)
        assertEquals(1, f.releases)
    }

    @Test fun interruptedStartWaitsForOldLoadAndResumesOnceAcrossRapidSwitches() = runTest {
        val f = Fixture(this)
        val oldCall = CompletableDeferred<Unit>()
        f.load = { if (f.attempts == 1) withContext(NonCancellable) {
            oldCall.await(); error("late result from the old worker")
        } }
        f.start(); runCurrent()
        repeat(3) {
            f.controller.onBackgrounded(); runCurrent()
            f.controller.onForegrounded(); runCurrent()
        }
        assertEquals(1, f.attempts)
        assertEquals(ModelStartup.Loading("a.gguf"), f.status)
        oldCall.complete(Unit); runCurrent()
        assertEquals(1, f.releases)
        assertEquals(2, f.attempts)
        assertEquals(ModelStartup.Ready, f.status)
    }

    @Test fun temporaryRefusalWaitsWithoutHoldingAnAttemptAndRetriesOnlyInForeground() = runTest {
        val f = Fixture(this)
        f.load = {
            val current = f.status as ModelStartup.Loading
            assertEquals(f.attempts > 1, current.waitingForWorker)
            assertNull(current.retryAtElapsedMillis)
            if (f.attempts <= 2) throw ModelWorkerStartDeclined()
        }
        f.start(); runCurrent()
        assertEquals(ModelStartup.Loading("a.gguf", waitingForWorker = true, retryAtElapsedMillis = 2_000L), f.status)
        advanceTimeBy(1_999); runCurrent()
        assertEquals(1, f.attempts)
        advanceTimeBy(1); runCurrent()
        assertEquals(2, f.attempts)
        assertEquals(7_000L, (f.status as ModelStartup.Loading).retryAtElapsedMillis)
        f.controller.onBackgrounded(); runCurrent()
        advanceTimeBy(600_000); runCurrent()
        assertEquals(2, f.attempts)
        f.controller.onForegrounded(); advanceUntilIdle()
        assertEquals(3, f.attempts)
        assertEquals(ModelStartup.Ready, f.status)
    }

    @Test fun retriesEndInManualStartAndRealErrorsAreNotRetried() = runTest {
        val f = Fixture(this)
        f.load = { throw ModelWorkerStartDeclined() }
        f.start(); advanceUntilIdle()
        assertEquals(10, f.attempts)
        assertEquals(ModelStartup.StartDeclined, f.status)
        f.load = { error("Ошибка чтения GGUF") }
        f.start(); advanceUntilIdle()
        assertEquals(11, f.attempts)
        assertEquals(ModelStartup.Failed("Ошибка чтения GGUF"), f.status)
        assertFalse(f.ui.value.modelStartedBefore)
    }

    @Test fun cancellingTheWaitAlsoForgetsRestoration() = runTest {
        val f = Fixture(this)
        f.load = { throw ModelWorkerStartDeclined() }
        f.start(); runCurrent()
        f.controller.cancelWait()
        advanceUntilIdle()
        assertEquals(ModelStartup.Idle, f.status)
        assertEquals(1, f.attempts)
        val restored = Fixture(this, f.saved)
        restored.controller.onForegrounded(); advanceUntilIdle()
        assertEquals(0, restored.attempts)
    }

    @Test fun quickReturnKeepsTheRemainingRetryDelay() = runTest {
        val f = Fixture(this)
        f.load = { if (f.attempts == 1) throw ModelWorkerStartDeclined() }
        f.start(); runCurrent()
        advanceTimeBy(500)
        f.controller.onAppLeaving(); runCurrent()
        assertEquals(1, f.releases)
        f.controller.onBackgrounded(); runCurrent()
        assertEquals(1, f.releases)
        advanceTimeBy(300)
        f.controller.onForegrounded(); runCurrent()
        assertEquals(1, f.attempts)
        assertEquals(2_000L, (f.status as ModelStartup.Loading).retryAtElapsedMillis)
        advanceTimeBy(1_200); runCurrent()
        assertEquals(2, f.attempts)
        assertEquals(ModelStartup.Ready, f.status)
    }

    @Test fun savedRequestRestoresOnlyAfterCheckingTheSameFile() = runTest {
        val old = Fixture(this)
        old.load = { awaitCancellation() }
        old.start(); runCurrent()
        old.controller.onBackgrounded(); runCurrent()
        val restored = Fixture(this, old.saved)
        restored.ui.update { it.copy(benchmarkResolved = false, selectedModel = "", modelAvailability = ModelAvailability.Checking) }
        restored.controller.onForegrounded(); runCurrent()
        assertEquals(0, restored.attempts)
        restored.ui.update { it.copy(benchmarkResolved = true, selectedModel = "a.gguf", modelAvailability = ModelAvailability.Available) }
        advanceUntilIdle()
        assertEquals(ModelStartup.Ready, restored.status)
        val afterReady = Fixture(this, old.saved)
        afterReady.controller.onForegrounded(); advanceUntilIdle()
        assertEquals(0, afterReady.attempts)
    }

    @Test fun changedOrDeletedModelIsNeverResumed() = runTest {
        for (deleted in listOf(false, true)) {
            val f = Fixture(this)
            f.load = { awaitCancellation() }
            f.start(); runCurrent()
            f.controller.onBackgrounded(); runCurrent()
            f.ui.update { if (deleted) it.copy(modelAvailability = ModelAvailability.Missing) else it.copy(selectedModel = "b.gguf") }
            f.controller.onForegrounded(); advanceUntilIdle()
            assertEquals(1, f.attempts)
            assertEquals(ModelStartup.Idle, f.status)
        }
    }

    @Test fun backgroundVoiceAndGenerationKeepTheModelUntilBothFinish() = runTest {
        val f = Fixture(this)
        f.start(); runCurrent()
        f.ui.update { it.copy(isProcessing = true, isVoiceMode = true) }
        f.controller.onBackgrounded(); runCurrent()
        assertEquals(0, f.releases)
        f.ui.update { it.copy(isProcessing = false) }; runCurrent()
        assertEquals(0, f.releases)
        f.controller.onForegrounded()
        f.ui.update { it.copy(isVoiceMode = false) }; runCurrent()
        assertEquals(ModelStartup.Ready, f.status)
        f.controller.onBackgrounded(); advanceUntilIdle()
        assertEquals(1, f.releases)
        assertEquals(ModelStartup.Idle, f.status)
    }
}
