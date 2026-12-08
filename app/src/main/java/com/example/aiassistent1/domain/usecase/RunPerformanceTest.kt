package com.example.aiassistent1.domain.usecase

import com.example.aiassistent1.domain.interfaces.LLMEngine
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A single-row run must never probe another backend or replace its measurements. */
internal suspend fun LLMEngine.runPerformanceTest(
    previous: PerformanceBenchmark,
    only: InferenceBackend?,
    publish: (PerformanceBenchmark) -> Unit,
) {
    val candidates = previous.measurements.map { it.backend }
    require(only == null || only in candidates)
    val trial = previous.copy(priority = null).withCandidates(only?.let { listOf(it) } ?: candidates)
    var completed = previous
    var finished = false
    try {
        benchmarkPerformance(trial) { progress ->
            currentCoroutineContext().ensureActive()
            check(progress.modelName == previous.modelName && progress.fileSize == previous.fileSize &&
                progress.fileModified == previous.fileModified) { "Файл модели изменился" }
            val current = if (only == null) progress else previous.copy(priority = null)
                .withMeasurement(progress.measurements.single())
            for (row in progress.measurements.filter { it.phase.finished }) {
                completed = completed.withMeasurement(row).copy(priority = null)
            }
            publish(current)
        }
        finished = true
    } finally {
        // Cancellation rolls the active and unstarted rows back, retaining any newly completed rows.
        if (!finished) publish(completed)
    }
}
