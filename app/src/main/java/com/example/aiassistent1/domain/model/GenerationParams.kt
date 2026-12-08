package com.example.aiassistent1.domain.model

import kotlin.math.abs

data class GenerationParams(
    val contextSize: Int = DEFAULT_CONTEXT_SIZE,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val temperature: Float = 0.36f,
    val topP: Float = 0.9f,
    val topK: Int = 20,
    val repeatPenalty: Float = 1.15f,
    val gpuLayers: Int = 0,
    val computeMode: ComputeMode = ComputeMode.AUTO,
    val automaticMemory: Boolean = true,
    val manualMemoryConfigured: Boolean = false,
    val batchSizeAuto: Boolean = true,
    val batchSize: Int = 256,
    val cpuThreadsAuto: Boolean = true,
    val cpuThreads: Int = CpuThreadSettings.automaticThreadCount(),
    /** Read from the selected GGUF, never trusted from saved preferences or a UI callback. */
    val trainedContextLength: Int? = null,
    /** Fresh device assessment; not stored in preferences. Null only outside Android's memory guard. */
    val deviceContextLimit: DeviceContextLimit? = null,
    val contextResponseRatio: ContextResponseRatio = ContextResponseRatio.TWO_TO_ONE,
    /** Actual backend selected for this allocation. */
    val inferenceBackend: InferenceBackend = InferenceBackend.CPU,
    /** The active manual size lives in contextSize. Null means the other ratio has no saved position. */
    val otherRatioContextSize: Int? = null,
    /** The model's preferred GPU for AUTO. A manual CPU choice always wins. */
    val preferredGpu: InferenceBackend? = null,
) {
    val contextLimits: ModelContextLimits get() = ModelContextLimits(trainedContextLength,
        deviceContextLimit?.maximumContext, contextResponseRatio.divisor)

    /** Manual values stay fixed when available RAM changes; allocation is checked per request. */
    private val editableContextLimits: ModelContextLimits get() = if (automaticMemory) contextLimits
        else ModelContextLimits(trainedContextLength, contextMultiple = contextResponseRatio.divisor)

    /** Manual presets depend on the selected ratio and file limit, never on changing free RAM. */
    val defaultManualContextSize: Int
        get() = ModelContextLimits(trainedContextLength, contextMultiple = contextResponseRatio.divisor)
            .normalize(DEFAULT_MANUAL_ANSWER_TOKENS * contextResponseRatio.divisor)

    val defaultManualAnswerTokens: Int
        get() = contextResponseRatio.maximumFor(defaultManualContextSize)

    /** Both settings sliders share the selected model's bounded grid. */
    fun withContextSize(value: Int): GenerationParams {
        val context = editableContextLimits.normalize(value)
        return copy(contextSize = context, maxTokens = contextResponseRatio.maximumFor(context))
    }

    fun withMaxTokens(value: Int): GenerationParams =
        withContextSize(value.coerceIn(contextResponseRatio.maximumFor(editableContextLimits.minimum),
            contextResponseRatio.maximumFor(editableContextLimits.maximum)) * contextResponseRatio.divisor)

    fun withContextResponseRatio(ratio: ContextResponseRatio): GenerationParams {
        if (ratio == contextResponseRatio) return this
        val next = copy(contextResponseRatio = ratio)
        if (automaticMemory) return next.normalizedForSettings()
        return next.copy(
            contextSize = otherRatioContextSize ?: next.defaultManualContextSize,
            otherRatioContextSize = contextSize,
        ).normalizedForSettings()
    }

    /** First manual entry uses the profile's batch preset; subsequent entries restore user values. */
    fun withAutomaticMemory(enabled: Boolean, defaultManualBatchSize: Int = batchSize): GenerationParams = when {
        enabled -> copy(automaticMemory = true, batchSizeAuto = true)
        manualMemoryConfigured -> copy(automaticMemory = false, batchSizeAuto = false)
        else -> copy(automaticMemory = false, manualMemoryConfigured = true, batchSizeAuto = false,
            contextSize = defaultManualContextSize, maxTokens = defaultManualAnswerTokens,
            batchSize = defaultManualBatchSize)
    }

    /** Keep smaller temporary response budgets, including conference summaries. */
    fun boundedForRuntime(actualContextLength: Int?, actualDeviceLimit: DeviceContextLimit? = null): GenerationParams {
        check(actualDeviceLimit?.canLoad != false) { actualDeviceLimit?.explanation.orEmpty() }
        val maximum = ModelContextLimits(actualContextLength, actualDeviceLimit?.maximumContext, contextResponseRatio.divisor).maximum
        check(maximum >= contextResponseRatio.divisor) { "Контекст модели слишком мал для выбранного соотношения контекста и ответа." }
        val context = contextSize.coerceIn(contextResponseRatio.divisor, maximum)
        return copy(
            trainedContextLength = actualContextLength,
            deviceContextLimit = actualDeviceLimit,
            contextSize = context,
            maxTokens = maxTokens.coerceIn(1, contextResponseRatio.maximumFor(context)),
        )
    }

    val batchSizeOptions: List<Int>
        get() = MANUAL_BATCH_SIZES.filter { it <= contextSize }

    /** A bounded prefill chunk; this does not truncate the prompt or reserve its answer space. */
    val effectiveBatchSize: Int
        get() {
            val contextLimit = contextSize.coerceAtLeast(1)
            return if (batchSizeAuto) {
                (contextSize.toLong() - maxTokens.toLong())
                    .coerceIn(1L, minOf(AUTO_BATCH_LIMIT, contextLimit).toLong()).toInt()
            } else {
                normalizedManualBatchSize(contextLimit)
            }
        }

    fun effectiveCpuThreads(processorCount: Int = CpuThreadSettings.availableProcessors): Int =
        if (cpuThreadsAuto) CpuThreadSettings.automaticThreadCount(processorCount)
        else CpuThreadSettings.boundedThreadCount(cpuThreads, processorCount)

    // The stored context is authoritative for legacy, independently saved slider values.
    fun normalizedForSettings(): GenerationParams {
        val paired = withContextSize(contextSize)
        return paired.copy(
            topK = paired.topK.coerceIn(MIN_TOP_K, MAX_TOP_K),
            // A temporary RAM block disables loading, but must retain the manual batch preference.
            batchSize = paired.normalizedManualBatchSize(if (paired.deviceContextLimit?.canLoad == false)
                ModelContextLimits(trainedContextLength, contextMultiple = contextResponseRatio.divisor).maximum
                else paired.contextSize),
            cpuThreads = CpuThreadSettings.boundedThreadCount(paired.cpuThreads),
        )
    }

    /** Live RAM is advisory for the UI. Allocation is chosen by the engine per request. */
    fun normalizedForAutomaticSettings(): GenerationParams =
        copy(deviceContextLimit = null).normalizedForSettings().copy(deviceContextLimit = deviceContextLimit)

    private fun normalizedManualBatchSize(contextLimit: Int): Int =
        MANUAL_BATCH_SIZES.filter { it <= contextLimit }
            .minByOrNull { abs(it.toLong() - batchSize.toLong()) }
            ?: contextLimit.coerceAtLeast(1)

    companion object {
        const val DEFAULT_CONTEXT_SIZE = 512
        const val DEFAULT_MAX_TOKENS = 256
        const val DEFAULT_MANUAL_ANSWER_TOKENS = 1024
        const val MIN_CONTEXT_SIZE = 512
        const val CONTEXT_STEP = 512
        const val MIN_TOP_K = 1
        const val MAX_TOP_K = 100
        const val AUTO_BATCH_LIMIT = 512
        val MANUAL_BATCH_SIZES: List<Int> = listOf(64, 128, 256, 512, 1024)
    }
}

/** The ratio controls output reservation only; RAM sizing receives no ratio or maxTokens. */
enum class ContextResponseRatio(val divisor: Int, val label: String) {
    TWO_TO_ONE(2, "2:1"),
    FOUR_TO_ONE(4, "4:1");

    fun maximumFor(contextSize: Int): Int = contextSize / divisor

    companion object {
        fun fromStored(value: Int): ContextResponseRatio = entries.firstOrNull { it.divisor == value } ?: TWO_TO_ONE
    }
}
