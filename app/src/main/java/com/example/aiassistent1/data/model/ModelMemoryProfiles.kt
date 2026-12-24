package com.example.aiassistent1.data.model

import android.content.Context
import android.os.Build
import android.os.Process
import com.example.aiassistent1.BuildConfig
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ModelMemoryPeaks
import java.io.File

/** Only the application process owns this bounded cache. No names, paths, prompts or replies. */
internal class ModelMemoryProfiles(context: Context) {
    private val app = context.applicationContext
    private val preferences by lazy { app.getSharedPreferences("llm_memory_v1", Context.MODE_PRIVATE) }
    private val environment = "${Build.FINGERPRINT}|${BuildConfig.GPU_RUNTIME_REVISION}|${Process.is64Bit()}"

    fun key(file: File, backend: InferenceBackend, layers: Int, context: Int, batch: Int, threads: Int): String? {
        val sha = ModelFingerprint.known(ModelFileStamp(file)) ?: return null
        return "$environment|$sha|$backend|$layers|$context|$batch|$threads"
    }

    fun lookup(file: File, params: GenerationParams): ModelMemoryPeaks? {
        if (params.batchSizeAuto || (params.gpuLayers == 0) != (params.inferenceBackend == InferenceBackend.CPU)) return null
        val key = key(file, params.inferenceBackend, params.gpuLayers, params.contextSize,
            params.effectiveBatchSize, params.effectiveCpuThreads()) ?: return null
        return read(key)
    }

    fun read(key: String): ModelMemoryPeaks? = try {
        decode(preferences.getString(key, null))
    } catch (_: RuntimeException) {
        null
    }

    fun save(key: String, peaks: ModelMemoryPeaks) {
        try {
            if (read(key) == peaks) return
            val edit = preferences.edit()
            if (!preferences.contains(key)) {
                val entries = preferences.all
                if (entries.size >= 64) {
                    entries.minByOrNull { (_, value) -> value.toString().substringBefore(',').toLongOrNull() ?: 0L }
                        ?.let { edit.remove(it.key) }
                }
            }
            edit.putString(key, encode(peaks, System.currentTimeMillis())).apply()
        } catch (_: RuntimeException) {
            // Diagnostics must not turn a successful generation into an error.
        }
    }

    companion object {
        fun encode(peaks: ModelMemoryPeaks, timestamp: Long) = with(peaks) {
            listOf(timestamp, loadPssBytes, inferencePssBytes, graphicsBytes, availableDropBytes,
                completedLoads, mostTokensUsed).joinToString(",")
        }

        fun decode(record: String?): ModelMemoryPeaks? {
            val parts = record?.takeIf { it.length <= 160 }?.split(',') ?: return null
            if (parts.size != 7) return null
            val values = parts.map { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: return null }
            if (values[5] > Int.MAX_VALUE || values[6] > Int.MAX_VALUE) return null
            return ModelMemoryPeaks(values[1], values[2], values[3], values[4], values[5].toInt(), values[6].toInt())
        }
    }
}
