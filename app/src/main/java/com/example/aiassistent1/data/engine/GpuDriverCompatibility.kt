package com.example.aiassistent1.data.engine

import android.content.SharedPreferences
import android.os.Bundle
import com.example.aiassistent1.domain.model.InferenceBackend

/** Stores only conclusive device-wide rejections. A supported GPU still needs a fresh memory budget. */
internal class GpuDriverCompatibility(
    private val preferences: SharedPreferences,
    private val environment: String,
) {
    fun driverIdentity(backend: InferenceBackend, rememberRejection: Boolean = true, inspect: () -> Bundle): String {
        val key = "system.${backend.name}"
        if (preferences.getString("$key.environment", null) == environment) {
            preferences.getString("$key.reason", null)?.let { throw GpuExecutionException(it) }
        }

        val info = inspect()
        val error = info.getString("unsupported").orEmpty()
        if (error.isEmpty()) return info.getString("identity").orEmpty()
        if (rememberRejection && info.getBoolean("incompatible")) {
            // The engine executor writes at most once per incompatible backend and environment.
            // Finish the write before falling back so the next process can skip the driver.
            preferences.edit().putString("$key.environment", environment).putString("$key.reason", error).commit()
        }
        throw GpuExecutionException(error)
    }
}
