package com.example.aiassistent1.data.engine

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.InferenceBackend
import com.llamatik.library.platform.GenStream
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt in with timingBackend and gpuModel. The Qwen3 fixture produces complete UTF-8 pieces. */
@RunWith(AndroidJUnit4::class)
class InferenceTimingInstrumentedTest {
    @Test fun compareWorkerMetricsWithStreamDelivery() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("timingBackend"))
        val backend = InferenceBackend.valueOf(requireNotNull(args.getString("timingBackend")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val runtime = RemoteLlamaRuntime(app)
        try {
            runtime.beginRequest()
            args.getString("expectedGpuRejection")?.let { reason ->
                val failure = assertThrows(GpuExecutionException::class.java) { runtime.gpuDevice(null, backend) }
                assertTrue(failure.message, failure.message.orEmpty().contains(reason))
                instrumentation.addResults(Bundle().apply { putString("rejected", failure.message) })
                return
            }
            val name = requireNotNull(args.getString("gpuModel"))
            require(File(name).name == name)
            // An isolated test APK can stage its own private fixture without importing a user model.
            val file = File(app.cacheDir, "timing-$name").takeIf { it.isFile }
                ?: File(requireNotNull(app.getExternalFilesDir("models")), name)
            assertTrue(file.path, file.isFile)
            val layers = if (backend == InferenceBackend.CPU) 0 else args.getString("gpuLayers")?.toInt() ?: 29
            if (layers > 0) assertNotNull(runtime.gpuDevice(file.path, backend))
            val params = GenerationParams(contextSize = 1024, automaticMemory = false, maxTokens = 17,
                temperature = 0f, topK = 1, topP = 1f, repeatPenalty = 1f,
                gpuLayers = layers, inferenceBackend = backend)
            runtime.updateParams(params, threads = 4, batchSize = 64)
            assertTrue(runtime.load(file.path))
            // Keep both newlines separated even in the short version so the tokenizer cannot merge them.
            val prefix = "<|im_start|>user\n test"
            val suffix = "\nCount from 1 to 20, separated by commas.\n<|im_end|>\n<|im_start|>assistant\n"
            val short = prefix + suffix
            val prompt = prefix + " test".repeat(284 - runtime.countTokens(short)) + suffix
            val inputTokens = runtime.countTokens(prompt)
            assertEquals(284, inputTokens)
            val arrivals = mutableListOf<Long>()
            val stream = object : GenStream {
                override fun onDelta(text: String) { arrivals.add(System.nanoTime()) }
                override fun onComplete() = Unit
                override fun onError(message: String) = error(message)
            }
            runtime.generateStream(prompt, stream)
            val actual = runtime.executionState.value
            assertEquals(backend, actual.backend)
            assertEquals(layers, actual.offloadedLayers)
            assertTrue(actual.generatedTokens >= 2)
            assertEquals("Fixture must emit one complete piece per token", actual.generatedTokens, arrivals.size)
            val observedMs = (arrivals.last() - arrivals.first()) / 1e6
            val reportedMs = (actual.generatedTokens - 1) * 1000.0 / requireNotNull(actual.decodeTokensPerSecond)
            val prefillMs = inputTokens * 1000.0 / requireNotNull(actual.prefillTokensPerSecond)
            val firstMs = requireNotNull(actual.timeToFirstTokenMillis)
            instrumentation.addResults(Bundle().apply {
                putString("timing", "$actual input=$inputTokens prefillMs=$prefillMs " +
                    "firstToLastMs=$reportedMs observedMs=$observedMs")
            })
            // Only Binder delivery jitter separates the two clocks. TTFT also includes sampling and the first step.
            assertEquals(observedMs, reportedMs, maxOf(30.0, observedMs * 0.05))
            assertTrue(prefillMs > 0 && prefillMs <= firstMs + 1)
            assertTrue("Unaccounted prefill wait: ${firstMs - prefillMs} ms",
                firstMs - prefillMs < maxOf(1000.0, firstMs * 0.05))

            // A fresh single-token request must clear the previous rate.
            runtime.beginRequest()
            runtime.updateParams(params.copy(maxTokens = 1), threads = 4, batchSize = 64)
            runtime.generateStream(short, stream)
            val single = runtime.executionState.value
            assertEquals(1, single.generatedTokens)
            assertNotNull(single.timeToFirstTokenMillis)
            assertNull(single.decodeTokensPerSecond)
        } finally {
            runtime.shutdown()
            runtime.close()
        }
    }
}
