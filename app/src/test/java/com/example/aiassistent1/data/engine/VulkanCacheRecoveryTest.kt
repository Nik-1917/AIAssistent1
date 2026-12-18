package com.example.aiassistent1.data.engine

import com.example.aiassistent1.domain.interfaces.ModelWorkerStartDeclined
import java.io.File
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VulkanCacheRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun marker(attempt: String) = File(temporary.root, "inflight-$attempt-${"a".repeat(32)}").apply { createNewFile() }

    @Test fun successfulLoadDoesNotRestartOrDisableCache() {
        var calls = 0
        val result = VulkanCacheRecovery(temporary.root).load({ false }, { fail("Unexpected restart") }) { _, enabled ->
            calls++; assertTrue(enabled); "loaded"
        }
        assertEquals("loaded", result)
        assertEquals(1, calls)
    }

    @Test fun importedSnapshotFailureRestartsBeforeOneUncachedAttempt() {
        val order = mutableListOf<String>()
        val result = VulkanCacheRecovery(temporary.root).load({ false }, { order += "restart" }) { attempt, enabled ->
            order += if (enabled) "cached" else "uncached"
            if (enabled) { marker(attempt); throw IllegalStateException("Native worker died") }
            "loaded"
        }
        assertEquals("loaded", result)
        assertEquals(listOf("cached", "restart", "uncached"), order)
    }

    @Test fun secondFailurePropagatesWithoutAnotherRestart() {
        var calls = 0
        var restarts = 0
        val failure = assertThrows(IllegalStateException::class.java) {
            VulkanCacheRecovery(temporary.root).load({ false }, { restarts++ }) { attempt, enabled ->
                calls++; marker(attempt)
                throw IllegalStateException(if (enabled) "cache failure" else "ordinary GPU failure")
            }
        }
        assertEquals("ordinary GPU failure", failure.message)
        assertEquals(2, calls)
        assertEquals(1, restarts)
    }

    @Test fun unrelatedAndMalformedMarkersDoNotRetryAnOrdinaryFailure() {
        marker("b".repeat(32))
        val original = IllegalStateException("Allocation failed")
        val caught = assertThrows(IllegalStateException::class.java) {
            VulkanCacheRecovery(temporary.root).load({ false }, { fail("Unexpected restart") }) { attempt, _ ->
                File(temporary.root, "inflight-$attempt-not-a-snapshot").createNewFile()
                throw original
            }
        }
        assertSame(original, caught)
    }

    @Test fun cancellationAndBackgroundReleaseNeverRetry() {
        for (direct in listOf(true, false)) {
            assertThrows(CancellationException::class.java) {
                VulkanCacheRecovery(temporary.root).load({ !direct }, { fail("Unexpected restart") }) { attempt, _ ->
                    marker(attempt)
                    if (direct) throw CancellationException("Cancelled")
                    throw IllegalStateException("Worker died after cancellation")
                }
            }
        }
    }

    @Test fun cancellationDuringRestartStopsBeforeTheSecondLoad() {
        var cancelled = false
        var calls = 0
        assertThrows(CancellationException::class.java) {
            VulkanCacheRecovery(temporary.root).load({ cancelled }, { cancelled = true }) { attempt, _ ->
                calls++; marker(attempt); throw IllegalStateException("Failed")
            }
        }
        assertEquals(1, calls)
    }

    @Test fun systemStartDeclineDoesNotRetryEvenWithAMarker() {
        assertThrows(ModelWorkerStartDeclined::class.java) {
            VulkanCacheRecovery(temporary.root).load({ false }, { fail("Unexpected restart") }) { attempt, _ ->
                marker(attempt); throw ModelWorkerStartDeclined()
            }
        }
    }
}
