package com.example.aiassistent1.data.model

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

/** Import feeds the same digest while copying. Older files are streamed once on first selection. */
internal class ModelFingerprint {
    companion object {
        // Reuse the digest already computed on import/selection. Never hash weights during admission.
        @Volatile private var selected: Pair<ModelFileStamp, String>? = null
        private val digestPattern = Regex("[0-9a-f]{64}")

        fun remember(stamp: ModelFileStamp, sha256: String) {
            selected = if (digestPattern.matches(sha256)) stamp to sha256 else null
        }

        fun known(stamp: ModelFileStamp): String? = selected?.takeIf { it.first == stamp }?.second
    }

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
