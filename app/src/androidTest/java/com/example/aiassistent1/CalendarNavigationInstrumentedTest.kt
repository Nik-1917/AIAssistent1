package com.example.aiassistent1

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.aiassistent1.data.engine.LlamaWorkerService
import com.example.aiassistent1.data.engine.RemoteLlamaRuntime
import com.example.aiassistent1.di.AppModule
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.ChatMessage
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.MessageRole
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.presentation.viewmodel.ChatViewModel
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import java.io.File
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class CalendarNavigationInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext
    private val settings get() = AppModule.provideSettingsRepository(app)
    private val chats by lazy { AppModule.provideChatRepository(app) }
    private lateinit var originalPage: AppNavigationState
    private lateinit var originalModel: String
    private var originalScrollPosition: ChatScrollPosition? = null
    private var transitionMessages = emptyList<ChatMessage>()
    private var fixture: File? = null
    private lateinit var activity: MainActivity
    private lateinit var vm: ChatViewModel

    @Before fun prepareModel() {
        originalPage = runBlocking { settings.navigationState.first() }
        originalModel = runBlocking { settings.selectedModel.filterNotNull().first() }
        val directory = requireNotNull(app.getExternalFilesDir("models"))
        if (InstrumentationRegistry.getArguments().getString("startupFixture") == "true" ||
            originalModel.isBlank() || !File(directory, originalModel).isFile) {
            directory.mkdirs()
            val file = File.createTempFile("startup-test-", ".gguf", directory)
            fixture = file
            // Android's asset merger expands the checked-in .gz fixture.
            instrumentation.context.assets.open("model-startup.gguf").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            runBlocking { settings.setSelectedModel(file.name) }
        }
    }

    @After fun restore() {
        if (::activity.isInitialized && !activity.isDestroyed) {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            await("закрытие Activity") { activity.isDestroyed }
        }
        runBlocking {
            transitionMessages.forEach { chats.deleteMessage(it.id) }
            originalScrollPosition?.let { settings.setChatScrollPosition(it) }
            if (::originalPage.isInitialized) settings.setNavigationState(originalPage)
            fixture?.let { file ->
                settings.setSelectedModel(originalModel)
                assertTrue(file.delete())
            }
        }
    }

    // Use the launcher so that Android allows a foreground session, including a return from Home.
    private fun launchApp() {
        val component = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component)
        val launch = instrumentation.uiAutomation.executeShellCommand(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${component.flattenToString()}"
        )
        ParcelFileDescriptor.AutoCloseInputStream(launch).bufferedReader().use {
            val output = it.readText()
            assertTrue(output, output.contains("Starting:") && !output.contains("Error:"))
        }
    }

    private fun resumedActivity(): MainActivity? {
        var result: MainActivity? = null
        instrumentation.runOnMainSync {
            result = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<MainActivity>().singleOrNull()
        }
        return result
    }

    private fun await(description: String, timeout: Long = 20_000, predicate: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (!predicate()) {
            if (SystemClock.elapsedRealtime() >= end) {
                val state = if (::vm.isInitialized) vm.uiState.value else null
                fail("Истекло время ожидания: $description. ${state?.navigationState}, ${state?.selectedModel}, " +
                    "${state?.modelAvailability}, ${state?.modelStartup}")
            }
            SystemClock.sleep(100)
        }
    }

    private fun label(text: String) = hasText(text) or hasContentDescription(text)

    private fun visible(text: String) = compose.onAllNodes(label(text))
        .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun click(text: String) {
        await(text) { visible(text) }
        compose.onNode(label(text)).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun openPage(page: AppNavigationState) {
        runBlocking { settings.setNavigationState(page) }
        launchApp()
        await("Activity") { resumedActivity() != null }
        activity = requireNotNull(resumedActivity())
        instrumentation.runOnMainSync { vm = ViewModelProvider(activity)[ChatViewModel::class.java] }
        val name = fixture?.name ?: originalModel
        await("выбранный GGUF и диалог") {
            val state = vm.uiState.value
            state.navigationState == page && state.selectedModel == name && state.modelAvailability == ModelAvailability.Available &&
                visible("ИИ не запущен")
        }
    }

    private fun startModel() {
        click("Запустить")
        awaitReady()
    }

    private fun awaitReady() {
        var sawWaitingDialog = false
        await("загрузка выбранной модели", 600_000) {
            val startup = vm.uiState.value.modelStartup
            if (sawWaitingDialog) {
                // Polling the ViewModel alone doesn't advance Compose's test clock.
                compose.mainClock.advanceTimeBy(100)
                assertNotEquals("Ожидание запуска отменено", ModelStartup.Idle, startup)
            }
            if (!sawWaitingDialog && startup is ModelStartup.Loading && startup.waitingForWorker &&
                visible("Ожидание запуска ИИ…") && visible("Отменить")) {
                sawWaitingDialog = true
                Log.i("ModelStartupTest", "Worker temporarily unavailable: waiting dialog and cancel action displayed")
            }
            startup == ModelStartup.Ready || startup is ModelStartup.Failed || startup == ModelStartup.StartDeclined
        }
        assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
        await("закрытие окна запуска") { !visible("ИИ не запущен") }
        val actual = vm.inferenceExecution.value
        assertNotNull(actual.backend)
        Log.i("ModelStartupTest", "Ready ${actual.modelName} ${actual.backend} ${actual.offloadedLayers}/${actual.totalLayers} init=${actual.initializationMillis}")
    }

    private fun workerPid(): Int = requireNotNull(app.getSystemService(ActivityManager::class.java)
        .runningAppProcesses.firstOrNull { it.uid == Process.myUid() && it.processName == "${app.packageName}:llm" }).pid

    @Test fun opensCalendarFromChatAndReturnsBack() {
        openPage(AppNavigationState(AppDestination.CHAT, isCalendarMode = false))
        startModel()
        val pid = workerPid()
        if (vm.uiState.value.shouldShowPerformanceBenchmark) click("Закрыть окно теста")
        click("Открыть календарь")
        click("Вернуться в чат")
        await("кнопка календаря") { visible("Открыть календарь") }
        assertEquals(pid, workerPid())
    }

    @Test fun swipesNavigateOnePageAtATimeInBothDirectionsWithoutWrapping() {
        val calendarChat = AppNavigationState(AppDestination.CHAT, isCalendarMode = true)
        val calendar = AppNavigationState(AppDestination.CALENDAR)
        val generalChat = AppNavigationState(AppDestination.CHAT, isCalendarMode = false)
        openPage(calendarChat)
        click("Закрыть окно запуска ИИ")

        fun swipeTo(left: Boolean, expected: AppNavigationState) {
            compose.onRoot().performTouchInput {
                val start = center.copy(x = width * if (left) 0.8f else 0.2f)
                swipe(start, start.copy(x = width - start.x))
            }
            await("переход на $expected") { vm.uiState.value.navigationState == expected }
            compose.waitForIdle()
            if (expected.destination == AppDestination.CALENDAR) {
                compose.onNodeWithTag("back_to_chat").assertIsDisplayed()
            } else {
                compose.onNodeWithTag("chat_profile").assertIsDisplayed()
                    .assertTextEquals(if (expected.isCalendarMode) "Календарь" else "Чат")
            }
            assertEquals(expected, runBlocking { settings.navigationState.first() })
        }

        swipeTo(left = false, calendarChat)
        swipeTo(left = true, calendar)
        swipeTo(left = true, generalChat)
        swipeTo(left = true, generalChat)
        swipeTo(left = false, calendar)
        swipeTo(left = false, calendarChat)
    }

    @Test fun generalChatRemainsVisibleWhileCalendarEntersFromLeft() =
        checkChatExit(isCalendarMode = false)

    @Test fun calendarChatRemainsVisibleWhileCalendarEntersFromRight() =
        checkChatExit(isCalendarMode = true)

    private fun checkChatExit(isCalendarMode: Boolean) {
        val source = AppNavigationState(AppDestination.CHAT, isCalendarMode)
        val general = ChatMessage(role = MessageRole.USER, content = "Тест перехода из обычного чата", chatId = "general")
        val calendar = ChatMessage(role = MessageRole.USER, content = "Тест перехода из календарного чата", chatId = "calendar")
        val outgoing = if (isCalendarMode) calendar else general
        val other = if (isCalendarMode) general else calendar
        transitionMessages = listOf(general, calendar)
        runBlocking {
            originalScrollPosition = settings.chatScrollPosition.first()
            transitionMessages.forEach { chats.saveMessage(it) }
            settings.setChatScrollPosition(ChatScrollPosition(anchorMessageId = outgoing.id))
        }
        openPage(source)
        click("Закрыть окно запуска ИИ")
        val profile = compose.onNodeWithTag("chat_profile")
        val profileName = if (isCalendarMode) "Календарь" else "Чат"
        val calendarBack = compose.onNodeWithTag("back_to_chat")
        compose.onNodeWithText(outgoing.content).assertIsDisplayed()
        profile.assertTextEquals(profileName)

        compose.mainClock.autoAdvance = false
        try {
            click("Открыть календарь")
            await("календарная сессия") { vm.uiState.value.navigationState?.destination == AppDestination.CALENDAR }
            var previousX: Float? = null
            repeat(3) {
                compose.mainClock.advanceTimeBy(64)
                profile.assertTextEquals(profileName)
                assertTrue("На уходящей странице должна быть исходная переписка", visible(outgoing.content))
                assertFalse("На уходящей странице появилась другая переписка", visible(other.content))
                val x = calendarBack.fetchSemanticsNode().positionInRoot.x
                previousX?.let {
                    assertTrue("Направление входа календаря, x: $it → $x", if (isCalendarMode) x < it else x > it)
                }
                previousX = x
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        calendarBack.assertIsDisplayed()
        profile.assertDoesNotExist()
        compose.onNodeWithText(outgoing.content).assertDoesNotExist()
    }

    @Test fun calendarPageSurvivesActivityRecreation() {
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        startModel()
        val pid = workerPid()
        val previous = activity
        instrumentation.runOnMainSync { previous.recreate() }
        await("пересозданный календарь") {
            val resumed = resumedActivity()
            resumed != null && resumed !== previous && visible("Вернуться в чат")
        }
        activity = requireNotNull(resumedActivity())
        instrumentation.runOnMainSync { assertSame(vm, ViewModelProvider(activity)[ChatViewModel::class.java]) }
        assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
        assertEquals(pid, workerPid())
        click("Вернуться в чат")
        await("кнопка календаря") { visible("Открыть календарь") }
    }

    @Suppress("DEPRECATION")
    private fun workerDetached() = app.getSystemService(ActivityManager::class.java).getRunningServices(Int.MAX_VALUE)
        .none { it.service.className.endsWith(".LlamaWorkerService") }

    private fun returnToOpenSettings() {
        pressHome()
        await("настройки в фоне") { activity.lifecycle.currentState == Lifecycle.State.CREATED }
        launchApp()
        await("возврат в настройки") {
            resumedActivity() === activity && vm.uiState.value.modelAvailability == ModelAvailability.Available &&
                visible("Настройки")
        }
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("ИИ не запущен").assertDoesNotExist()
    }

    @Test fun computeModeChangesOnlyAfterStartAndCancellationKeepsTheLiveModel() {
        assumeTrue("Use a temporary startup fixture", fixture != null)
        val name = requireNotNull(fixture).name
        fun savedMode() = runBlocking { settings.getParamsForModel(name, ModelProfile.CHAT).first().computeMode }
        val original = savedMode()
        fun chip(mode: ComputeMode) = compose.onNode(
            hasText(if (mode == ComputeMode.AUTO) "Авто" else "CPU") and hasClickAction())
        fun openComputeSettings(expected: ComputeMode) {
            click("Настройки модели")
            click("Вычисления")
            chip(expected).assertIsSelected()
        }
        fun choose(mode: ComputeMode) {
            chip(mode).performSemanticsAction(SemanticsActions.OnClick)
            chip(mode).assertIsSelected()
        }
        fun request(from: ComputeMode, to: ComputeMode) {
            openComputeSettings(from)
            choose(to)
            pressBack()
            await("подтверждение режима") { visible("ИИ не запущен") }
            compose.onNodeWithText(if (to == ComputeMode.CPU) "Выбран: CPU" else "Выбран: Авто").assertIsDisplayed()
            assertEquals(from, savedMode())
            assertEquals(ModelStartup.Ready, vm.uiState.value.modelStartup)
            assertEquals(ModelState.Ready, vm.uiState.value.modelState)
        }
        try {
            openPage(AppNavigationState(AppDestination.CHAT, isCalendarMode = false))
            startModel()
            if (vm.uiState.value.shouldShowPerformanceBenchmark) click("Закрыть окно теста")
            await("параметры модели") { vm.uiState.value.areModelParamsLoaded }
            val other = if (original == ComputeMode.AUTO) ComputeMode.CPU else ComputeMode.AUTO
            val pid = workerPid()
            val execution = vm.inferenceExecution.value
            for (back in listOf(false, true)) {
                request(original, other)
                if (back) pressBack() else click("Закрыть окно запуска ИИ")
                await("отмена переключения") { vm.uiState.value.pendingComputeMode == null && !visible("ИИ не запущен") }
                assertEquals(pid, workerPid())
                assertEquals(execution, vm.inferenceExecution.value)
                assertEquals(ModelState.Ready, vm.uiState.value.modelState)
                assertEquals(original, savedMode())
            }
            openComputeSettings(original)
            choose(other)
            choose(original)
            pressBack()
            compose.onNodeWithText("ИИ не запущен").assertDoesNotExist()
            assertEquals(execution, vm.inferenceExecution.value)
            for ((from, to) in listOf(original to other, other to original)) {
                request(from, to)
                startModel()
                await("сохранение нового режима") { vm.uiState.value.modelParams.computeMode == to }
                assertEquals(to, savedMode())
                assertEquals(to, vm.inferenceExecution.value.requestedMode)
                assertNull(vm.uiState.value.pendingComputeMode)
            }
        } finally {
            if (savedMode() != original) runBlocking { settings.setComputeMode(original) }
        }
    }

    @Test fun returnKeepsSettingsScrollAndShowsDismissedStartupOnlyAfterBack() {
        val page = AppNavigationState(AppDestination.CHAT, isCalendarMode = false)
        openPage(page)
        click("Закрыть окно запуска ИИ")
        click("Настройки модели")
        click("Модель")
        await("параметры чата") { visible("Потоки CPU") }
        val threads = compose.onNodeWithText("Потоки CPU")
        val position = threads.performScrollTo().assertIsDisplayed().fetchSemanticsNode().positionInRoot

        returnToOpenSettings()
        assertEquals(position, threads.fetchSemanticsNode().positionInRoot)
        threads.assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("ИИ не запущен").assertIsDisplayed()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        click("Закрыть окно запуска ИИ")
        assertEquals(page, vm.uiState.value.navigationState)

        click("Настройки модели")
        compose.onNodeWithText("Настройки").assertIsDisplayed()
        pressBack()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun releasedModelWaitsForSettingsToCloseInCalendarChat() {
        val page = AppNavigationState(AppDestination.CHAT, isCalendarMode = true)
        openPage(page)
        startModel()
        if (vm.uiState.value.shouldShowPerformanceBenchmark) click("Закрыть окно теста")
        click("Настройки модели")
        click("Экран")
        returnToOpenSettings()
        assertEquals(ModelStartup.Idle, vm.uiState.value.modelStartup)
        assertTrue(visible("Фиксация ориентации экрана"))
        pressBack()
        compose.onNodeWithText("ИИ не запущен").assertIsDisplayed()
        assertEquals(page, vm.uiState.value.navigationState)
    }

    @Test fun recreatingOpenSettingsKeepsSectionWithoutRequestingStartup() {
        openPage(AppNavigationState(AppDestination.CHAT, isCalendarMode = false))
        click("Закрыть окно запуска ИИ")
        click("Настройки модели")
        click("Экран")
        await("раздел экрана") { visible("Фиксация ориентации экрана") }
        val previous = activity
        instrumentation.runOnMainSync { previous.recreate() }
        await("восстановление настроек") {
            val current = resumedActivity()
            current != null && current !== previous && visible("Фиксация ориентации экрана")
        }
        activity = requireNotNull(resumedActivity())
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        pressBack()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun returningToSettingsDoesNotReopenDismissedLoadingProgress() {
        val page = AppNavigationState(AppDestination.CHAT, isCalendarMode = false)
        openPage(page)
        val queue = RemoteLlamaRuntime(app).requestMutex
        runBlocking { queue.lock() }
        try {
            click("Запустить")
            await("загрузка") { vm.uiState.value.modelStartup is ModelStartup.Loading }
            click("Закрыть окно запуска ИИ")
            click("Настройки модели")
            click("Экран")
            returnToOpenSettings()
            pressBack()
            assertTrue(vm.uiState.value.modelStartup is ModelStartup.Loading)
            compose.onAllNodes(isDialog()).assertCountEquals(0)
        } finally { queue.unlock() }
        awaitReady()
        assertEquals(page, vm.uiState.value.navigationState)
    }

    // Moving a task programmatically can skip the user-leaving signal.
    private fun pressHome() {
        assertTrue(instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
    }

    @Test fun repeatedHomeReleasesReadyModelBeforeStopAndAllowsRestart() {
        // Keep long runs in one instrumentation session so the runner doesn't stop :llm midway.
        val cycles = InstrumentationRegistry.getArguments().getString("homeCycles")?.toInt() ?: 5
        require(cycles > 0)
        val page = AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true)
        openPage(page)
        startModel()
        var stateAtPause: ModelStartup? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stateAtPause = vm.uiState.value.modelStartup
        }
        instrumentation.runOnMainSync { activity.lifecycle.addObserver(observer) }
        try {
            repeat(cycles) { index ->
                val pid = workerPid()
                instrumentation.runOnMainSync { stateAtPause = null }
                pressHome()
                await("выгрузка модели после нажатия Домой") {
                    activity.lifecycle.currentState == Lifecycle.State.CREATED && workerDetached()
                }
                instrumentation.runOnMainSync { assertEquals(ModelStartup.Idle, stateAtPause) }
                launchApp()
                await("возврат в календарь") { resumedActivity() === activity && visible("Запустить") }
                assertEquals(page, vm.uiState.value.navigationState)
                assertEquals(ModelStartup.Idle, vm.uiState.value.modelStartup)
                startModel()
                Log.i("ModelStartupTest", "Home ${index + 1}: idle at pause, detached, ready again. PID $pid -> ${workerPid()}")
            }
        } finally {
            instrumentation.runOnMainSync { activity.lifecycle.removeObserver(observer) }
        }
    }

    @Test fun backgroundReleasesReadyModelAndReturnAllowsManualStart() {
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        startModel()
        instrumentation.runOnMainSync { assertTrue(activity.moveTaskToBack(true)) }
        await("выгрузка модели в фоне") {
            activity.lifecycle.currentState == Lifecycle.State.CREATED && workerDetached() &&
                vm.uiState.value.modelStartup == ModelStartup.Idle
        }
        launchApp()
        await("возврат на тот же экран") { resumedActivity() === activity && visible("Запустить") }
        assertEquals(AppDestination.CALENDAR, vm.uiState.value.navigationState?.destination)
        assertEquals(ModelStartup.Idle, vm.uiState.value.modelStartup)
        startModel()
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        var finishingAtPause: ModelStartup? = null
        val callback = ActivityLifecycleCallback { screen, stage ->
            if (screen === activity && stage == Stage.PAUSED) finishingAtPause = vm.uiState.value.modelStartup
        }
        monitor.addLifecycleCallback(callback)
        try {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            await("освобождение сервиса после удаления задачи") { activity.isDestroyed && workerDetached() }
            instrumentation.runOnMainSync { assertEquals(ModelStartup.Idle, finishingAtPause) }
        } finally {
            monitor.removeLifecycleCallback(callback)
        }
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        assertEquals(ModelStartup.Idle, vm.uiState.value.modelStartup)
    }

    @Test fun switchingAwayDuringStartupResumesWithoutAnotherTap() {
        openPage(AppNavigationState(AppDestination.CHAT, isCalendarMode = false))
        // Hold the real engine queue so even a tiny fixture cannot finish before Android delivers ON_STOP.
        val queue = RemoteLlamaRuntime(app).requestMutex
        runBlocking { queue.lock() }
        try {
            click("Запустить")
            await("первый запуск") { vm.uiState.value.modelStartup is ModelStartup.Loading }
            instrumentation.runOnMainSync { assertTrue(activity.moveTaskToBack(true)) }
            await("переход в фон при загрузке") { activity.lifecycle.currentState == Lifecycle.State.CREATED }
            launchApp()
            await("возвращение до завершения очистки") { resumedActivity() === activity }
            assertTrue(vm.uiState.value.modelStartup is ModelStartup.Loading)
        } finally { queue.unlock() }
        awaitReady()
        assertEquals(AppDestination.CHAT, vm.uiState.value.navigationState?.destination)
    }

    @Test fun workerRetryCountdownKeepsItsDeadlineAcrossHome() {
        assumeTrue("Requires a temporary model and exerciseWorkerRefusal=true", fixture != null &&
            InstrumentationRegistry.getArguments().getString("exerciseWorkerRefusal") == "true")
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        val service = ComponentName(app, LlamaWorkerService::class.java)
        val packages = app.packageManager
        val original = packages.getComponentEnabledSetting(service)
        fun deadline() = (vm.uiState.value.modelStartup as? ModelStartup.Loading)?.retryAtElapsedMillis

        try {
            packages.setComponentEnabledSetting(service, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            click("Запустить")
            // Allow enough time for Android to stop and resume the Activity within one retry interval.
            await("пауза перед повтором", 30_000) {
                (deadline() ?: 0L) - SystemClock.elapsedRealtime() >= 8_000 && visible("Ожидание запуска ИИ…")
            }
            val scheduled = requireNotNull(deadline())
            instrumentation.runOnMainSync { assertTrue(activity.moveTaskToBack(true)) }
            await("переход в фон во время ожидания") { activity.lifecycle.currentState == Lifecycle.State.CREATED }
            await("часть паузы прошла в фоне") { scheduled - SystemClock.elapsedRealtime() <= 6_000 }
            launchApp()
            await("оставшиеся секунды в том же окне") {
                val seconds = (scheduled - SystemClock.elapsedRealtime() + 999) / 1_000
                resumedActivity() === activity && seconds in 1L..6L &&
                    visible("Повторим попытку автоматически через 00:0$seconds")
            }
            assertEquals(scheduled, deadline())
        } finally {
            packages.setComponentEnabledSetting(service, original, PackageManager.DONT_KILL_APP)
        }
        awaitReady()
        assertEquals(AppDestination.CALENDAR, vm.uiState.value.navigationState?.destination)
    }

    @Test fun switchingAwayDuringNativeLoadOfInstalledModelResumesWithoutAnotherTap() {
        assumeTrue("Requires the installed GGUF", fixture == null)
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        var stoppedAs: ModelStartup? = null
        instrumentation.runOnMainSync {
            activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) stoppedAs = vm.uiState.value.modelStartup
            })
            vm.startModel()
        }
        val loading = runBlocking { withTimeout(600_000) {
            vm.uiState.first { it.modelState == ModelState.Loading || it.modelStartup !is ModelStartup.Loading }
        } }
        assertEquals(ModelState.Loading, loading.modelState)
        pressHome()
        await("остановка экрана и отключение службы") {
            activity.lifecycle.currentState == Lifecycle.State.CREATED && workerDetached()
        }
        assertTrue("Запуск должен быть активен в ON_STOP: $stoppedAs", stoppedAs is ModelStartup.Loading)
        launchApp()
        awaitReady()
        assertEquals(originalModel, vm.uiState.value.selectedModel)
        assertEquals(AppDestination.CALENDAR, vm.uiState.value.navigationState?.destination)
    }

    @Test fun workerDeathReopensDialogAndAllowsRestart() {
        assumeTrue("Opt in to terminating the worker with exerciseWorkerDeath=true",
            InstrumentationRegistry.getArguments().getString("exerciseWorkerDeath") == "true")
        openPage(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))
        startModel()
        val pid = workerPid()
        Process.killProcess(pid)
        await("утрата рабочего процесса") { vm.uiState.value.modelStartup == ModelStartup.Idle && visible("ИИ не запущен") }
        startModel()
        assertNotEquals(pid, workerPid())
    }
}
