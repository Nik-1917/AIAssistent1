package com.example.aiassistent1.domain.model

import org.junit.Assert.*
import org.junit.Test

class ModelMemoryPeaksTest {
    private val mib = 1024L * 1024
    private val model = ModelMemoryMetadata("qwen3", 639442784L, 28, 1024, 3072, 16, 8, 128, 128, 151936)
    private val settings = MemoryRuntimeSettings(false, 64)
    private val system = DeviceMemorySnapshot(7610512L * 1024, 4100 * mib, 1080 * mib, false)
    private val reserve = ModelMemoryCalculator.calculate(model, settings, system).reserveBytes
    private val cost = requireNotNull(ModelMemoryCalculator.cost(model, settings, 512)).totalBytes
    private val history = ModelMemoryPeaks(747 * mib, 753 * mib, 0, 200 * mib, 3, 496)

    private fun admission(shortfall: Long, peaks: ModelMemoryPeaks? = history, context: Int = 512,
        memory: DeviceMemorySnapshot = system) = ModelMemoryCalculator.calculate(model, settings,
        memory.copy(availableBytes = reserve + cost - shortfall), measuredContext = context, peaks = peaks)

    @Test fun onlyExactShortfallCanUseTheBoundedReserve() {
        assertEquals(0L, admission(0).reserveReductionBytes)
        assertEquals(0L, admission(-mib).reserveReductionBytes)
        assertFalse(admission(1, null).canLoad)
        for (gap in listOf(1L, 23 * mib, 64 * mib)) {
            val fit = admission(gap)
            assertEquals(512, fit.maximumContext)
            assertEquals(reserve - gap, fit.reserveBytes)
            assertEquals(gap, fit.reserveReductionBytes)
            assertEquals(cost - gap, fit.modelFileBudget?.capacityBytes)
        }
        assertFalse(admission(64 * mib + 1).canLoad)
        assertFalse(admission(1, context = 1024).canLoad)
        assertFalse(admission(1, context = 511).canLoad)
    }

    @Test fun noCreditOnPressureInadequateCoverageUntrustedOrExpensiveSamples() {
        for (invalid in listOf(history.interrupted(), history.copy(completedLoads = 2),
            history.copy(mostTokensUsed = 383), history.copy(mostTokensUsed = 513),
            history.copy(graphicsBytes = 1), history.copy(loadPssBytes = 0),
            history.copy(inferencePssBytes = 0), history.copy(availableDropBytes = cost),
            history.copy(loadPssBytes = cost - 128 * mib), history.copy(inferencePssBytes = Long.MAX_VALUE))) {
            assertFalse(invalid.toString(), admission(1, invalid).canLoad)
        }
        assertFalse(admission(1, memory = system.copy(is64Bit = false)).canLoad)
        assertEquals(MemoryLimitStatus.LOW_MEMORY, admission(1, memory = system.copy(lowMemory = true)).status)
        assertFalse(admission(1, memory = system.copy(lowMemoryThresholdBytes = reserve - 256 * mib)).canLoad)
        assertFalse(admission(2, memory = system.copy(lowMemoryThresholdBytes = reserve - 256 * mib - 1)).canLoad)
    }

    @Test fun noDiscountOnGpuUnspecifiedBatchOrUnknownLayout() {
        for ((gguf, runtime) in listOf(model to settings.copy(gpuLayers = 1), model to MemoryRuntimeSettings(),
            model.copy(architecture = "future") to settings)) {
            val required = requireNotNull(ModelMemoryCalculator.cost(gguf, runtime, 512)).totalBytes
            val limited = system.copy(availableBytes = reserve + required - 1)
            assertFalse(ModelMemoryCalculator.calculate(gguf, runtime, limited, measuredContext = 512, peaks = history).canLoad)
        }
    }

    @Test fun higherMeasuredPeaksRaiseTheCostForEachBackendWithoutCountingGraphicsTwice() {
        for (runtime in listOf(settings, settings.copy(gpuLayers = 29))) {
            val estimate = requireNotNull(ModelMemoryCalculator.cost(model, runtime, 512)).totalBytes
            val peaks = history.copy(loadPssBytes = estimate + 30 * mib, graphicsBytes = 350 * mib)
            fun limit(gap: Long) = ModelMemoryCalculator.calculate(model, runtime,
                system.copy(availableBytes = reserve + estimate + 30 * mib - gap), measuredContext = 512, peaks = peaks)
            assertEquals(30 * mib, limit(0).observedOverheadBytes)
            assertEquals(512, limit(0).maximumContext)
            assertFalse(limit(1).canLoad)
        }
    }

    @Test fun maximaAreIndependentAndFailureRequiresFreshSuccessfulLoads() {
        val observed = history.observed(true, 800 * mib, 0L, 0L)
            .observed(false, 700 * mib, 0L, 680 * mib, 32, true)
        assertEquals(history.copy(loadPssBytes = 800 * mib, availableDropBytes = 680 * mib, completedLoads = 4), observed)
        assertEquals(observed.copy(completedLoads = 0, mostTokensUsed = 0), observed.interrupted())
        assertFalse(admission(40 * mib, observed).canLoad)
    }
}
