package com.example.aiassistent1.data.model

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

/** Import feeds the same digest while copying. Older files are streamed once on first selection. */
internal class ModelFingerprint {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun update(buffer: ByteArray, count: Int) = digest.update(buffer, 0, count)

    fun finish(): String = digest.digest().joinToString("") { "%02x".format(it) }

    suspend fun read(file: File): String {
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                update(buffer, count)
            }
        }
        return finish()
    }
}
