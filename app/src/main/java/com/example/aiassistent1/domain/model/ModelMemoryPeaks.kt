package com.example.aiassistent1.domain.model

/** High water marks for one exact model, runtime, backend and allocation. Never add Graphics to PSS. */
data class ModelMemoryPeaks(
    val loadPssBytes: Long = 0,
    val inferencePssBytes: Long = 0,
    val graphicsBytes: Long = 0,
    val availableDropBytes: Long = 0,
    val completedLoads: Int = 0,
    val mostTokensUsed: Int = 0,
) {
    fun observed(
        loading: Boolean, pss: Long, graphics: Long, availableDrop: Long,
        usedTokens: Int = 0, completedLoad: Boolean = false,
    ) = copy(
        loadPssBytes = if (loading) maxOf(loadPssBytes, pss) else loadPssBytes,
        inferencePssBytes = if (loading) inferencePssBytes else maxOf(inferencePssBytes, pss),
        graphicsBytes = maxOf(graphicsBytes, graphics),
        availableDropBytes = maxOf(availableDropBytes, availableDrop),
        completedLoads = if (completedLoad && completedLoads < Int.MAX_VALUE) completedLoads + 1 else completedLoads,
        mostTokensUsed = maxOf(mostTokensUsed, usedTokens),
    )

    /** Pressure or a failed worker revokes eligibility without erasing the peaks. */
    fun interrupted() = copy(completedLoads = 0, mostTokensUsed = 0)

    internal fun reserveReduction(
        context: Int, cost: ModelMemoryCost, memory: DeviceMemorySnapshot, reserve: Long,
    ): Long {
        if (!memory.is64Bit || memory.lowMemory || cost.profile == MemoryEstimateProfile.CONSERVATIVE_FALLBACK ||
            completedLoads < 3 || context < GenerationParams.MIN_CONTEXT_SIZE ||
            mostTokensUsed !in (context - context / 4)..context || loadPssBytes <= 0 || inferencePssBytes <= 0 ||
            availableDropBytes < 0 || graphicsBytes != 0L) return 0
        val peak = maxOf(loadPssBytes, inferencePssBytes, availableDropBytes)
        if (peak >= cost.totalBytes || peak > memory.totalBytes) return 0
        // Keep the Android threshold plus 256 MiB, the original proportional floor and
        // at least 128 MiB (or 1/8 of the peak) between observations and the new admission limit.
        val slack = cost.totalBytes - peak - maxOf(128 * MIB, peak / 8)
        val aboveThreshold = reserve - memory.lowMemoryThresholdBytes - 256 * MIB
        return minOf(64 * MIB, aboveThreshold, slack).coerceAtLeast(0)
    }

    private companion object {
        const val MIB = 1024L * 1024
    }
}
