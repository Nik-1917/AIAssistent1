package com.example.aiassistent1.data.engine

import android.os.Build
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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Each invocation gets a new native process. Only named test fixtures under cacheDir may be changed. */
@RunWith(AndroidJUnit4::class)
class VulkanStartupCacheInstrumentedTest {
    @Test fun loadQ8AndGenerateInFreshProcess() {
        val args = InstrumentationRegistry.getArguments()
        val fixture = args.getString("vulkanCacheFixture")
        assumeTrue("Pass vulkanCacheFixture, gpuModel and cacheStage", fixture != null)
        require(requireNotNull(fixture).matches(Regex("[a-z0-9_]{1,32}")))
        val stage = requireNotNull(args.getString("cacheStage"))
        require(stage in setOf("disabled", "create", "warm", "damage", "revision", "unavailable"))
        val name = requireNotNull(args.getString("gpuModel"))
        require(File(name).name == name)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val model = File(requireNotNull(app.getExternalFilesDir("models")), name)
        assertTrue("Missing test GGUF: ${model.path}", model.isFile)
        val fixtureDir = File(app.cacheDir, "vulkan-test-$fixture").apply { mkdirs() }
        val dir = File(fixtureDir, if (stage == "unavailable") "blocked" else "entries")
        val control = File(fixtureDir, "control.json")
        fun snapshots() = dir.listFiles().orEmpty().filter { it.name.matches(Regex("p-[0-9a-f]{32}")) }
        when (stage) {
            "create" -> assertFalse("Use a fresh fixture for the first fill", dir.exists())
            "warm" -> assertTrue("Driver produced no reusable snapshot", snapshots().isNotEmpty())
            "damage" -> RandomAccessFile(snapshots().single(), "rw").use { file ->
                val offset = file.length() - 1
                file.seek(offset)
                val damaged = file.readUnsignedByte() xor 1
                file.seek(offset)
                file.write(damaged)
            }
            "unavailable" -> assertTrue(dir.isFile || dir.createNewFile())
        }
        val bridge = AutomaticLlamaBridge
        val expectedLayers = args.getString("gpuLayers")?.toInt() ?: 29
        val revision = "${BuildConfig.GPU_RUNTIME_REVISION}|${Build.FINGERPRINT}" +
            if (stage == "revision") "|simulated-update" else ""
        bridge.begin()
        try {
            val stages = mutableListOf<ModelLoadStage>()
            val start = SystemClock.elapsedRealtime()
            assertEquals(512, bridge.load(model.path.toByteArray(), 512, 64, 4, expectedLayers, 1,
                if (stage == "disabled") null else dir.path.toByteArray(), revision.toByteArray(),
                progress = { code -> modelLoadStage(code)?.let(stages::add) }))
            val loadWallMs = SystemClock.elapsedRealtime() - start
            val backend = bridge.backendInfo()
            assertEquals("VULKAN", backend[0])
            assertEquals(expectedLayers, backend[2].toInt())
            val atLoad = bridge.vulkanCacheStats()
            val loadStages = stages.toList()
            val noCache = listOf(ModelLoadStage.LOADING_MODEL, ModelLoadStage.PREPARING_CONTEXT, ModelLoadStage.VERIFYING)
            assertEquals(noCache, stages.filter { it in noCache }.distinct())
            assertTrue(stages.zipWithNext().all { (a, b) -> a != b })
            if (stage == "disabled" || stage == "unavailable") assertEquals(noCache, stages)
            if (atLoad[0] > 0) assertTrue(ModelLoadStage.LOADING_CACHE in stages)
            if (atLoad[1] > 0) assertTrue(stages.indexOf(ModelLoadStage.LOADING_CACHE) in
                0 until stages.indexOf(ModelLoadStage.CREATING_CACHE))
            if (atLoad[6] > 0 && atLoad[0] == 0L) assertTrue(ModelLoadStage.CREATING_CACHE in stages)
            assertEquals(atLoad[6] > 0, ModelLoadStage.SAVING_CACHE in stages)
            val answers = JSONArray()
            val generations = JSONArray()
            for (prefix in listOf("", "Example text. ".repeat(36))) {
                val prompt = "<|im_start|>user\n${prefix}2+2=?<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
                val output = ByteArrayOutputStream()
                val result = bridge.generate(prompt.toByteArray(), false, 0f, 1f, 1, 1f, 16,
                    object : AutomaticLlamaBridge.BytesCallback { override fun onBytes(bytes: ByteArray) = output.write(bytes) })
                val answer = output.toString("UTF-8")
                assertTrue("Empty answer", answer.isNotBlank())
                if (prefix.isEmpty()) assertTrue(answer, answer.contains('4'))
                assertTrue("No first token", result[6] >= 0)
                answers.put(answer)
                generations.put(JSONObject().put("promptTokens", result[1]).put("firstTokenMs", result[6] / 1e6))
            }
            if (!control.exists()) {
                assertEquals("Obtain a cache-disabled reference first", "disabled", stage)
                control.writeText(answers.toString())
            } else assertEquals("Greedy output changed", control.readText(), answers.toString())
            val final = bridge.vulkanCacheStats()
            assertEquals("Generation must not retain the startup listener", loadStages, stages)
            when (stage) {
                "warm" -> assertTrue("No validated snapshot was imported", final[0] > 0)
                "create", "revision", "damage" -> {
                    assertEquals(0L, final[0])
                    assertTrue("No snapshot published", final[6] > 0 && snapshots().isNotEmpty())
                    if (stage == "damage") assertTrue("No damaged snapshot rejected", final[1] > 0)
                }
                else -> assertTrue(final[0] == 0L && final[6] == 0L)
            }
            assertFalse(dir.list().orEmpty().any { it.startsWith("pending-") || it.startsWith("inflight-") })
            val report = JSONObject().put("stage", stage).put("pid", Process.myPid()).put("backend", backend[0])
                .put("loadStages", JSONArray(stages.map { it.name }))
                .put("device", backend[1]).put("layers", expectedLayers).put("loadWallMs", loadWallMs)
                .put("nativeMs", backend[4].toLong()).put("loadPipelineMs", atLoad[3] / 1e6)
                .put("totalPipelineMs", final[3] / 1e6).put("pipelineCalls", final[2]).put("importMs", final[4] / 1e6)
                .put("exportMs", final[5] / 1e6).put("imported", final[0]).put("rejected", final[1])
                .put("snapshotsWritten", final[6]).put("payloadBytes", final[7]).put("generations", generations)
                .put("answers", answers)
            instrumentation.addResults(Bundle().apply { putString("vulkanCacheReport", report.toString()) })
        } finally { bridge.shutdown() }
    }
}
