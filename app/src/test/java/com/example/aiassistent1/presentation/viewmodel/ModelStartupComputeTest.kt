package com.example.aiassistent1.presentation.viewmodel

import com.example.aiassistent1.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ModelStartupComputeTest {
    private val mib = 1024L * 1024
    private val memory = DeviceMemorySnapshot(8192 * mib, 6144 * mib, 256 * mib, false)

    private fun state(blocks: Int = 28, cap: Int = 0, mode: ComputeMode = ComputeMode.AUTO): ChatUiState {
        val metadata = ModelMemoryMetadata("qwen3", 610 * mib, blocks, 1024, 3072, 16, 8, 64, 64, 151936)
        val params = GenerationParams(computeMode = mode, preferredGpu = InferenceBackend.OPENCL, gpuLayers = cap,
            deviceContextLimit = ModelMemoryCalculator.calculate(metadata, MemoryRuntimeSettings(), memory))
        return ChatUiState(selectedModel = "model.gguf", areModelParamsLoaded = true,
            modelProfiles = ModelParameterProfiles(chat = params))
    }

    @Test fun previewRespectsModeFullOffloadAndLiveRam() {
        assertEquals(true, state().startupUsesGpu(memory))
        assertEquals(true, state(blocks = 32).startupUsesGpu(memory))
        assertEquals(false, state(mode = ComputeMode.CPU).startupUsesGpu(memory))
        assertEquals(false, state(blocks = 24).startupUsesGpu(memory))
        assertEquals(false, state(cap = 28).startupUsesGpu(memory))
        assertEquals(false, state(blocks = 32, cap = 29).startupUsesGpu(memory))
        assertEquals(false, state().startupUsesGpu(memory.copy(availableBytes = 2800 * mib)))
        assertEquals(false, state().startupUsesGpu(memory.copy(lowMemory = true)))
    }

    @Test fun ignoresOtherModelsAndWaitsForSettings() {
        val cpuOnly = PerformanceBenchmark(modelName = "model.gguf").withCandidates(listOf(InferenceBackend.CPU))
        val ui = state().copy(performanceBenchmark = cpuOnly)
        assertEquals(false, ui.startupUsesGpu(memory))
        assertEquals(true, ui.copy(selectedModel = "next.gguf").startupUsesGpu(memory))
        assertNull(ui.copy(areModelParamsLoaded = false).startupUsesGpu(memory))
        assertNull(ui.copy(selectedModel = "").startupUsesGpu(memory))
    }
}
