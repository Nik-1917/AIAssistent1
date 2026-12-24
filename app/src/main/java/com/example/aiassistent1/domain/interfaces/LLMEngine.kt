package com.example.aiassistent1.domain.interfaces

import com.example.aiassistent1.domain.model.ChatMessage
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.AutomaticGenerationState
import com.example.aiassistent1.domain.model.GenerationTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import com.example.aiassistent1.domain.model.InferenceExecution
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.GenerationEvent

private val emptyAutomaticState = MutableStateFlow<AutomaticGenerationState?>(null).asStateFlow()
private val emptyExecutionState = MutableStateFlow(InferenceExecution()).asStateFlow()

/** Android declined a service binding. This says nothing about the GGUF or GPU. */
class ModelWorkerStartDeclined : IllegalStateException("Система пока не разрешает запуск ИИ. Попробуйте позже.")

interface LLMEngine : AutoCloseable {
    val state: StateFlow<ModelState>
    val isModelReady: Boolean get() = state.value == ModelState.Ready
    val automaticState: StateFlow<AutomaticGenerationState?> get() = emptyAutomaticState
    val executionState: StateFlow<InferenceExecution> get() = emptyExecutionState

    suspend fun ensureLoaded(): Result<Unit>
    suspend fun ensureLoaded(onStage: (ModelLoadStage) -> Unit): Result<Unit> = ensureLoaded()
    /** Adopt the confirmed policy only if this exact model is already running on the chosen backend. */
    suspend fun reuseBenchmarkBackend(report: PerformanceBenchmark): Boolean = false
    suspend fun availableBenchmarkBackends(): List<InferenceBackend> = emptyList()
    suspend fun benchmarkPerformance(previous: PerformanceBenchmark, onProgress: suspend (PerformanceBenchmark) -> Unit):
        PerformanceBenchmark = error("Движок не поддерживает тест производительности")
    fun generate(messages: List<ChatMessage>): Flow<String>
    fun generateForTask(messages: List<ChatMessage>, task: GenerationTask): Flow<String> = flow {
        ensureLoaded().getOrThrow()
        emitAll(generate(messages))
    }
    /** Cheap rejection only; the actual request still validates fresh RAM and its complete input. */
    suspend fun checkModelAvailability(task: GenerationTask) = Unit

    /** Notify after validation. Legacy engines notify with their first actual output. */
    fun generateForTask(messages: List<ChatMessage>, task: GenerationTask,
        onReady: suspend () -> Unit): Flow<String> = flow {
        var started = false
        generateForTask(messages, task).collect {
            if (!started) { onReady(); started = true }
            emit(it)
        }
    }
    suspend fun countTokens(messages: List<ChatMessage>): Int = error("Точный токенизатор недоступен")
    fun generateEventsForTask(messages: List<ChatMessage>, task: GenerationTask,
        onReady: suspend () -> Unit = {}): Flow<GenerationEvent> =
        generateForTask(messages, task, onReady).map { GenerationEvent.Delta(it) }
    suspend fun promptTokenBudget(task: GenerationTask): Int = error("Автоматический бюджет недоступен")
    fun cancelGeneration()
    fun updateParams(params: com.example.aiassistent1.domain.model.GenerationParams)

    /** Releases the model while keeping this engine available for another load. */
    fun unload()

    /** Cancel an interrupted startup and wait for native cleanup and service detachment. */
    suspend fun releaseForBackground() = unload()

    /** Permanently releases the model and execution resources. Repeated calls are safe. */
    override fun close()
}
