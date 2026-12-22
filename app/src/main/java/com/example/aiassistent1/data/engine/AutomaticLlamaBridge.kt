package com.example.aiassistent1.data.engine

import com.example.aiassistent1.domain.model.ModelLoadStage

// Stable JNI/Binder codes from gpu/startup_progress.h. Unknown extensions are ignored.
internal fun modelLoadStage(code: Int): ModelLoadStage? = when (code) {
    1 -> ModelLoadStage.LOADING_MODEL
    2 -> ModelLoadStage.PREPARING_CONTEXT
    3 -> ModelLoadStage.VERIFYING
    4 -> ModelLoadStage.LOADING_CACHE
    5 -> ModelLoadStage.CREATING_CACHE
    6 -> ModelLoadStage.SAVING_CACHE
    else -> null
}

/** Text uses UTF-8 bytes so emoji never cross JNI's Modified UTF-8 interface. */
internal object AutomaticLlamaBridge {
    init { System.loadLibrary("assistant_llama") }
    interface BytesCallback { fun onBytes(bytes: ByteArray) }
    fun interface LoadCallback { fun onLoadStage(code: Int) }
    external fun begin()
    external fun prepare(path: ByteArray)
    external fun count(prompt: ByteArray): Int
    external fun cpuAvailable(): Boolean
    external fun gpuDevice(backend: Int): Array<String>
    external fun gpuDriverInfo(backend: Int): Array<String>
    external fun backendInfo(): Array<String>
    external fun vulkanCacheStats(): LongArray
    external fun load(path: ByteArray, context: Int, batch: Int, threads: Int, gpu: Int, backend: Int,
        cacheDirectory: ByteArray?, cacheRevision: ByteArray?, cacheAttempt: ByteArray? = null,
        cacheEnabled: Boolean = true, progress: LoadCallback? = null): Int
    external fun resize(context: Int, batch: Int, threads: Int): Int
    external fun generate(prompt: ByteArray, continuation: Boolean, temperature: Float,
        topP: Float, topK: Int, penalty: Float, maxTokens: Int, callback: BytesCallback): LongArray
    external fun cancel()
    external fun shutdown()
}
