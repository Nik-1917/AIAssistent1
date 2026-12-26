package com.example.aiassistent1.data.engine

import com.example.aiassistent1.data.model.GgufTestFile
import com.example.aiassistent1.data.model.GgufMetadataReader
import com.example.aiassistent1.data.model.ModelMemoryGuard
import com.example.aiassistent1.domain.interfaces.ModelProvider
import com.example.aiassistent1.domain.model.*
import com.example.aiassistent1.domain.usecase.textSnapshots
import com.example.aiassistent1.domain.usecase.runPerformanceTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import com.llamatik.library.platform.GenStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomaticComputeTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun systemPressureReleasesTheModelWithoutStartingAnotherBackend() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.beforeGenerate = { throw ModelAllocationException(ModelAllocationFailure.LOW_MEMORY, 512) }
            val failure = runCatching { engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList() }
                .exceptionOrNull()
            assertEquals(ModelAllocationFailure.LOW_MEMORY, (failure as ModelAllocationException).reason)
            assertEquals(listOf(InferenceBackend.VULKAN), runtime.loadedBackends)
            assertFalse(engine.isModelReady)
        }
    }

    @Test fun `discovery needs no model and filters devices independently`() = runBlocking {
        val runtime = Runtime().apply { unavailable = InferenceBackend.VULKAN }
        val provider = object : ModelProvider { override suspend fun getModelPath(): Result<String> = error("No GGUF selected") }
        val engine = LlamatikEngine(provider, GenerationParams(), Executors.newSingleThreadExecutor(), runtime)
        try {
            assertEquals(listOf(InferenceBackend.CPU, InferenceBackend.OPENCL), engine.availableBenchmarkBackends())
            runtime.cpuPresent = false
            assertEquals(listOf(InferenceBackend.OPENCL), engine.availableBenchmarkBackends())
            assertTrue(runtime.loadedBackends.isEmpty())
        } finally { engine.close() }
    }

    @Test fun `GPU still generates after 15 seconds and the final winner uses complete answers`() = runBlocking {
        fixture { engine, runtime, _ ->
            val prompts = mutableListOf<String>()
            runtime.beforeGenerate = { prompt ->
                prompts += prompt
                assertTrue(runtime.params.automaticMemory)
                when (runtime.params.inferenceBackend) {
                    InferenceBackend.CPU -> Thread.sleep(180)
                    InferenceBackend.VULKAN -> {
                        val cancelled = java.util.concurrent.CountDownLatch(1)
                        runtime.onCancel = { cancelled.countDown() }
                        assertFalse("GPU generation was cancelled", cancelled.await(15_100, TimeUnit.MILLISECONDS))
                        runtime.onCancel = null
                    }
                    InferenceBackend.OPENCL -> Unit
                }
            }
            val ready = PerformanceBenchmark().withCandidates(engine.availableBenchmarkBackends())
            val report = engine.benchmarkPerformance(ready) { current ->
                val active = current.measurements.firstOrNull { it.phase == BenchmarkPhase.GENERATING }
                if (active?.backend == InferenceBackend.VULKAN) {
                    val start = requireNotNull(active.startedMillis)
                    assertFalse(current.showSelection(start + 14_999))
                    assertTrue(current.showSelection(start + 15_000))
                    assertEquals(InferenceBackend.CPU, current.fastest)
                    assertNull(current.winner)
                }
            }
            assertEquals(InferenceBackend.entries, runtime.loadedBackends)
            assertEquals(1, prompts.toSet().size)
            assertTrue(prompts.first().contains("user\nhello\n"))
            assertEquals(InferenceBackend.OPENCL, report.winner)
            assertTrue(report.measurements.all { it.phase == BenchmarkPhase.ANSWERED && it.loadMillis != null })
            assertTrue(report.measurements[1].answerMillis!! >= 15_000)
            engine.benchmarkPerformance(report) { fail("Completed test must not emit progress") }
            assertEquals(3, runtime.loadedBackends.size)
            engine.ensureLoaded().getOrThrow()
            assertEquals("AUTO keeps its regular GPU order", InferenceBackend.VULKAN, runtime.loadedBackends.last())
        }
    }

    @Test fun `compatibility refresh filters a missing GPU without changing the saved report`() {
        val cpu = BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, answerMillis = 1234)
        val saved = PerformanceBenchmark("model.gguf", priority = InferenceBackend.OPENCL)
            .withCandidates(listOf(InferenceBackend.CPU, InferenceBackend.OPENCL)).withMeasurement(cpu)
        val refreshed = saved.forAvailableBackends(listOf(InferenceBackend.CPU, InferenceBackend.VULKAN))
        assertEquals(listOf(cpu, BackendMeasurement(InferenceBackend.VULKAN)), refreshed.measurements)
        assertNull(refreshed.priority)
        assertEquals(InferenceBackend.OPENCL, saved.priority)
    }

    @Test fun `CPU and GPU loading time never count toward the current GPU threshold`() {
        val devices = PerformanceBenchmark().withCandidates(InferenceBackend.entries)
        val cpu = devices.withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.GENERATING, startedMillis = 0))
        assertFalse(cpu.showSelection(60_000))
        val partial = cpu.withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, answerMillis = 25_000))
            .withMeasurement(BackendMeasurement(InferenceBackend.VULKAN, BenchmarkPhase.ANSWERED, answerMillis = 14_000))
        val loading = partial.withMeasurement(BackendMeasurement(InferenceBackend.OPENCL, BenchmarkPhase.LOADING, startedMillis = 0))
        assertFalse(loading.showSelection(60_000))
        val running = loading.withMeasurement(BackendMeasurement(InferenceBackend.OPENCL, BenchmarkPhase.GENERATING, startedMillis = 60_000))
        assertFalse(running.showSelection(74_999))
        assertTrue(running.showSelection(75_000))
    }

    @Test fun `restart resumes remaining backends and cannot credit a CPU fallback to a GPU`() = runBlocking {
        fixture { engine, runtime, _ ->
            var checkpoint = PerformanceBenchmark().withCandidates(engine.availableBenchmarkBackends())
            try {
                engine.benchmarkPerformance(checkpoint) { report ->
                    if (report.measurements.first().phase == BenchmarkPhase.ANSWERED) {
                        checkpoint = report
                        throw CancellationException("process stopped after checkpoint")
                    }
                }
                fail()
            } catch (_: CancellationException) { }
            runtime.unavailable = InferenceBackend.VULKAN
            runtime.failBeforeOutput = InferenceBackend.OPENCL
            val done = engine.benchmarkPerformance(checkpoint) {}
            assertEquals(listOf(InferenceBackend.CPU, InferenceBackend.OPENCL), runtime.loadedBackends)
            assertEquals(listOf(BenchmarkPhase.ANSWERED, BenchmarkPhase.SKIPPED, BenchmarkPhase.SKIPPED),
                done.measurements.map { it.phase })
            assertEquals(InferenceBackend.CPU, done.winner)
        }
    }

    @Test fun `benchmark can grow the context to finish the answer and rejects empty replies`() = runBlocking {
        fixture { engine, runtime, _ ->
            val ready = PerformanceBenchmark().withCandidates(listOf(InferenceBackend.CPU))
            runtime.outputChunks = listOf("""{"reply":"Hello""")
            runtime.stopReason = GenerationStopReason.CONTEXT_LIMIT
            val full = engine.benchmarkPerformance(ready) {}
            assertEquals("Hello world!", full.measurements.single().answer)
            assertEquals(InferenceBackend.CPU, full.winner)
            assertTrue(runtime.params.contextSize > GenerationParams.MIN_CONTEXT_SIZE)
            runtime.outputChunks = listOf("""{"role":"assistant"}""")
            runtime.stopReason = GenerationStopReason.EOS
            assertNull(engine.benchmarkPerformance(ready) {}.winner)
        }
    }

    @Test fun `confirming the actual AUTO backend preserves the live allocation for CPU and both GPUs`() = runBlocking {
        for (backend in InferenceBackend.entries) fixture { engine, runtime, _ ->
            runtime.unavailable = InferenceBackend.VULKAN.takeIf { backend == InferenceBackend.OPENCL }
            runtime.failLoad = backend == InferenceBackend.CPU
            engine.ensureLoaded().getOrThrow()
            assertEquals(backend, runtime.loadedBackends.last())
            val loads = runtime.loadedBackends.toList()
            val file = runtime.loadedFile
            val report = PerformanceBenchmark(file.name, file.length(), file.lastModified(), priority = backend)
            val settings = GenerationParams(computeMode = if (backend == InferenceBackend.CPU) ComputeMode.CPU else ComputeMode.AUTO,
                preferredGpu = backend.takeUnless { it == InferenceBackend.CPU })
            engine.updateParams(settings)
            assertTrue(engine.reuseBenchmarkBackend(report))
            assertEquals(settings.computeMode, runtime.params.computeMode)
            assertEquals(settings.preferredGpu, runtime.params.preferredGpu)
            assertNull(runtime.fallback)
            engine.ensureLoaded().getOrThrow()
            assertTrue(engine.isModelReady)
            assertEquals(loads, runtime.loadedBackends)
        }
    }

    @Test fun `confirmation only reuses the selected backend and matching live GGUF`() = runBlocking {
        fixture { engine, runtime, _ ->
            engine.ensureLoaded().getOrThrow()
            val file = runtime.loadedFile
            val report = PerformanceBenchmark(file.name, file.length(), file.lastModified(), priority = InferenceBackend.VULKAN)
            assertFalse(engine.reuseBenchmarkBackend(report.copy(modelName = "other.gguf")))
            assertFalse(engine.reuseBenchmarkBackend(report.copy(fileModified = report.fileModified + 1)))
            assertFalse(engine.reuseBenchmarkBackend(report.copy(fileSize = report.fileSize + 1)))
            assertFalse(engine.reuseBenchmarkBackend(report.copy(priority = InferenceBackend.OPENCL)))
            assertEquals(listOf(InferenceBackend.VULKAN), runtime.loadedBackends)
            engine.updateParams(GenerationParams(preferredGpu = InferenceBackend.OPENCL))
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.OPENCL), runtime.loadedBackends)
            engine.unload()
            assertFalse(engine.reuseBenchmarkBackend(report.copy(priority = InferenceBackend.OPENCL)))
        }
    }

    @Test fun `choosing OpenCL changes resident AUTO order and keeps Vulkan and CPU fallbacks`() = runBlocking {
        fixture { engine, runtime, _ ->
            engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(InferenceBackend.VULKAN, runtime.loadedBackends.last())
            val preferred = GenerationParams(preferredGpu = InferenceBackend.OPENCL)
            engine.updateParams(preferred)
            engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(InferenceBackend.OPENCL, runtime.loadedBackends.last())
            engine.updateParams(preferred.copy(computeMode = ComputeMode.CPU))
            engine.ensureLoaded().getOrThrow()
            assertEquals(InferenceBackend.CPU, runtime.loadedBackends.last())
            engine.updateParams(preferred)
            runtime.unavailable = InferenceBackend.OPENCL
            engine.ensureLoaded().getOrThrow()
            assertEquals(InferenceBackend.VULKAN, runtime.loadedBackends.last())
        }
        fixture { engine, runtime, _ ->
            runtime.failLoad = true
            engine.updateParams(GenerationParams(preferredGpu = InferenceBackend.OPENCL))
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(InferenceBackend.OPENCL, InferenceBackend.VULKAN, InferenceBackend.CPU), runtime.loadedBackends)
        }
    }

    @Test fun `single trial keeps other measurements and stop releases a blocking runtime without trying more GPUs`() = runBlocking {
        fixture { engine, runtime, _ ->
            val done = engine.benchmarkPerformance(PerformanceBenchmark().withCandidates(InferenceBackend.entries)) {}
                .copy(modelSha256 = "hash", priority = InferenceBackend.CPU)
            runtime.loadedBackends.clear()
            var draft = done
            engine.runPerformanceTest(done, InferenceBackend.OPENCL) { draft = it }
            assertEquals(listOf(InferenceBackend.OPENCL), runtime.loadedBackends)
            assertEquals(done.measurements.take(2), draft.measurements.take(2))
            assertNull(draft.priority)
            assertEquals("hash", draft.modelSha256)
            val previous = draft
            val started = CompletableDeferred<Unit>()
            val cancelled = java.util.concurrent.CountDownLatch(1)
            runtime.onCancel = { cancelled.countDown() }
            runtime.beforeGenerate = {
                started.complete(Unit)
                check(cancelled.await(5, TimeUnit.SECONDS)) { "Stop failed to reach the runtime" }
            }
            val trial = launch { engine.runPerformanceTest(previous, null) { draft = it } }
            withTimeout(5_000) { started.await(); trial.cancelAndJoin() }
            assertEquals(0L, cancelled.count)
            assertEquals(previous, draft)
            assertEquals(listOf(InferenceBackend.OPENCL, InferenceBackend.CPU), runtime.loadedBackends)
            engine.ensureLoaded().getOrThrow()
            assertTrue(engine.isModelReady)
        }
    }

    @Test fun `auto uses compatible GPU and explicit CPU skips device probing`() = runBlocking {
        fixture { engine, runtime, _ ->
            engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertTrue(runtime.loadedLayers.single() > 0)
            engine.updateParams(GenerationParams(computeMode = ComputeMode.CPU))
            val probes = runtime.probes
            engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(0, runtime.loadedLayers.last())
            assertEquals(probes, runtime.probes)
        }
    }

    @Test fun `both GPU allocation failures try OpenCL then CPU without restarting visible text`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.failLoad = true
            val events = engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.OPENCL, InferenceBackend.CPU), runtime.loadedBackends)
            assertTrue(runtime.loadedLayers.first() > 0)
            assertEquals(0, runtime.loadedLayers.last())
            assertTrue(events.none { it is GenerationEvent.Restart })
            assertEquals("cpu complete", (events.last() as GenerationEvent.Delta).text)
        }
    }

    @Test fun `Vulkan failure before output reaches OpenCL with identical layer count and a single ready callback`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.failBeforeOutput = InferenceBackend.VULKAN
            var ready = 0
            val events = engine.generateEventsForTask(emptyList(), GenerationTask.CHAT) { ready++ }.toList()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.OPENCL), runtime.loadedBackends)
            assertEquals(runtime.loadedLayers.first(), runtime.loadedLayers.last())
            assertEquals(listOf(GenerationEvent.Delta("gpu complete")), events)
            assertEquals(1, ready)
            assertTrue(requireNotNull(runtime.fallback).contains("Vulkan"))
        }
    }

    @Test fun `OpenCL partial output is replaced by CPU after Vulkan is unavailable`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.unavailable = InferenceBackend.VULKAN
            runtime.failGeneration = true
            val events = engine.generateEventsForTask(emptyList(), GenerationTask.CALENDAR).toList()
            assertEquals(listOf(InferenceBackend.OPENCL, InferenceBackend.CPU), runtime.loadedBackends)
            assertEquals(1, events.filterIsInstance<GenerationEvent.Restart>().size)
            assertTrue(requireNotNull(runtime.fallback).contains("OpenCL"))
        }
    }

    @Test fun `zero OpenCL budget and a too-small single buffer each select CPU`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.unavailable = InferenceBackend.VULKAN
            for (device in listOf(GpuDevice("Adreno", "id", 0, 1024), GpuDevice("Adreno", "id", null, 1024, 1))) {
                runtime.openClDevice = device
                engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
                assertEquals(InferenceBackend.CPU, runtime.params.inferenceBackend)
            }
        }
    }

    @Test fun `explicit loading also recovers from a GPU allocation failure`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.failLoad = true
            val stages = mutableListOf<ModelLoadStage>()
            engine.ensureLoaded { stages.add(it) }.getOrThrow()
            assertEquals(ModelLoadStage.PREPARING_GPU, stages.first())
            assertTrue(ModelLoadStage.LOADING_CACHE in stages)
            assertEquals(listOf(ModelLoadStage.INITIALIZING, ModelLoadStage.LOADING_MODEL,
                ModelLoadStage.VERIFYING), stages.takeLast(3))
            assertTrue(runtime.loadedLayers.first() > 0)
            assertEquals(0, runtime.loadedLayers.last())
            assertNotNull(runtime.fallback)
        }
    }

    @Test fun `first chat after startup can grow its context without budgeting resident weights again`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.unavailable = InferenceBackend.VULKAN
            engine.ensureLoaded().getOrThrow()
            val layers = runtime.loadedLayers.single()
            runtime.unavailable = null // A new task should keep the already loaded OpenCL weights.
            val model = requireNotNull(GgufMetadataReader.readMetadata(folder.root.listFiles()!!.single())?.memory)
            val minimum = AutomaticContextPolicy.minimumContext(32, GenerationTask.CHAT)
            val working = requireNotNull(ModelMemoryCalculator.cost(model, MemoryRuntimeSettings(false, 64, layers), minimum)).workingBytes
            val free = working * 8 / 7 + 1
            runtime.openClDevice = GpuDevice("Adreno", "driver", free, free * 2)
            engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(InferenceBackend.OPENCL, runtime.params.inferenceBackend)
            assertEquals(layers, runtime.params.gpuLayers)
            assertTrue(runtime.params.contextSize >= minimum)
        }
    }

    @Test fun `manual memory settings retain GPU to CPU recovery`() = runBlocking {
        fixture { engine, runtime, _ ->
            engine.updateParams(GenerationParams(automaticMemory = false, contextSize = 1024, maxTokens = 256))
            runtime.failLoad = true
            val events = engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.OPENCL, InferenceBackend.CPU), runtime.loadedBackends)
            assertTrue(runtime.loadedLayers.first() > 0)
            assertEquals(0, runtime.loadedLayers.last())
            assertEquals("cpu complete", (events.last() as GenerationEvent.Delta).text)
        }
    }

    @Test fun `CPU attempt replaces partial GPU response and announces readiness once`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.failGeneration = true
            var starts = 0
            val snapshots = engine.generateEventsForTask(emptyList(), GenerationTask.CHAT) { starts++ }
                .textSnapshots().toList()
            assertEquals(listOf("gpu partial", "cpu complete"), snapshots)
            assertEquals(1, starts)
            assertEquals(2, runtime.loadedLayers.size)
        }
    }

    @Test fun `cancelled GPU request never starts a CPU retry`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.cancelGeneration = true
            val failure = runCatching { engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertEquals(1, runtime.loadedLayers.size)
        }
    }

    @Test fun `cancellation during first GPU probe prevents both the next probe and CPU retry`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.unavailable = InferenceBackend.VULKAN
            runtime.onProbe = { engine.cancelGeneration() }
            val failure = runCatching { engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertEquals(1, runtime.probes)
            assertTrue(runtime.loadedBackends.isEmpty())
        }
    }

    @Test fun `ensureLoaded verifies a changed GGUF at the same path again`() = runBlocking {
        fixture { engine, runtime, _ ->
            engine.ensureLoaded().getOrThrow()
            engine.ensureLoaded().getOrThrow()
            assertEquals(1, runtime.loadedBackends.size)
            val file = requireNotNull(folder.root.listFiles()).single()
            assertTrue(file.setLastModified(file.lastModified() + 2000L))
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.VULKAN), runtime.loadedBackends)
        }
    }

    @Test fun fullOffloadUsesTheSelectedBackendForEveryMemoryAssessment() = runBlocking {
        fixture(blocks = 28) { engine, runtime, guard ->
            guard.maximumGpuLayers = 29
            runtime.unavailable = InferenceBackend.VULKAN
            runtime.openClDevice = GpuDevice("Adreno", "test", null, 0L)
            engine.generateEventsForTask(emptyList(), GenerationTask.CALENDAR).toList()
            assertEquals(listOf(29), runtime.loadedLayers)
            assertEquals(listOf(InferenceBackend.OPENCL), runtime.loadedBackends)
            assertEquals(setOf(InferenceBackend.OPENCL), guard.gpuAssessments)
        }
    }

    @Test fun `when only 28 layers fit go directly to CPU and recheck memory on fresh startup`() = runBlocking {
        fixture(blocks = 28) { engine, runtime, guard ->
            guard.maximumGpuLayers = 28
            engine.ensureLoaded().getOrThrow()
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(InferenceBackend.CPU), runtime.loadedBackends)
            assertEquals(1, runtime.probes)
            assertEquals(listOf(29), guard.assessedLayers)
            assertTrue(requireNotNull(runtime.fallback).contains("Недостаточно памяти"))
            assertEquals(ComputeMode.AUTO, runtime.params.computeMode)
            engine.unload()
            guard.maximumGpuLayers = 29
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(0, 29), runtime.loadedLayers)
            assertNull(runtime.fallback)
        }
    }

    @Test fun `even fully fitting models below 29 layers skip the GPU driver`() = runBlocking {
        for (blocks in listOf(24, 27)) fixture(blocks) { engine, runtime, guard ->
            engine.generateEventsForTask(emptyList(), GenerationTask.SUMMARY).toList()
            assertEquals(listOf(0), runtime.loadedLayers)
            assertEquals(0, runtime.probes)
            assertTrue(guard.assessedLayers.isEmpty())
            assertTrue(requireNotNull(runtime.fallback).contains("не менее 29"))
        }
    }

    @Test fun `29 of 33 is rejected but all 33 can run on GPU`() = runBlocking {
        fixture(blocks = 32) { engine, runtime, _ ->
            engine.ensureLoaded().getOrThrow()
            engine.unload()
            runtime.reportedLayers = 29
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(33, 33, 0), runtime.loadedLayers)
            assertTrue(requireNotNull(runtime.fallback).contains("29 из 33"))
        }
    }

    @Test fun `a saved upper bound cannot permit a slow partial load`() = runBlocking {
        fixture(blocks = 28) { engine, runtime, _ ->
            engine.updateParams(GenerationParams(gpuLayers = 2, preferredGpu = InferenceBackend.OPENCL))
            engine.generateEventsForTask(emptyList(), GenerationTask.CALENDAR).toList()
            assertEquals(listOf(InferenceBackend.CPU), runtime.loadedBackends)
            assertTrue(requireNotNull(runtime.fallback).contains("OpenCL"))
            assertTrue(requireNotNull(runtime.fallback).contains("2 из 29"))
        }
    }

    @Test fun `actual layer count is checked before startup publishes a ready model`() = runBlocking {
        fixture(blocks = 28) { engine, runtime, guard ->
            runtime.reportedLayers = 28
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(29, 0), runtime.loadedLayers)
            assertEquals(listOf(InferenceBackend.CPU), guard.readyBackends)
            assertTrue(requireNotNull(runtime.fallback).contains("28 из 29"))
            assertTrue(engine.isModelReady)
        }
    }

    @Test fun `automatic and manual requests discard short GPU loads before any output`() = runBlocking {
        for (automatic in listOf(true, false)) fixture(blocks = 28) { engine, runtime, guard ->
            engine.updateParams(GenerationParams(automaticMemory = automatic, contextSize = 1024,
                maxTokens = 256, preferredGpu = InferenceBackend.OPENCL))
            runtime.reportedLayers = 27
            var starts = 0
            val events = engine.generateEventsForTask(emptyList(), GenerationTask.CHAT) { starts++ }.toList()
            assertEquals(listOf(InferenceBackend.OPENCL, InferenceBackend.CPU), runtime.loadedBackends)
            assertEquals(listOf(InferenceBackend.CPU), guard.readyBackends)
            assertEquals(listOf(GenerationEvent.Delta("cpu complete")), events)
            assertEquals(1, starts)
            assertEquals(1, runtime.shutdowns)
        }
    }

    @Test fun `zero layer JNI rejection skips other drivers and releases before CPU`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.gpuError = "No model layers were offloaded to GPU"
            engine.ensureLoaded().getOrThrow()
            assertEquals(listOf(InferenceBackend.VULKAN, InferenceBackend.CPU), runtime.loadedBackends)
            assertEquals(1, runtime.shutdowns)
        }
    }

    @Test fun `benchmark skips GPU below the threshold without timing a CPU substitute`() = runBlocking {
        fixture(blocks = 28) { engine, runtime, _ ->
            runtime.reportedLayers = 26
            val candidates = PerformanceBenchmark().withCandidates(InferenceBackend.entries)
            val report = engine.benchmarkPerformance(candidates) {}
            assertEquals(InferenceBackend.entries, runtime.loadedBackends)
            assertEquals(listOf(BenchmarkPhase.ANSWERED, BenchmarkPhase.SKIPPED, BenchmarkPhase.SKIPPED),
                report.measurements.map { it.phase })
            assertEquals(InferenceBackend.CPU, report.winner)
        }
    }

    @Test fun `GPU memory rejection can still load the full request on CPU`() = runBlocking {
        fixture { engine, runtime, guard ->
            guard.maximumGpuLayers = 0
            val output = engine.generateEventsForTask(emptyList(), GenerationTask.SUMMARY).toList()
            assertEquals(listOf(0), runtime.loadedLayers)
            assertEquals("cpu complete", (output.last() as GenerationEvent.Delta).text)
            assertNotNull(runtime.fallback)
        }
    }

    @Test fun `stream larger than channel capacity drains while the runtime is blocking`() = runBlocking {
        fixture { engine, runtime, _ ->
            runtime.outputChunks = List(200) { "token" }
            val events = withTimeout(5_000) { engine.generateEventsForTask(emptyList(), GenerationTask.CHAT).toList() }
            assertEquals(200, events.filterIsInstance<GenerationEvent.Delta>().size)
        }
    }

    private suspend fun fixture(blocks: Int = 32, block: suspend (LlamatikEngine, Runtime, Guard) -> Unit) {
        val file = GgufTestFile().architecture().context(8192).memory(layers = blocks).write(folder.newFile())
        val provider = object : ModelProvider { override suspend fun getModelPath() = Result.success(file.path) }
        val executor = Executors.newSingleThreadExecutor()
        val runtime = Runtime(blocks + 1)
        val guard = Guard()
        val engine = LlamatikEngine(provider, GenerationParams(), executor, runtime, memoryGuard = guard)
        try { block(engine, runtime, guard) } finally {
            engine.close()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    private class Guard : ModelMemoryGuard {
        override val changes = MutableStateFlow(0L)
        var maximumGpuLayers = Int.MAX_VALUE
        val assessedLayers = mutableListOf<Int>()
        val readyBackends = mutableListOf<InferenceBackend>()
        val gpuAssessments = mutableSetOf<InferenceBackend>()
        override fun assess(file: File, params: GenerationParams): DeviceContextLimit {
            if (params.gpuLayers > 0) assessedLayers += params.gpuLayers
            if (params.gpuLayers > 0) gpuAssessments += params.inferenceBackend
            return if (params.gpuLayers > maximumGpuLayers) DeviceContextLimit(0, MemoryLimitStatus.INSUFFICIENT_MEMORY)
            else DeviceContextLimit(8192, MemoryLimitStatus.ESTIMATED)
        }
        override fun beforeLoad(): DeviceMemorySnapshot? = null
        override fun loaded(file: File, params: GenerationParams, before: DeviceMemorySnapshot?) {
            readyBackends += params.inferenceBackend
        }
        override fun unloaded() = Unit
        override fun refresh() = Unit
    }

    private class Runtime(private val totalLayers: Int = 33) : LlamaRuntime {
        var params = GenerationParams()
        var reportedLayers: Int? = null
        override fun gpuOffload() = GpuOffload(reportedLayers ?: params.gpuLayers, totalLayers)
        lateinit var loadedFile: File
        val loadedLayers = mutableListOf<Int>()
        val loadedBackends = mutableListOf<InferenceBackend>()
        var unavailable: InferenceBackend? = null
        var failBeforeOutput: InferenceBackend? = null
        var openClDevice: GpuDevice? = null
        var probes = 0
        var onProbe: () -> Unit = {}
        var failLoad = false
        var gpuError: String? = null
        var shutdowns = 0
        var failGeneration = false
        var cancelGeneration = false
        var fallback: String? = null
        var outputChunks: List<String>? = null
        var beforeGenerate: ((String) -> Unit)? = null
        var stopReason = GenerationStopReason.EOS
        var onCancel: (() -> Unit)? = null
        override var lastGeneration: GenerationResult? = null
        var cpuPresent = true
        override fun cpuAvailable() = cpuPresent
        override fun gpuDevice(path: String?, backend: InferenceBackend): GpuDevice? {
            probes++
            onProbe()
            if (backend == unavailable) return null
            if (backend == InferenceBackend.OPENCL) openClDevice?.let { return it }
            return GpuDevice("Test GPU", "driver-1", 64L * 1024 * 1024 * 1024, 64L * 1024 * 1024 * 1024)
        }
        override fun updateParams(params: GenerationParams, threads: Int, batchSize: Int) { this.params = params }
        override fun prepareTokenizer(path: String) = Unit
        override fun countTokens(prompt: String) = 32
        override fun loadWithProgress(path: String, onStage: ((ModelLoadStage) -> Unit)?): Boolean {
            onStage?.invoke(ModelLoadStage.LOADING_MODEL)
            if (params.gpuLayers > 0) onStage?.invoke(ModelLoadStage.LOADING_CACHE)
            return load(path)
        }
        override fun load(path: String): Boolean {
            loadedFile = File(path)
            loadedLayers += params.gpuLayers
            loadedBackends += params.inferenceBackend
            if (params.gpuLayers > 0) gpuError?.let { throw GpuExecutionException(it) }
            if (params.gpuLayers > 0 && failLoad) throw GpuExecutionException("GPU allocation failed")
            return true
        }
        override fun generateStream(prompt: String, stream: GenStream) {
            beforeGenerate?.invoke(prompt)
            if (params.gpuLayers > 0) {
                if (params.inferenceBackend == failBeforeOutput) throw GpuExecutionException("Kernel failed")
                if (cancelGeneration) throw CancellationException("User cancelled")
                if (failGeneration) { stream.onDelta("gpu partial"); throw GpuExecutionException("Device lost") }
            }
            val chunks = outputChunks ?: listOf(if (params.gpuLayers > 0) "gpu complete" else "cpu complete")
            chunks.forEach(stream::onDelta)
            lastGeneration = GenerationResult(stopReason, 32, 2, params.contextSize)
            stream.onComplete()
        }
        override fun resizeContext(context: Int, batch: Int, threads: Int) = true
        override fun continueStream(stream: GenStream) {
            stream.onDelta(""" world!"}""")
            lastGeneration = GenerationResult(GenerationStopReason.EOS, 32, 513, params.contextSize)
            stream.onComplete()
        }
        override fun recordFallback(reason: String?) { fallback = reason }
        override fun cancel() { onCancel?.invoke() }
        override fun shutdown() { shutdowns++ }
    }
}
