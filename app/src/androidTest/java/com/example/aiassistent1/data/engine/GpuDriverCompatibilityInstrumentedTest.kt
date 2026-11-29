package com.example.aiassistent1.data.engine

import android.content.Context
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.InferenceBackend.OPENCL
import com.example.aiassistent1.domain.model.InferenceBackend.VULKAN
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GpuDriverCompatibilityInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "gpu-driver-test-${UUID.randomUUID()}"
    private fun newCache(environment: String = "firmware-A/engine-1") =
        GpuDriverCompatibility(context.getSharedPreferences(file, Context.MODE_PRIVATE), environment)

    @After fun removeTestRecords() { context.deleteSharedPreferences(file) }

    @Test fun freshRuntimesSkipEachRejectedDriverAndRecheckAfterAnUpdate() {
        val probes = mutableListOf<InferenceBackend>()
        val first = newCache()
        for (backend in listOf(VULKAN, OPENCL)) {
            val reason = "Unsupported ${backend.displayName} driver"
            val failure = assertThrows(GpuExecutionException::class.java) {
                first.driverIdentity(backend) {
                    probes += backend
                    Bundle().apply { putString("unsupported", reason); putBoolean("incompatible", true) }
                }
            }
            assertEquals(reason, failure.message)
        }
        val second = newCache()
        for (backend in listOf(VULKAN, OPENCL)) {
            val failure = assertThrows(GpuExecutionException::class.java) {
                second.driverIdentity(backend) {
                    probes += backend
                    Bundle()
                }
            }
            assertEquals("Unsupported ${backend.displayName} driver", failure.message)
        }
        assertEquals(listOf(VULKAN, OPENCL), probes)
        for (changed in listOf("firmware-B/engine-1", "firmware-A/engine-2")) {
            assertEquals("driver", newCache(changed).driverIdentity(VULKAN) {
                probes += VULKAN
                Bundle().apply { putString("identity", "driver") }
            })
        }
        assertEquals(listOf(VULKAN, OPENCL, VULKAN, VULKAN), probes)
    }

    @Test fun transientErrorsAndCancellationAllowAnotherProbe() {
        assertThrows(GpuExecutionException::class.java) {
            newCache().driverIdentity(OPENCL) { Bundle().apply { putString("unsupported", "OpenCL GPU query failed") } }
        }
        assertThrows(CancellationException::class.java) {
            newCache().driverIdentity(OPENCL) { throw CancellationException("Cancelled during probe") }
        }
        assertEquals("working driver", newCache().driverIdentity(OPENCL) {
            Bundle().apply { putString("identity", "working driver") }
        })
    }
}
