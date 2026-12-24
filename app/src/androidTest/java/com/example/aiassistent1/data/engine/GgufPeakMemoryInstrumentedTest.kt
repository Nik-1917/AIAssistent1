package com.example.aiassistent1.data.engine

import android.app.ActivityManager
import android.os.Debug
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.data.model.DeviceModelMemoryGuard
import com.example.aiassistent1.data.model.GgufMetadataReader
import com.example.aiassistent1.data.model.ModelFileStamp
import com.example.aiassistent1.data.model.ModelFingerprint
import com.example.aiassistent1.data.model.ModelMemoryProfiles
import com.example.aiassistent1.domain.interfaces.ModelWorkerStartDeclined
import com.example.aiassistent1.domain.model.*
import com.example.aiassistent1.service.GenerationForegroundService
import com.llamatik.library.platform.GenStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in. One explicit backend per instrumentation invocation. No user prompts or settings written. */
@RunWith(AndroidJUnit4::class)
class GgufPeakMemoryInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val manager = app.getSystemService(ActivityManager::class.java)
    @Volatile private var phase = "baseline"

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    @Test fun profile() = runBlocking<Unit> {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("peakModel") && args.containsKey("peakBackend"))
        val backend = InferenceBackend.valueOf(requireNotNull(args.getString("peakBackend")))
        val file = requireNotNull(GgufMetadataReader.resolveInDirectory(
            requireNotNull(app.getExternalFilesDir("models")), requireNotNull(args.getString("peakModel"))))
        val metadata = requireNotNull(GgufMetadataReader.readMetadata(file)?.memory)
        val stamp = ModelFileStamp(file)
        val sha = ModelFingerprint().read(file)
        check(ModelFileStamp(file) == stamp)
        ModelFingerprint.remember(stamp, sha)
        val profiles = ModelMemoryProfiles(app)
        val cycles = (args.getString("peakCycles")?.toInt() ?: 2).also { require(it in 1..4) }
        Log.i("GgufPeak", "sha=$sha types=${metadata.tensorTypeCounts}")
        val context = args.getString("peakContext")?.toInt() ?: 512
        check(context in 512..minOf(8192, requireNotNull(GgufMetadataReader.readContextLength(file))))
        val cpu = backend == InferenceBackend.CPU
        val desired = GenerationParams(contextSize = context, automaticMemory = false, maxTokens = 32,
            cpuThreadsAuto = false, cpuThreads = 4,
            temperature = 0f, topK = 1, batchSizeAuto = false, batchSize = 64, inferenceBackend = backend,
            computeMode = if (cpu) ComputeMode.CPU else ComputeMode.AUTO,
            gpuLayers = if (cpu) 0 else requireNotNull(metadata.blockCount) + 1)
        val launcher = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component)
        check(shell("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
            "-f 0x10008000 -n ${launcher.flattenToString()}").contains("Status: ok"))
        val session = withContext(Dispatchers.Main) {
            GenerationForegroundService.acquire(app, GenerationForegroundService.Kind.Generation)
        }
        val runtime = RemoteLlamaRuntime(app)
        val guard = DeviceModelMemoryGuard.forAndroid(app) { RemoteLlamaRuntime.residentPrivateBytes.get() }
        val running = AtomicBoolean(true)
        var sampler: Thread? = null
        try {
            session.awaitReady()
            // Some phones temporarily refuse to bind after Android stops the previous test process.
            val deadline = SystemClock.elapsedRealtime() + 360_000
            while (true) {
                try {
                    runtime.beginRequest()
                    break
                } catch (declined: ModelWorkerStartDeclined) {
                    if (SystemClock.elapsedRealtime() >= deadline) throw declined
                    Thread.sleep(30_000)
                }
            }
            Thread.sleep(9_000) // Let activity and voice initialization settle before the baseline.
            val pid = manager.runningAppProcesses.single {
                it.uid == Process.myUid() && it.processName == "${app.packageName}:llm"
            }.pid
            val samples = File(app.cacheDir, "peak-$backend.csv")
            sampler = thread(name = "peak-samples") {
                samples.bufferedWriter().use { out ->
                    out.appendLine("startMs,endMs,phase,availKiB,thresholdKiB,low,workerPssKiB,graphicsKiB,rssKiB,hwmKiB,mainPssKiB,swapPssKiB")
                    val info = ActivityManager.MemoryInfo()
                    val main = Debug.MemoryInfo()
                    val total = Regex("""TOTAL PSS:\s+(\d+)\s+TOTAL RSS:\s+(\d+)\s+TOTAL SWAP PSS:\s+(\d+)""")
                    val graphics = Regex("""Graphics:\s+(\d+)""")
                    val hwm = Regex("""VmHWM:\s+(\d+)""")
                    while (running.get()) {
                        val start = SystemClock.elapsedRealtime()
                        val stage = phase
                        val dump = shell("dumpsys meminfo --local -s $pid")
                        val peak = hwm.find(File("/proc/$pid/status").readText())?.groupValues?.get(1)
                        manager.getMemoryInfo(info)
                        Debug.getMemoryInfo(main)
                        val end = SystemClock.elapsedRealtime()
                        val values = total.find(dump)?.groupValues
                        if (values != null && stage == phase) {
                            out.appendLine(listOf(start, end, stage, info.availMem / 1024, info.threshold / 1024,
                                info.lowMemory, values[1], graphics.find(dump)?.groupValues?.get(1),
                                values[2], peak, main.totalPss, values[3]).joinToString(","))
                            out.flush()
                        }
                        Thread.sleep(35)
                    }
                }
            }
            fun mark(next: String) {
                phase = next
                val peak = File("/proc/$pid/status").useLines { lines -> lines.first { it.startsWith("VmHWM:") } }
                Log.i("GgufPeak", "$backend $next t=${SystemClock.elapsedRealtime()} $peak")
            }
            fun generate(input: String, label: String) {
                mark("$label-prefill")
                runtime.generateStream(input, object : GenStream {
                    override fun onDelta(text: String) {
                        if (phase.endsWith("-prefill")) mark("$label-decode")
                    }
                    override fun onComplete() = Unit
                    override fun onError(message: String) = error(message)
                })
                val result = requireNotNull(runtime.lastGeneration)
                check(result.generatedTokens > 0 && result.reason != GenerationStopReason.CANCELLED)
                Log.i("GgufPeak", "$label $result")
            }
            Thread.sleep(800)
            val short = "<|im_start|>user\nНапиши числа от 1 до 50 через пробел.<|im_end|>\n<|im_start|>assistant\n"
            repeat(cycles) { cycle ->
                var params = desired
                var limit = guard.assess(file, params)
                val waitUntil = SystemClock.elapsedRealtime() + 12_000
                while (limit.maximumContext < context && SystemClock.elapsedRealtime() < waitUntil) {
                    Thread.sleep(2_000)
                    limit = guard.assess(file, params)
                }
                // Never silently run a GPU measurement on CPU. Report partial offload explicitly.
                while (limit.maximumContext < context && params.gpuLayers > 1) {
                    params = params.copy(gpuLayers = params.gpuLayers - 1)
                    limit = guard.assess(file, params)
                }
                val estimate = ModelMemoryCalculator.cost(metadata, MemoryRuntimeSettings(false, 64, params.gpuLayers), context)
                Log.i("GgufPeak", "$backend pid=$pid size=${file.length()} ctx=$context threads=4 batch=64 " +
                    "total=${limit.totalBytes} avail=${limit.availableBytes} reserve=${limit.reserveBytes} cost=$estimate")
                check(limit.maximumContext >= context) { limit.explanation }
                mark("$cycle-load")
                runtime.beginRequest()
                if (!cpu) checkNotNull(runtime.gpuDevice(file.path, backend))
                runtime.updateParams(params, 4, 64)
                check(runtime.load(file.path))
                val actual = runtime.executionState.value
                Log.i("GgufPeak", "confirmed=${actual.backend} device=${actual.deviceName} layers=${actual.offloadedLayers}")
                check(actual.backend == backend && actual.offloadedLayers == params.gpuLayers)
                mark("$cycle-ready")
                Thread.sleep(650)
                generate(short, "$cycle-short")
                if (cycle == 0 && args.getString("peakFull") != "false") {
                    mark("count")
                    var repeats = context
                    var input = short
                    repeat(5) {
                        input = " раз".repeat(repeats) + "\n" + short
                        repeats = (repeats + context - 48 - runtime.countTokens(input)).coerceIn(0, context * 2)
                    }
                    check(runtime.countTokens(input) in context - 64..context - 32)
                    generate(input, "full")
                }
                val key = requireNotNull(profiles.key(file, backend, params.gpuLayers, context, 64, 4))
                val peaks = requireNotNull(profiles.read(key))
                if (params.effectiveCpuThreads() == 4) check(profiles.lookup(file, params) == peaks)
                Log.i("GgufPeak", "cycle=$cycle $peaks")
                check(peaks.loadPssBytes > 0 && peaks.inferencePssBytes > 0 && peaks.completedLoads > 0)
                mark("$cycle-release")
                runtime.shutdown()
                runtime.awaitRelease()
                mark("$cycle-idle")
                Thread.sleep(600)
                check(sampler.isAlive && samples.length() > 300)
            }
        } finally {
            running.set(false)
            sampler?.join(5000)
            runtime.shutdown()
            runtime.close()
            withContext(Dispatchers.Main) { session.close() }
        }
    }
}
