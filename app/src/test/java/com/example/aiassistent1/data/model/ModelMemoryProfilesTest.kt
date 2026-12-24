package com.example.aiassistent1.data.model

import com.example.aiassistent1.domain.model.ModelMemoryPeaks
import org.junit.Assert.*
import org.junit.Test

class ModelMemoryProfilesTest {
    @Test fun staleOrMissingFingerprintNeverMatchesAnOverwrittenModel() {
        val original = ModelFileStamp("/models/m.gguf", 400, 1200)
        val sha = "12".repeat(32)
        ModelFingerprint.remember(original, sha)
        assertEquals(sha, ModelFingerprint.known(original))
        assertNull(ModelFingerprint.known(original.copy(modified = 1300)))
        assertNull(ModelFingerprint.known(original.copy(size = 401)))
        assertNull(ModelFingerprint.known(original.copy(path = "/models/other.gguf")))
        ModelFingerprint.remember(original, "unknown")
        assertNull(ModelFingerprint.known(original))
    }

    @Test fun boundedRecordRoundTripRejectsMalformedOrOverflowingHistory() {
        val peaks = ModelMemoryPeaks(5_000_000_000L, 8123, 11, 234, 3, 511)
        assertEquals(peaks, ModelMemoryProfiles.decode(ModelMemoryProfiles.encode(peaks, 12)))
        for (bad in listOf(null, "", "1,2,3", "1,2,3,0,1,-3,500", "1,2,3,0,0,99999999999,512",
            "1,2,broken,0,0,1,6", "1".repeat(161))) {
            assertNull(ModelMemoryProfiles.decode(bad))
        }
    }
}
