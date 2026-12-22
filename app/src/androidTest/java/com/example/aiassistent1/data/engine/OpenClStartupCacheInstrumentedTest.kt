package com.example.aiassistent1.data.engine

import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.BuildConfig
import com.example.aiassistent1.domain.model.ModelLoadStage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in, one instrumentation process per stage. Only files within the named test fixture are changed. */
@RunWith(AndroidJUnit4::class)
class OpenClStartupCacheInstrumentedTest {
    @Test fun loadInFreshProcess() {
        val args = InstrumentationRegistry.getArguments()
        val fixture = args.getString("cacheFixture")
        assumeTrue("Pass cacheFixture, gpuModel and cacheStage", fixture != null)
        require(requireNotNull(fixture).matches(Regex("[a-z0-9_]{1,32}")))
        val stage = requireNotNull(args.getString("cacheStage"))
        val name = requireNotNull(args.getString("gpuModel"))
        require(File(name).name == name)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val model = File(requireNotNull(app.getExternalFilesDir("models")), name)
        assertTrue(model.isFile)
        val fixtureDir = File(app.cacheDir, "opencl-test-$fixture").apply { mkdirs() }
        val dir = File(fixtureDir, when (stage) {
            "unavailable" -> "blocked"
            "cancel" -> "cancelled"
            "create", "restore", "damage", "revision" -> "entries"
            else -> error("Unknown cache stage")
        })
        fun files(prefix: String) = dir.listFiles().orEmpty().filter { it.name.startsWith(prefix) }
        val expected = File(fixtureDir, "control.txt")
        var damagedWeight: File? = null
        var originalByte = 0
        fun flipLastByte(file: File): Int = RandomAccessFile(file, "rw").use {
            it.seek(it.length() - 1)
            val previous = it.readUnsignedByte()
            it.seek(it.length() - 1)
            it.write(previous xor 1)
            previous
        }
        when (stage) {
            "create", "cancel" -> assertFalse("Use a fresh fixture", dir.exists())
            "unavailable" -> assertTrue(dir.createNewFile())
            "damage" -> {
                damagedWeight = files("w-").maxBy { it.length() }
                originalByte = flipLastByte(damagedWeight)
                flipLastByte(files("p-").maxBy { it.length() })
            }
            "restore" -> {
                assertTrue(files("w-").isNotEmpty())
                // A worker can be killed between writing a temporary entry and verification.
                File(dir, "pending/w-00000000000000000000000000000000").writeText("interrupted")
            }
        }
        val observedStaging = AtomicBoolean()
        val finished = AtomicBoolean()
        val bridge = AutomaticLlamaBridge
        bridge.begin()
        val canceller = if (stage == "cancel") thread {
            while (!finished.get() && File(dir, "pending").list().isNullOrEmpty()) Thread.sleep(20)
            if (!finished.get()) {
                observedStaging.set(true)
                bridge.cancel()
            }
        } else null
        try {
            val stages = mutableListOf<ModelLoadStage>()
            val started = SystemClock.elapsedRealtime()
            var loadError: IllegalStateException? = null
            val context = try {
                val revision = "${BuildConfig.GPU_RUNTIME_REVISION}|${android.os.Build.FINGERPRINT}" +
                    if (stage == "revision") "|test-revision-change" else ""
                bridge.load(model.path.toByteArray(), 512, 64, 4, 29, 2, dir.path.toByteArray(), revision.toByteArray(),
                    progress = { code -> modelLoadStage(code)?.let(stages::add) })
            } catch (e: IllegalStateException) { loadError = e; 0 }
            val millis = SystemClock.elapsedRealtime() - started
            if (stage == "cancel") {
                assertTrue("Cancellation occurred during staging", observedStaging.get())
                assertFalse(ModelLoadStage.SAVING_CACHE in stages)
                assertTrue(files("p-").isEmpty() && files("w-").isEmpty())
            } else {
                loadError?.let { throw it }
                assertEquals(512, context)
                val noCache = listOf(ModelLoadStage.LOADING_MODEL, ModelLoadStage.PREPARING_CONTEXT, ModelLoadStage.VERIFYING)
                assertEquals(noCache, stages.filter { it in noCache })
                assertTrue(stages.zipWithNext().all { (a, b) -> a != b })
                when (stage) {
                    "unavailable" -> assertEquals(noCache, stages)
                    "restore" -> assertEquals(listOf(ModelLoadStage.LOADING_CACHE), stages.filterNot { it in noCache })
                    else -> {
                        assertTrue(ModelLoadStage.CREATING_CACHE in stages)
                        assertEquals(ModelLoadStage.SAVING_CACHE, stages.last())
                        if (stage == "damage") assertTrue(ModelLoadStage.LOADING_CACHE in stages)
                    }
                }
                val backend = bridge.backendInfo()
                assertEquals("OPENCL", backend[0])
                assertEquals("29", backend[2])
                val reply = ByteArrayOutputStream()
                val prompt = "<|im_start|>user\n2+2=?<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
                bridge.generate(prompt.toByteArray(), false, 0f, 1f, 1, 1f, 16,
                    object : AutomaticLlamaBridge.BytesCallback { override fun onBytes(bytes: ByteArray) = reply.write(bytes) })
                val answer = reply.toString("UTF-8")
                assertTrue(answer, answer.contains('4'))
                if (stage == "create") {
                    assertTrue(files("p-").isNotEmpty() && files("w-").isNotEmpty())
                    expected.writeText(answer)
                } else assertEquals(expected.readText(), answer)
                damagedWeight?.let { file ->
                    RandomAccessFile(file, "r").use { it.seek(it.length() - 1); assertEquals(originalByte, it.readUnsignedByte()) }
                }
                val report = JSONObject().put("stage", stage).put("pid", Process.myPid()).put("backend", backend[0])
                    .put("loadStages", stages.joinToString())
                    .put("layers", backend[2].toInt()).put("nativeMs", backend[4].toLong()).put("wallMs", millis)
                    .put("answer", answer).put("programFiles", files("p-").size).put("weightFiles", files("w-").size)
                instrumentation.addResults(Bundle().apply { putString("openClCache", report.toString()) })
            }
            assertTrue(File(dir, "pending").list().isNullOrEmpty())
        } finally {
            finished.set(true)
            canceller?.join()
            bridge.shutdown()
        }
    }
}
