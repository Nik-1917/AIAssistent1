package com.example.aiassistent1.data.engine

import com.example.aiassistent1.domain.model.BackendMeasurement
import com.example.aiassistent1.domain.model.BenchmarkPhase
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.GenerationResult
import com.example.aiassistent1.domain.model.GenerationStopReason
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.parser.ChatReplyJson
import com.llamatik.library.platform.GenStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun monotonicMillis() = System.nanoTime() / 1_000_000

internal suspend fun LlamaRuntime.measureBackend(
    backend: InferenceBackend,
    path: String,
    prompt: String,
    processorCount: Int,
    configuration: () -> GenerationParams,
    largerContext: (GenerationParams, GenerationResult) -> GenerationParams,
    onProgress: suspend (BackendMeasurement) -> Unit,
): Unit = coroutineScope {
    var row = BackendMeasurement(backend, BenchmarkPhase.CHECKING, startedMillis = monotonicMillis())
    onProgress(row)
    val request = currentCoroutineContext().job
    // JNI and Binder block their calling thread. Forward a real request cancellation from another thread.
    val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { if (!request.isActive) this@measureBackend.cancel() }
    }
    try {
        val completed = try {
            beginRequest()
            currentCoroutineContext().ensureActive()
            val params = configuration()
            updateParams(params, params.effectiveCpuThreads(processorCount), params.effectiveBatchSize)
            val loadStart = monotonicMillis()
            row = row.copy(phase = BenchmarkPhase.LOADING, startedMillis = loadStart)
            onProgress(row)
            check(loadForInference(path, params))
            val loadedAt = monotonicMillis()
            row = row.copy(phase = BenchmarkPhase.GENERATING, loadMillis = loadedAt - loadStart, startedMillis = monotonicMillis())
            onProgress(row)
            val raw = generateBenchmarkAnswer(prompt, params, processorCount, largerContext)
            val elapsed = monotonicMillis() - requireNotNull(row.startedMillis)
            val reply = ChatReplyJson.preview(raw)
            check(!reply.isNullOrBlank())
            row.copy(phase = BenchmarkPhase.ANSWERED, answerMillis = elapsed, answer = reply, startedMillis = null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            val elapsed = monotonicMillis() - requireNotNull(row.startedMillis)
            row.copy(phase = BenchmarkPhase.SKIPPED,
                loadMillis = if (row.phase == BenchmarkPhase.LOADING) elapsed else row.loadMillis,
                answerMillis = elapsed.takeIf { row.phase == BenchmarkPhase.GENERATING }, startedMillis = null)
        }
        // End the timer before releasing the worker or starting the next backend.
        onProgress(completed)
    } finally {
        withContext(NonCancellable) {
            cancellation.cancelAndJoin()
            shutdown()
            if (this@measureBackend is RemoteLlamaRuntime) awaitRelease()
        }
    }
}

private suspend fun LlamaRuntime.generateBenchmarkAnswer(
    prompt: String,
    initial: GenerationParams,
    processorCount: Int,
    largerContext: (GenerationParams, GenerationResult) -> GenerationParams,
): String {
    var params = initial
    val answer = StringBuilder()
    val stream = object : GenStream {
        override fun onDelta(text: String) { answer.append(text) }
        override fun onComplete() = Unit
        override fun onError(message: String) = error(message)
    }
    currentCoroutineContext().ensureActive()
    generateStream(prompt, stream)
    var result = checkNotNull(lastGeneration)
    while (result.reason == GenerationStopReason.CONTEXT_LIMIT) {
        currentCoroutineContext().ensureActive()
        val next = largerContext(params, result)
        check(next.contextSize > params.contextSize)
        val threads = next.effectiveCpuThreads(processorCount)
        check(resizeContext(next.contextSize, next.effectiveBatchSize, threads))
        updateParams(next, threads, next.effectiveBatchSize)
        params = next
        continueStream(stream)
        result = checkNotNull(lastGeneration)
    }
    currentCoroutineContext().ensureActive()
    if (result.reason == GenerationStopReason.CANCELLED) throw CancellationException("Проверка остановлена")
    check(result.reason == GenerationStopReason.EOS)
    return answer.toString()
}
