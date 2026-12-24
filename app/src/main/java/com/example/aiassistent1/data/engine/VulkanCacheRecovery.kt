package com.example.aiassistent1.data.engine

import com.example.aiassistent1.domain.interfaces.ModelWorkerStartDeclined
import com.example.aiassistent1.domain.model.ModelAllocationException
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** Retries only startup, only once, and only with evidence that this attempt imported a snapshot. */
internal class VulkanCacheRecovery(private val directory: File) {
    fun <T> load(cancelled: () -> Boolean, restartWorker: () -> Unit, call: (String, Boolean) -> T): T {
        val attempt = UUID.randomUUID().toString().replace("-", "")
        try {
            return call(attempt, true)
        } catch (failure: IllegalStateException) {
            if (failure is CancellationException || failure is ModelWorkerStartDeclined ||
                failure is ModelAllocationException) throw failure
            if (cancelled()) throw CancellationException("Запуск модели отменён")
            val marker = Regex("inflight-$attempt-[0-9a-f]{32}")
            if (directory.list()?.any(marker::matches) != true) throw failure
            restartWorker()
            if (cancelled()) throw CancellationException("Запуск модели отменён")
            // No recursive retry. Native begin takes the filesystem lock and cleans the abandoned snapshot.
            return call(attempt, false)
        }
    }
}
