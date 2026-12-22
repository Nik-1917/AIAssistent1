package com.example.aiassistent1.presentation.viewmodel

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import com.example.aiassistent1.domain.interfaces.ModelWorkerStartDeclined
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.ModelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Owned by the main dispatcher. A new start always waits for the previous session to detach. */
internal class ModelStartupController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ChatUiState>,
    private val savedState: SavedStateHandle,
    private val load: suspend (String, Boolean, InferenceBackend?, (ModelLoadStage) -> Unit) -> Unit,
    private val release: suspend () -> Unit,
    private val onFinished: () -> Unit,
    private val elapsedMillis: () -> Long = SystemClock::elapsedRealtime,
) {
    private var startJob: Job? = null
    private var waitForIdle: Job? = null
    private var releaseJob: Job? = null
    private var interrupted = savedState.get<String>(PENDING_MODEL)?.let { ModelStartup.Loading(it) }
    private var retries = 0
    private var retryAt = 0L
    var backgrounded = false
        private set
    val releasing get() = releaseJob?.isActive == true

    fun start(request: ModelStartup.Loading, only: InferenceBackend? = null) {
        if (backgrounded || startJob?.isActive == true) return
        retries = 0
        retryAt = 0L
        launchStart(request, only)
    }

    private fun launchStart(request: ModelStartup.Loading, only: InferenceBackend?) {
        publish(request.copy(waitingForWorker = retries > 0, retryAtElapsedMillis = retryAt.takeIf { it > 0L }))
        val previousRelease = releaseJob
        startJob = scope.launch {
            try {
                previousRelease?.join()
                while (true) {
                    if (retryAt != 0L) {
                        delay((retryAt - elapsedMillis()).coerceAtLeast(0))
                        retryAt = 0L
                    }
                    val current = state.first { it.benchmarkResolved && (it.selectedModel != request.fileName ||
                        it.modelAvailability != ModelAvailability.Checking) }
                    if (current.selectedModel != request.fileName || current.modelAvailability != ModelAvailability.Available ||
                        current.modelState is ModelState.Importing) {
                        publish(ModelStartup.Idle)
                        return@launch
                    }
                    try {
                        if (retries > 0) {
                            val retrying = request.copy(waitingForWorker = true, retryAtElapsedMillis = null)
                            state.update { it.copy(modelStartup = retrying) }
                        }
                        load(request.fileName, request.forBenchmark, only) { stage ->
                            state.update { ui ->
                                val active = ui.modelStartup as? ModelStartup.Loading
                                if (!isActive || active?.fileName != request.fileName || active.retryAtElapsedMillis != null ||
                                    ui.selectedModel != request.fileName || active.stage == stage) ui
                                else ui.copy(modelStartup = active.copy(stage = stage))
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        publish(ModelStartup.Ready)
                        return@launch
                    } catch (_: ModelWorkerStartDeclined) {
                        currentCoroutineContext().ensureActive()
                        // Never replay a benchmark. Delays hold neither a wake lock nor the model file mutex.
                        if (request.forBenchmark || retries >= retryDelays.size) {
                            publish(ModelStartup.StartDeclined)
                            return@launch
                        }
                        retryAt = elapsedMillis() + retryDelays[retries++]
                        val waiting = request.copy(waitingForWorker = true, retryAtElapsedMillis = retryAt)
                        state.update { it.copy(modelStartup = waiting) }
                    }
                }
            } catch (cancelled: CancellationException) {
                // A cancelled older job must not overwrite the resumed request.
                if (isActive) publish(ModelStartup.Idle)
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val message = if (request.forBenchmark && state.value.needsPerformanceBenchmark)
                    "Тест не завершён. Повторите проверку или выберите другую модель."
                else error.message ?: "Не удалось запустить ИИ."
                publish(ModelStartup.Failed(message))
            } finally {
                onFinished()
            }
        }
    }

    // A hint can precede a brief interruption. Leave busy sessions to the normal ON_STOP path.
    fun onAppLeaving() {
        val current = state.value
        if (current.modelStartup != ModelStartup.Ready && current.modelStartup !is ModelStartup.Loading) return
        if (current.isVoiceMode || current.voiceDraft.isRecording || !canRelease(current)) return
        onBackgrounded()
    }

    private fun canRelease(current: ChatUiState): Boolean {
        val loading = current.modelStartup as? ModelStartup.Loading
        return !current.isProcessing && !current.isStopping && current.modelState !is ModelState.Importing &&
            (loading?.let { !it.forBenchmark } ?: !current.isVoiceMode)
    }

    fun onBackgrounded() {
        if (backgrounded) return
        backgrounded = true
        waitForIdle = scope.launch {
            val current = state.first(::canRelease)
            if (!backgrounded) return@launch
            val previousStart = startJob
            interrupted = current.modelStartup as? ModelStartup.Loading
            if (interrupted != null) previousStart?.cancel()
            if (current.modelStartup == ModelStartup.Ready || current.modelStartup == ModelStartup.StartDeclined) {
                state.update { it.copy(modelStartup = ModelStartup.Idle, startupDialogDismissedAfterBenchmark = false) }
            }
            beginRelease(previousStart)
        }
    }

    private fun beginRelease(previousStart: Job?) {
        if (releasing) return
        // Returning to the app cancels only the idle wait, never this cleanup.
        releaseJob = scope.launch(start = CoroutineStart.LAZY) {
            release()
            previousStart?.join()
        }
        releaseJob?.start()
    }

    fun onForegrounded() {
        backgrounded = false
        waitForIdle?.cancel()
        val request = interrupted ?: return
        interrupted = null
        launchStart(request.copy(waitingForWorker = false, stage = ModelLoadStage.INITIALIZING), null)
    }

    fun cancelWait() {
        val current = state.value
        if ((current.modelStartup as? ModelStartup.Loading)?.waitingForWorker != true ||
            current.modelState == ModelState.Loading) return
        val previous = startJob
        forgetSelection()
        state.update { it.copy(modelStartup = ModelStartup.Idle) }
        beginRelease(previous)
    }

    fun forgetSelection() {
        interrupted = null
        savedState.remove<String>(PENDING_MODEL)
        startJob?.cancel()
    }

    private fun publish(startup: ModelStartup) {
        if (startup is ModelStartup.Loading && !startup.forBenchmark) savedState[PENDING_MODEL] = startup.fileName
        else savedState.remove<String>(PENDING_MODEL)
        state.update { it.copy(modelStartup = startup, modelStartedBefore = it.modelStartedBefore ||
            (startup == ModelStartup.Ready && it.selectedModel == (it.modelStartup as? ModelStartup.Loading)?.fileName)) }
    }

    suspend fun awaitRelease() { releaseJob?.join() }

    private companion object {
        const val PENDING_MODEL = "pendingModelStartup"
        val retryDelays = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000, 60_000, 90_000, 90_000, 120_000)
    }
}
