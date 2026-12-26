package com.example.aiassistent1.data.engine

import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.ModelLoadStage

/** Both GGUF planning and llama.cpp count the output layer in the total. */
internal data class GpuOffload(val layers: Int, val total: Int) {
    val accepted get() = total >= MINIMUM_LAYERS && layers == total

    fun rejection(planned: Boolean): String {
        if (total <= 0 || layers !in 0..total) return "Движок не подтвердил число слоёв на GPU"
        if (total < MINIMUM_LAYERS) return "Для GPU требуется не менее $MINIMUM_LAYERS слоёв. В модели их $total."
        val status = if (planned) "Для GPU разрешено" else "Движок загрузил на GPU"
        return "$status $layers из $total. Требуется полная загрузка модели."
    }

    private companion object {
        const val MINIMUM_LAYERS = 29
    }
}

/** Check before reporting Ready or starting a benchmark. Raw device probes can still test any placement. */
internal fun LlamaRuntime.loadForInference(path: String, params: GenerationParams,
    onStage: ((ModelLoadStage) -> Unit)? = null): Boolean {
    val loaded = try {
        loadWithProgress(path, onStage)
    } catch (failure: GpuExecutionException) {
        // verify_gpu_model rejects zero layers before JNI can return backendInfo.
        if (failure.message != "No model layers were offloaded to GPU") throw failure
        throw GpuExecutionException("Движок не загрузил ни одного слоя на GPU", failure, cpuOnly = true)
    }
    if (loaded && params.gpuLayers > 0) {
        val actual = gpuOffload()
        if (!actual.accepted) throw GpuExecutionException(actual.rejection(planned = false), cpuOnly = true)
    }
    return loaded
}
