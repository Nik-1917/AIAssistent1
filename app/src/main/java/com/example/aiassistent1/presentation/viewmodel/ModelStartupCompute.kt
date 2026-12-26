package com.example.aiassistent1.presentation.viewmodel

import com.example.aiassistent1.data.engine.GpuOffload
import com.example.aiassistent1.domain.model.AutomaticContextPolicy
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.DeviceMemorySnapshot
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.MemoryRuntimeSettings
import com.example.aiassistent1.domain.model.ModelMemoryCalculator

/** Read-only preview. Opening the dialog must not bind the worker or probe a driver. */
internal fun ChatUiState.startupUsesGpu(memory: DeviceMemorySnapshot?): Boolean? {
    if (selectedModel.isBlank() || !areModelParamsLoaded) return null
    val params = modelParams // Includes the saved priority and any subsequent manual mode override.
    if (settingsComputeMode == ComputeMode.CPU) return false
    val report = performanceBenchmark?.takeIf { it.modelName == selectedModel }
    if (report?.compatibilityChecked == true && report.measurements.isNotEmpty() &&
        report.measurements.all { it.backend == InferenceBackend.CPU }) return false
    val metadata = params.deviceContextLimit?.modelFileBudget?.metadata ?: return false
    val blocks = metadata.blockCount ?: return false
    if (blocks == Int.MAX_VALUE) return false
    val total = blocks + 1
    val limit = params.gpuLayers.takeIf { it > 0 } ?: total
    if (!GpuOffload(minOf(limit, total), total).accepted) return false

    val startup = MemoryRuntimeSettings(false, AutomaticContextPolicy.MINIMUM_BATCH, total)
    val assessment = ModelMemoryCalculator.calculate(metadata, startup, memory)
    return assessment.canLoad && assessment.maximumContext >= GenerationParams.MIN_CONTEXT_SIZE
}
