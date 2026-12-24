package com.example.aiassistent1.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InferenceTimingTest {
    @Test fun onlyIntervalsAfterTheFirstTokenCount() {
        assertEquals(4.0, requireNotNull(decodeTokensPerSecond(2, 250_000_000)), 0.0)
        assertEquals(3.2, requireNotNull(decodeTokensPerSecond(17, 5_000_000_000)), 1e-9)
    }

    @Test fun noRateWithoutTwoTokensAndPositiveElapsedTime() {
        assertNull(decodeTokensPerSecond(0, 0))
        assertNull(decodeTokensPerSecond(1, 1_000_000))
        assertNull(decodeTokensPerSecond(2, 0))
        assertNull(decodeTokensPerSecond(2, -1))
    }
}
