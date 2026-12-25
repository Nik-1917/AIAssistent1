package com.example.aiassistent1

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.aiassistent1.di.AppModule
import com.example.aiassistent1.domain.model.BenchmarkPhase
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.MessageRole
import com.example.aiassistent1.presentation.viewmodel.ChatViewModel
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ModelBenchmarkSetupInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun withApp(block: (ChatViewModel) -> Unit) {
        val app = instrumentation.targetContext
        val component = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component)
        val launch = instrumentation.uiAutomation.executeShellCommand(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${component.flattenToString()}"
        )
        ParcelFileDescriptor.AutoCloseInputStream(launch).bufferedReader().use {
            val output = it.readText()
            assertTrue(output, output.contains("Starting:") && !output.contains("Error:"))
        }
        var resumed: MainActivity? = null
        compose.waitUntil(30_000) {
            instrumentation.runOnMainSync {
                resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().singleOrNull()
            }
            resumed != null
        }
        val activity = requireNotNull(resumed)
        lateinit var vm: ChatViewModel
        instrumentation.runOnMainSync { vm = ViewModelProvider(activity)[ChatViewModel::class.java] }
        try {
            block(vm)
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            compose.waitUntil(30_000) { activity.isDestroyed }
        }
    }

    private fun checkFirstMicrophonePrompt(vm: ChatViewModel) {
        val app = instrumentation.targetContext
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return

        // Exercise the real system dialog without granting access or starting a recording.
        val automation = instrumentation.uiAutomation
        compose.onNodeWithContentDescription("Включить голосовой режим").performClick()
        compose.waitUntil(15_000) {
            automation.rootInActiveWindow?.packageName?.let { it != app.packageName } == true
        }
        try {
            assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
        } finally {
            assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        }
        compose.waitUntil(15_000) {
            automation.rootInActiveWindow?.packageName == app.packageName && !vm.isMicrophonePermissionPending
        }
        assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
        compose.onNodeWithText("ИИ не запущен").assertDoesNotExist()
    }

    @Test fun firstImportOffersSetupAndConfirmedModelCanRelaunchWithoutIt() {
        val app = instrumentation.targetContext
        val settings = AppModule.provideSettingsRepository(app)
        assumeTrue("Requires a fresh test installation", runBlocking {
            settings.isFirstRun.first() && settings.selectedModel.first { it != null }.isNullOrEmpty()
        })
        val source = File.createTempFile("benchmark-setup-", ".gguf", app.cacheDir)
        val imported = File(requireNotNull(app.getExternalFilesDir("models")), source.name)
        try {
            instrumentation.context.assets.open("model-startup.gguf").use { input ->
                source.outputStream().use { input.copyTo(it) }
            }
            withApp { vm ->
                compose.waitUntil(30_000) {
                    vm.uiState.value.navigationState != null && vm.uiState.value.modelAvailability == ModelAvailability.Missing
                }
                compose.onNodeWithText("Выбрать файл .gguf").assertExists()
                compose.onAllNodes(isDialog()).assertCountEquals(0)
                compose.onNodeWithContentDescription("Настройки модели").performClick()
                compose.onNodeWithText("Вычисления").performClick()
                compose.onNodeWithText("Тестирование мощностей").performScrollTo().assertIsNotEnabled()
                pressBack()

                // Deliver the picker result to the same importer used by both file buttons.
                instrumentation.runOnMainSync { vm.importModel(Uri.fromFile(source)) }
                compose.waitUntil(30_000) { vm.uiState.value.canOpenPerformanceBenchmark }
                compose.onNodeWithText("Тест производительности").assertDoesNotExist()
                compose.onNodeWithText("Запустить").performClick()
                compose.waitUntil(60_000) { vm.uiState.value.canTestModel }
                compose.onNodeWithText("Тест производительности").assertExists()
                assertTrue(requireNotNull(vm.uiState.value.benchmarkReport).measurements.all { it.phase == BenchmarkPhase.WAITING })
                compose.onNodeWithContentDescription("Тестировать CPU").performScrollTo().performClick()
                compose.waitUntil(60_000) {
                    val state = vm.uiState.value
                    state.canTestModel && state.benchmarkReport?.measurements?.any {
                        it.backend == InferenceBackend.CPU && it.phase.finished
                    } == true
                }
                compose.onNodeWithContentDescription("Выбрать мощность CPU").performScrollTo().performClick()
                val dialogRequest = vm.uiState.value.modelStartupDialogRequestId
                compose.onNodeWithText("Готово").performClick()
                compose.waitUntil(60_000) { !vm.uiState.value.showPerformanceBenchmark }
                assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
                assertEquals(InferenceBackend.CPU, vm.inferenceExecution.value.backend)
                assertEquals(ComputeMode.CPU, vm.inferenceExecution.value.requestedMode)
                compose.onNodeWithText("ИИ не запущен").assertDoesNotExist()
                checkFirstMicrophonePrompt(vm)
                val previousIds = vm.uiState.value.messages.map { it.id }.toSet()
                instrumentation.runOnMainSync {
                    vm.updateInputText("hello")
                    vm.sendInputDraft()
                }
                compose.waitUntil(60_000) { !vm.uiState.value.isProcessing }
                val sent = vm.uiState.value.messages.filterNot { it.id in previousIds }
                assertTrue(sent.any { it.role == MessageRole.USER && it.content == "hello" })
                assertTrue(vm.inferenceExecution.value.generatedTokens > 0)
                assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
                assertEquals(dialogRequest, vm.uiState.value.modelStartupDialogRequestId)
                compose.onNodeWithText("ИИ не запущен").assertDoesNotExist()
                assertEquals(InferenceBackend.CPU, runBlocking { settings.openPerformanceBenchmark()?.priority })

                // The missing-file check below opens an empty conversation.
                val chats = AppModule.provideChatRepository(app)
                runBlocking { sent.forEach { chats.deleteMessage(it.id) } }
            }
            withApp { vm ->
                compose.waitUntil(30_000) { vm.uiState.value.canOpenPerformanceBenchmark }
                compose.onNodeWithText("Запустить").performClick()
                compose.waitUntil(60_000) { vm.uiState.value.modelStartup == ModelStartup.Ready }
                compose.onAllNodes(isDialog()).assertCountEquals(0)
                compose.onNodeWithContentDescription("Настройки модели").performClick()
                compose.onNodeWithText("Вычисления").performClick()
                compose.onNodeWithText("Тестирование мощностей").performScrollTo().performClick()
                compose.onNodeWithText("Тест производительности").assertExists()
            }
            assertTrue(imported.delete())
            withApp { vm ->
                compose.waitUntil(30_000) {
                    vm.uiState.value.navigationState != null && vm.uiState.value.modelAvailability == ModelAvailability.Missing
                }
                assertEquals(source.name, vm.uiState.value.selectedModel)
                compose.onNodeWithText("Выбрать файл .gguf").assertExists()
                compose.onAllNodes(isDialog()).assertCountEquals(0)
            }
        } finally {
            runBlocking { if (settings.selectedModel.value == source.name) settings.setSelectedModel("") }
            imported.delete()
            source.delete()
        }
    }
}
