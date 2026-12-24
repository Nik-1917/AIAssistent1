package com.example.aiassistent1.data.engine

import android.app.ActivityManager
import android.os.Bundle
import android.os.Debug
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Sampling runs in :llm, including while its Binder thread is blocked in JNI. */
internal class WorkerMemoryMonitor(private val manager: ActivityManager) {
    private val system = ActivityManager.MemoryInfo()
    private val process = Debug.MemoryInfo()
    private var initialAvailable = -1L
    private var peakPss = 0L
    private var peakGraphics = 0L
    private var drop = 0L
    @Volatile private var pressure = false
    private var finished = false
    private var valid = true

    @Synchronized private fun sample() {
        if (finished || pressure) return
        try {
            manager.getMemoryInfo(system)
            if (system.totalMem <= 0 || system.availMem !in 0..system.totalMem) {
                valid = false
                return
            }
            if (initialAvailable < 0) initialAvailable = system.availMem
            drop = maxOf(drop, initialAvailable - system.availMem)
            if (system.lowMemory || system.availMem <= system.threshold) {
                pressure = true
                NativeLlamaRuntime.cancel()
                return
            }
            Debug.getMemoryInfo(process)
            peakPss = maxOf(peakPss, process.totalPss * 1024L)
            peakGraphics = maxOf(peakGraphics, (process.getMemoryStat("summary.graphics")?.toLongOrNull() ?: 0) * 1024L)
        } catch (_: RuntimeException) {
            // A missing observation never entitles a later allocation to a smaller reserve.
            valid = false
        }
    }

    fun measure(reply: Bundle, execute: () -> Unit) {
        sample()
        val polling = sampler.scheduleWithFixedDelay(::sample, 300, 300, TimeUnit.MILLISECONDS)
        try {
            if (!pressure) execute()
        } finally {
            polling.cancel(false)
            // Wait out a pending sample. A late cancellation must never reach the next request.
            synchronized(this) {
                sample()
                finished = true
                reply.putBoolean("memoryPressure", pressure)
                if (valid && !pressure && peakPss > 0) {
                    reply.putLong("privateDirtyBytes", process.totalPrivateDirty * 1024L)
                    reply.putLong("peakPssBytes", peakPss)
                    reply.putLong("peakGraphicsBytes", peakGraphics)
                    reply.putLong("availableDropBytes", drop)
                }
            }
        }
    }

    private companion object {
        val sampler = Executors.newSingleThreadScheduledExecutor { Thread(it, "llm-memory").apply { isDaemon = true } }
    }
}
