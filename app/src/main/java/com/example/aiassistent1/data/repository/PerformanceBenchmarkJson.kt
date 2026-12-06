package com.example.aiassistent1.data.repository

import com.example.aiassistent1.domain.model.BackendMeasurement
import com.example.aiassistent1.domain.model.BenchmarkPhase
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import org.json.JSONObject

/** Only completed attempts are checkpoints. A killed process resumes at the first unfinished row. */
internal fun PerformanceBenchmark.toStorage(): String = JSONObject().apply {
    put("model", modelName)
    put("size", fileSize)
    put("modified", fileModified)
    put("checked", compatibilityChecked)
    for (row in measurements) {
        put(row.backend.name, JSONObject().apply {
            if (row.phase.finished) {
                put("phase", row.phase.name)
                put("load", row.loadMillis)
                put("elapsed", row.answerMillis)
                put("answer", row.answer)
            }
        })
    }
}.toString()

internal fun readPerformanceBenchmark(json: String): PerformanceBenchmark {
    val data = JSONObject(json)
    val legacy = !data.has("checked")
    if (legacy && InferenceBackend.entries.any { !data.has(it.name) }) return PerformanceBenchmark()
    val rows = InferenceBackend.entries.mapNotNull { backend ->
        val row = data.optJSONObject(backend.name) ?: return@mapNotNull null
        val phase = when (row.optString("phase")) {
            "ANSWERED" -> BenchmarkPhase.ANSWERED
            "", "WAITING" -> BenchmarkPhase.WAITING
            "UNAVAILABLE" -> if (legacy) return@mapNotNull null else BenchmarkPhase.SKIPPED
            else -> BenchmarkPhase.SKIPPED
        }
        BackendMeasurement(backend, phase, row.optionalMillis("load"), row.optionalMillis("elapsed"),
            row.optString("answer"))
    }
    if (legacy && rows.none { it.phase == BenchmarkPhase.ANSWERED }) return PerformanceBenchmark()
    return PerformanceBenchmark(data.getString("model"), data.getLong("size"), data.getLong("modified"),
        rows, compatibilityChecked = legacy || data.optBoolean("checked"))
}

private fun JSONObject.optionalMillis(key: String): Long? = if (isNull(key)) null else getLong(key)
