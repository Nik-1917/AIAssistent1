package com.example.aiassistent1.domain.model

internal fun InferenceBackend.benchmarkMode() = if (this == InferenceBackend.CPU) ComputeMode.CPU else ComputeMode.AUTO

enum class BenchmarkPhase(val finished: Boolean = false) {
    WAITING, CHECKING, LOADING, GENERATING,
    ANSWERED(true), SKIPPED(true),
}

data class BackendMeasurement(
    val backend: InferenceBackend,
    val phase: BenchmarkPhase = BenchmarkPhase.WAITING,
    val loadMillis: Long? = null,
    val answerMillis: Long? = null,
    val answer: String = "",
    val startedMillis: Long? = null,
)

data class PerformanceBenchmark(
    val modelName: String = "",
    val fileSize: Long = 0,
    val fileModified: Long = 0,
    val measurements: List<BackendMeasurement> = emptyList(),
    val compatibilityChecked: Boolean = false,
    val modelSha256: String = "",
    /** Only a confirmed priority can skip setup on a later launch. */
    val priority: InferenceBackend? = null,
) {
    val finished get() = measurements.isNotEmpty() && measurements.all { it.phase.finished }
    val fastest: InferenceBackend? get() = measurements
        .filter { it.phase == BenchmarkPhase.ANSWERED && it.answerMillis != null }
        .minByOrNull { requireNotNull(it.answerMillis) }?.backend
    val winner: InferenceBackend? get() = if (finished) fastest else null
    val displayModelName: String get() {
        val stem = if (modelName.endsWith(".gguf", ignoreCase = true)) modelName.dropLast(5) else modelName
        return stem.replaceFirst(projectModelPrefix, "")
    }

    fun showSelection(nowMillis: Long): Boolean {
        if (finished) return winner != null
        return measurements.any { row ->
            row.backend != InferenceBackend.CPU && when {
                row.phase == BenchmarkPhase.GENERATING && row.startedMillis != null ->
                    nowMillis - row.startedMillis >= GPU_SELECTION_MILLIS
                else -> (row.answerMillis ?: 0L) >= GPU_SELECTION_MILLIS
            }
        }
    }

    fun withCandidates(backends: List<InferenceBackend>) = copy(
        measurements = backends.distinct().map { BackendMeasurement(it) }, compatibilityChecked = true,
    )

    fun forAvailableBackends(backends: List<InferenceBackend>) = copy(
        compatibilityChecked = true,
        measurements = backends.distinct().map { candidate ->
            measurements.firstOrNull { it.backend == candidate } ?: BackendMeasurement(candidate)
        },
        priority = priority?.takeIf { it in backends },
    )

    fun withMeasurement(row: BackendMeasurement) =
        copy(measurements = measurements.map { if (it.backend == row.backend) row else it })

    companion object {
        const val PROMPT = "hello"
        const val GPU_SELECTION_MILLIS = 15_000L
        private val projectModelPrefix = Regex("""^calendar-assistant-(?:v\d+(?:\.\d+)*-)?""", RegexOption.IGNORE_CASE)
    }
}
