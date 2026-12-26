package com.example.aiassistent1.presentation.viewmodel

import com.example.aiassistent1.domain.formatter.withCalendarNotes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.aiassistent1.calendar.core.domain.SearchCalendarEventsUseCase
import com.example.aiassistent1.calendar.core.domain.ObserveCalendarEventsByIdUseCase
import com.example.aiassistent1.calendar.core.domain.CalendarCommandExecutor
import com.example.aiassistent1.calendar.core.domain.CalendarCommand
import com.example.aiassistent1.calendar.core.domain.CalendarCommandResult
import com.example.aiassistent1.data.model.ModelFileCatalog
import com.example.aiassistent1.data.model.ModelFingerprint
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.usecase.runPerformanceTest
import com.example.aiassistent1.domain.mapper.CalendarCommandMapper
import com.example.aiassistent1.domain.interfaces.ChatRepository
import com.example.aiassistent1.domain.interfaces.ChatContextRepository
import com.example.aiassistent1.domain.model.ChatContextChoice
import com.example.aiassistent1.domain.model.ChatHistoryPolicy
import com.example.aiassistent1.domain.usecase.ChatContextSession
import com.example.aiassistent1.domain.interfaces.CalendarDraftRepository
import com.example.aiassistent1.domain.interfaces.InputProvider
import com.example.aiassistent1.domain.interfaces.VoiceInputSessionChangedException
import com.example.aiassistent1.domain.interfaces.LLMEngine
import com.example.aiassistent1.domain.usecase.textSnapshots
import com.example.aiassistent1.domain.interfaces.SettingsRepository
import com.example.aiassistent1.domain.model.ScreenOrientation
import com.example.aiassistent1.domain.interfaces.SpeechPlayback
import com.example.aiassistent1.domain.interfaces.VoiceDraftRepository
import com.example.aiassistent1.domain.interfaces.SavedTextDraftRepository
import com.example.aiassistent1.domain.context.ModelContextBuilder
import com.example.aiassistent1.domain.model.CalendarAddParams
import com.example.aiassistent1.domain.model.CalendarSearchParams
import com.example.aiassistent1.domain.model.ChatMessage
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.AutomaticContextPolicy
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.ModelParameterProfiles
import com.example.aiassistent1.domain.model.FloatingControlPositions
import com.example.aiassistent1.domain.model.MessageRole
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.parser.AssistantResponseParser
import com.example.aiassistent1.domain.usecase.FormatCalendarFieldUseCase
import com.example.aiassistent1.domain.usecase.SendMessageUseCase
import com.example.aiassistent1.domain.usecase.ObserveAppSessionUseCase
import com.example.aiassistent1.domain.usecase.VoicePlaybackInputPolicy
import com.example.aiassistent1.domain.usecase.VoicePlaybackPreparation
import com.example.aiassistent1.domain.usecase.MessageSendFeedback
import com.example.aiassistent1.service.GenerationForegroundService
import com.example.aiassistent1.presentation.playback.SpeechPlaybackController
import com.example.aiassistent1.presentation.playback.SpeechPlaybackState
import com.example.aiassistent1.presentation.playback.SpeechStopReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class ChatViewModel(
    private val savedState: SavedStateHandle,
    private val context: Context,
    private val chatRepository: ChatRepository,
    private val sendMessage: SendMessageUseCase,
    private val llmEngine: LLMEngine,
    private val voiceInput: InputProvider? = null,
    private val voiceDraftRepository: VoiceDraftRepository,
    savedTextDraftRepository: SavedTextDraftRepository,
    private val inputDraftController: ChatInputDraftController,
    private val speechPlayback: SpeechPlayback? = null,
    private val settingsRepository: SettingsRepository,
    private val searchCalendarEvents: SearchCalendarEventsUseCase,
    private val assistantResponseParser: AssistantResponseParser,
    private val modelContextBuilder: ModelContextBuilder,
    private val formatCalendarField: FormatCalendarFieldUseCase,
    private val calendarCommandExecutor: CalendarCommandExecutor,
    private val calendarCommandMapper: CalendarCommandMapper,
    calendarDraftRepository: CalendarDraftRepository,
    private val chatContextRepository: ChatContextRepository,
    observeSavedCalendarEvents: ObserveCalendarEventsByIdUseCase,
    val calendarTimeZones: com.example.aiassistent1.domain.interfaces.CalendarTimeZoneRepository =
        com.example.aiassistent1.domain.interfaces.SystemCalendarTimeZoneRepository(),
) : ViewModel() {
    // Restoring a stopped task can create a new ViewModel without a matching onAppBackgrounded call.
    private var checkStartupAfterSettings = savedState.get<Boolean>(MODEL_SETTINGS_OPEN) == true
    private val mutableUiState = MutableStateFlow(ChatUiState(showModelSettings = checkStartupAfterSettings))
    private val calendarDraftController = CalendarDraftController(calendarDraftRepository, viewModelScope) { id ->
        withContext(Dispatchers.IO) { chatRepository.deleteCalendarDraftReply(id) }
    }
    private val savedCalendarCards = SavedCalendarCardsController(viewModelScope, observeSavedCalendarEvents::invoke) {
        Log.w(TAG, "Не удалось обновить карточки созданных событий", it)
    }
    private var calendarDraftVoiceTarget: Pair<String, CalendarEventField>? = null
    private val speechPlaybackController = speechPlayback?.let {
        SpeechPlaybackController(context, it)
    }
    private var generationJob: Job? = null
    private val messageSendFeedback = MessageSendFeedback(
        preferences = settingsRepository::readAudioPreferences,
        awaitInputStopped = { voiceInput?.stopAndAwait() },
        playSound = { com.example.aiassistent1.di.AppModule.provideAudioFeedbackManager(context).playMessageSentSound() },
        onFailure = { Log.w(TAG, "Не удалось воспроизвести сигнал отправки", it) },
    )
    private val contextDecisions = ChatContextDecisionGate()
    private var pendingContextRequest: PendingContextRequest? = null
    private var contextCancelResumeJob: Job? = null
    private data class PendingContextRequest(val job: Job, val chatId: String, val modelName: String,
        val conversation: ConversationVoiceSession.Ticket?)
    private val chatContextSession = ChatContextSession(llmEngine, chatContextRepository, modelContextBuilder)
    private val chatReplyTextStream = ChatReplyTextStream(assistantResponseParser) { raw, reason ->
        Log.w(TAG, "CHAT_REPLY_PARSE_ERROR: $reason")
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.d(TAG, "CHAT_RAW_MODEL_RESPONSE: ${raw.length} chars, first $MAX_LOGCAT_PAYLOAD_LENGTH")
            raw.take(MAX_LOGCAT_PAYLOAD_LENGTH).chunked(800).forEachIndexed { index, part ->
                Log.d(TAG, "CHAT_RAW_MODEL_RESPONSE[$index]: $part")
            }
        }
    }
    private val pendingChatMessages = PendingChatMessages()
    private var activeChatJob: Job? = null
    private var voiceDraftRestored = false
    private var voiceDraftRestoreInProgress = false
    private var openVoiceDraftAfterRestore = false
    private val voiceDraftPersistence = VoiceDraftPersistence(voiceDraftRepository, viewModelScope) { message ->
        mutableUiState.update { it.copy(error = message, voiceDraftStorageError = message) }
    }
    private val savedTextDraftController = SavedTextDraftController(savedTextDraftRepository, viewModelScope)
    private var activeVoiceInputSessionId: Long? = null
    private var activeVoiceInputPolicy: com.example.aiassistent1.domain.model.VoiceInputPolicy? = null
    private var activeVoiceConversation: ConversationVoiceSession.Ticket? = null
    private val voiceConversation = ConversationVoiceSession()
    private val chatClear = ChatClearController(voiceConversation)
    private val navigationWrites = Mutex()
    private var navigationRequestId = 0L
    private var requestedNavigation: AppNavigationState? = null
    private var nextVoiceModeNoticeId = 0L
    private var voiceStartJob: Job? = null
    private var voiceBackgroundSession: GenerationForegroundService.Session? = null
    private var paramsJob: Job? = null
    private val modelParamsWrites = Mutex()
    private val modelFilesMutex = Mutex()
    private val modelStartup = ModelStartupController(
        viewModelScope, mutableUiState, savedState, ::loadModelOnce, ::releaseBackgroundModel, ::onModelStartupFinished,
    )
    private var benchmarkJob: Job? = null
    private var compatibleBackends: List<InferenceBackend>? = null
    private var benchmarkCompatibilityJob: Job? = null
    private val modelParamsController = ModelParamsController(llmEngine)
    val automaticGeneration = llmEngine.automaticState
    val inferenceExecution = llmEngine.executionState
    private var voiceModeShutdownJob: Job? = null
    private var previousSpeechPlaybackState: SpeechPlaybackState = SpeechPlaybackState.Idle
    private var speechPlaybackConversation: ConversationVoiceSession.Ticket? = null
    private var isManualMessagePlayback = false
    private var awaitingInterruptedInput = false
    internal var isMicrophonePermissionPending = false
    private var manualVoiceInput = false
    private var listenOnVoiceReply = false
    private val mutableAudioActivity = MutableStateFlow(com.example.aiassistent1.domain.model.AudioSessionState.Idle)
    val audioActivity = mutableAudioActivity.asStateFlow()
    val personalKeywordControls: com.example.aiassistent1.domain.interfaces.PersonalKeywordControls?
        get() = voiceInput as? com.example.aiassistent1.domain.interfaces.PersonalKeywordControls
    private val mutableSummaryState = MutableStateFlow<String?>(null)
    val summaryState = mutableSummaryState.asStateFlow()
    private var summarizing = false
    private var wakeWordEnabled = false

    val uiState: StateFlow<ChatUiState> = mutableUiState.asStateFlow()
    val assistantDisplayName = settingsRepository.assistantDisplayName

    init {
        viewModelScope.launch {
            savedTextDraftController.state.collect { drafts ->
                mutableUiState.update { it.copy(savedTextDrafts = drafts) }
            }
        }
        viewModelScope.launch {
            inputDraftController.state.collect { draft ->
                mutableUiState.update { it.copy(inputDraft = draft) }
            }
        }
        viewModelScope.launch {
            contextDecisions.pressure.collect { pressure ->
                mutableUiState.update { it.copy(chatContextPressure = pressure) }
            }
        }
        viewModelScope.launch {
            try {
                chatContextRepository.observe("general").collect { settings ->
                    mutableUiState.update { it.copy(chatHistoryPolicy = settings.policy) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableUiState.update { it.copy(error = error.userMessage()) }
            }
        }
        viewModelScope.launch {
            calendarDraftController.state.collect { drafts ->
                pendingChatMessages.discardCalendarReplies(drafts.discardedReplyIds)
                mutableUiState.update { state ->
                    state.copy(calendarDrafts = drafts, messages = state.messages.filterNot(pendingChatMessages::isDiscarded))
                }
            }
        }
        viewModelScope.launch {
            savedCalendarCards.state.collect { cards ->
                mutableUiState.update { it.copy(savedCalendarCards = cards) }
            }
        }
        viewModelScope.launch {
            val linkedDrafts = calendarDraftController.state.map { state ->
                state.drafts.filter { it.savedEventId != null }
            }.distinctUntilChanged()
            val replies = uiState.map { if (it.isCalendarMode) it.messages else emptyList() }.distinctUntilChanged()
                .map { messages -> messages.asSequence().filter { it.chatId == "calendar" && it.role == MessageRole.ASSISTANT }
                    .map { it.id }.toSet() }.distinctUntilChanged()
            val displayZone = calendarTimeZones.state.map { it.zoneId to it.isLoaded }.distinctUntilChanged()
            combine(linkedDrafts, replies, displayZone) { drafts, ids, zone -> Triple(drafts, ids, zone) }
                .collect { (drafts, ids, zone) ->
                    savedCalendarCards.watch(drafts, ids.takeIf { zone.second }.orEmpty(), zone.first)
                }
        }
        observeAppSession()
        observeModelState()
        observeSettings()
        observeVoiceInput()
        observeVoiceInputErrors()
        observeSpeechPlayback()
        observeVoiceBackgroundSession()
        restoreVoiceDraft()
        updateAvailableModels()
        viewModelScope.launch {
            var previous: com.example.aiassistent1.domain.model.VoiceInputPolicy? = null
            settingsRepository.audioPreferences.collect { prefs ->
                wakeWordEnabled = prefs.wakeWordEnabled
                val policy = prefs.inputPolicy()
                val changed = previous != null && previous != policy
                previous = policy
                if (changed && uiState.value.isVoiceMode) {
                    stopVoiceInput()
                    val state = uiState.value
                    val speaking = isSpeechPlaybackActive()
                    if (speaking && prefs.voiceInterruptionEnabled) startVoiceInput()
                    else if (speaking) stopVoiceInput()
                    else if (!state.isProcessing && !speaking) startVoiceInput()
                }
            }
        }
        viewModelScope.launch { voiceInput?.observeActivity()?.collect { mutableAudioActivity.value = it } }
        viewModelScope.launch {
            voiceInput?.observeSpeechStart()?.collect { sessionId ->
                val preferences = settingsRepository.readAudioPreferences()
                if (sessionId == activeVoiceInputSessionId &&
                    voiceConversation.accepts(activeVoiceConversation, uiState.value.activeChatId) && uiState.value.isVoiceMode &&
                    VoicePlaybackInputPolicy.acceptsInterruption(preferences, activeVoiceInputPolicy) &&
                    isSpeechPlaybackActive()) {
                    awaitingInterruptedInput = true
                    cancelPendingVoiceModeShutdown()
                    speechPlaybackController?.stop(SpeechStopReason.NewMessage)
                }
            }
        }
        viewModelScope.launch {
            val manager = com.example.aiassistent1.di.AppModule.provideConferenceManager(context)
            kotlinx.coroutines.flow.combine(manager.summaryRequest, uiState) { id, state ->
                id?.takeIf { state.benchmarkResolved && state.modelStartup == ModelStartup.Ready &&
                    !state.needsPerformanceBenchmark && !state.isProcessing }
            }.distinctUntilChanged().collect { id ->
                if (id != null && llmEngine.isModelReady) {
                    manager.summaryHandled(id)
                    summarizeConference(id)
                }
            }
        }
    }

    fun prepareForConference() {
        setVoiceMode(false)
        stopVoiceInput()
        speechPlaybackController?.stop(SpeechStopReason.User)
    }

    fun summarizeConference(id: Long) {
        if (!checkModelReadyForRequest()) { mutableSummaryState.value = "Сначала запустите ИИ"; return }
        if (uiState.value.isClearingChat) { mutableSummaryState.value = "Дождитесь завершения очистки чата"; return }
        if (uiState.value.isProcessing) { mutableSummaryState.value = "Дождитесь завершения текущего ответа"; return }
        prepareForConference()
        summarizing = true
        mutableUiState.update { it.copy(isProcessing = true) }
        mutableSummaryState.value = "Создание выжимки…"
        generationJob = viewModelScope.launch {
            var session: GenerationForegroundService.Session? = null
            try {
                session = GenerationForegroundService.acquire(context, GenerationForegroundService.Kind.Generation)
                session.awaitReady()
                val currentState = uiState.value
                modelParamsController.applyForRequest(readRequestParams(currentState.selectedModel, currentState.modelProfile))
                val result = com.example.aiassistent1.domain.usecase.CreateConferenceSummaryUseCase(llmEngine,
                    com.example.aiassistent1.di.AppModule.provideConferenceRepository(context)).execute(id)
                mutableSummaryState.value = result.fold({ "Выжимка сохранена" }, { it.message ?: "Ошибка выжимки" })
            } catch (cancelled: CancellationException) {
                mutableSummaryState.value = "Создание выжимки остановлено"
                throw cancelled
            } catch (error: Exception) { mutableSummaryState.value = error.message ?: "Ошибка выжимки" }
            finally {
                summarizing = false
                modelParamsController.applyForRequest(uiState.value.modelParams)
                mutableUiState.update { it.copy(isProcessing = false, isStopping = false) }
                session?.close()
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.selectedModel.collectLatest { model ->
                if (model == null) return@collectLatest
                mutableUiState.update { it.copy(
                    selectedModel = model,
                    pendingComputeMode = null,
                    modelStartedBefore = false,
                    modelAvailability = ModelAvailability.Checking,
                    modelProfiles = ModelParameterProfiles(),
                    areModelParamsLoaded = false,
                    benchmarkResolved = false,
                    performanceBenchmark = null,
                    benchmarkDraft = null,
                    manualBenchmarkChoice = null,
                    showPerformanceBenchmark = false,
                    startupDialogDismissedAfterBenchmark = false,
                ) }
                resolveModelBenchmark(model)
                checkModelPresence(model)
                observeParams(model)
            }
        }
        viewModelScope.launch {
            settingsRepository.showDeleteMessageConfirmation.collect { show ->
                mutableUiState.update { it.copy(showDeleteMessageConfirmation = show) }
            }
        }
        viewModelScope.launch {
            settingsRepository.showClearChatConfirmation.collect { show ->
                mutableUiState.update { it.copy(showClearChatConfirmation = show) }
            }
        }
        viewModelScope.launch {
            settingsRepository.hideCurrentMonth.collect { hide ->
                mutableUiState.update { it.copy(hideCurrentMonth = hide) }
            }
        }
        viewModelScope.launch {
            settingsRepository.hideCurrentYear.collect { hide ->
                mutableUiState.update { it.copy(hideCurrentYear = hide) }
            }
        }
        viewModelScope.launch {
            settingsRepository.screenPreferences.collect { preferences ->
                mutableUiState.update { it.copy(screenPreferences = preferences) }
            }
        }
        viewModelScope.launch {
            settingsRepository.smoothResponseEnabled.collect { enabled ->
                mutableUiState.update { it.copy(smoothResponseEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.calendarModelReplyEnabled.collect { enabled ->
                mutableUiState.update { it.copy(calendarModelReplyEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.dialogueModeEnabled.collect { enabled ->
                mutableUiState.update { it.copy(dialogueModeEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.autoPlaybackEnabled.collect { enabled ->
                mutableUiState.update { it.copy(autoPlaybackEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.speechRate.collect { rate ->
                mutableUiState.update { it.copy(speechRate = rate) }
            }
        }
        viewModelScope.launch {
            settingsRepository.floatingControlPositions.collect { positions ->
                mutableUiState.update {
                    it.copy(
                        floatingControlPositions = positions,
                        isFloatingControlPositionsLoaded = true,
                    )
                }
            }
        }
    }

    private fun observeParams(modelName: String) {
        paramsJob?.cancel()
        paramsJob = viewModelScope.launch {
            combine(
                settingsRepository.getParamsForModel(modelName, ModelProfile.CALENDAR),
                settingsRepository.getParamsForModel(modelName, ModelProfile.CHAT),
            ) { calendar, chat -> ModelParameterProfiles(calendar, chat) }.collect { profiles ->
                if (uiState.value.selectedModel == modelName) {
                    mutableUiState.update { it.copy(modelProfiles = profiles, areModelParamsLoaded = true) }
                    applyCurrentModelParamsIfIdle()
                }
            }
        }
    }

    fun updateModelParams(modelName: String, profile: ModelProfile, params: GenerationParams) {
        viewModelScope.launch {
            modelParamsWrites.withLock {
                settingsRepository.updateParamsForModel(modelName, profile, params)
            }
        }
    }

    fun setComputeMode(mode: ComputeMode) {
        val state = uiState.value
        if (!state.showModelSettings || !state.areModelParamsLoaded || state.modelStartup is ModelStartup.Loading) return
        if (state.selectedModel.isBlank() || state.modelAvailability == ModelAvailability.Missing) {
            // No model to restart and no startup dialog available.
            viewModelScope.launch { modelParamsWrites.withLock { settingsRepository.setComputeMode(mode) } }
            return
        }
        mutableUiState.update { current ->
            current.copy(pendingComputeMode = mode.takeUnless { it == current.modelParams.computeMode })
        }
    }

    fun cancelComputeModeChange() {
        mutableUiState.update { state ->
            if (!state.confirmingComputeMode) state
            else state.copy(pendingComputeMode = null,
                modelStartup = if (llmEngine.isModelReady) ModelStartup.Ready else state.modelStartup)
        }
    }

    private suspend fun readRequestParams(modelName: String, profile: ModelProfile): GenerationParams =
        modelParamsWrites.withLock {
            settingsRepository.getParamsForModel(modelName, profile).first()
        }

    fun refreshModelMemory() = settingsRepository.refreshModelMemory()

    fun openModelSettings() {
        savedState[MODEL_SETTINGS_OPEN] = true
        mutableUiState.update { it.copy(showModelSettings = true) }
    }

    fun closeModelSettings() {
        val afterReturn = checkStartupAfterSettings
        clearSavedModelSettings()
        mutableUiState.update { state ->
            val needsStartup = afterReturn && state.modelStartup != ModelStartup.Ready &&
                state.modelStartup !is ModelStartup.Loading && state.modelState !is ModelState.Importing &&
                state.modelState != ModelState.Loading
            if (!needsStartup && state.pendingComputeMode == null) {
                state.copy(showModelSettings = false)
            } else {
                state.copy(
                    showModelSettings = false,
                    modelStartupDialogRequestId = state.modelStartupDialogRequestId + 1,
                    startupDialogDismissedAfterBenchmark = false,
                )
            }
        }
    }

    private fun clearSavedModelSettings() {
        checkStartupAfterSettings = false
        savedState.remove<Boolean>(MODEL_SETTINGS_OPEN)
    }

    private fun applyCurrentModelParamsIfIdle() {
        modelParamsController.applyWhenIdle(uiState.value, summarizing)
    }

    private fun onModelStartupFinished() {
        applyCurrentModelParamsIfIdle()
        if (uiState.value.benchmarkReport?.compatibilityChecked == false) checkBenchmarkCompatibility()
    }

    fun onAppForegrounded() {
        // A recreated screen may no longer have the original permission callback.
        isMicrophonePermissionPending = false
        refreshModelStatus()
        modelStartup.onForegrounded()
        if (uiState.value.benchmarkReport?.compatibilityChecked == false) checkBenchmarkCompatibility()
    }

    private fun refreshModelStatus() {
        if (uiState.value.modelStartup == ModelStartup.Ready && !uiState.value.isProcessing &&
            !llmEngine.isModelReady) {
            mutableUiState.update { it.copy(modelStartup = ModelStartup.Idle) }
        }
        checkModelPresence(settingsRepository.selectedModel.value)
        updateAvailableModels()
    }

    private fun readyForModelRequest(): Boolean =
        uiState.value.modelStartup == ModelStartup.Ready && llmEngine.isModelReady

    private fun checkModelReadyForRequest(): Boolean {
        val loaded = readyForModelRequest()
        if (loaded && uiState.value.benchmarkResolved && !uiState.value.needsPerformanceBenchmark) return true
        mutableUiState.update {
            it.copy(
                modelStartup = if (!loaded && it.modelStartup == ModelStartup.Ready) ModelStartup.Idle else it.modelStartup,
                modelStartupDialogRequestId = it.modelStartupDialogRequestId + 1,
                showPerformanceBenchmark = it.needsPerformanceBenchmark,
                startupDialogDismissedAfterBenchmark = false,
            )
        }
        return false
    }

    fun startModel() = launchModelStartup(runBenchmark = false)

    fun cancelModelWait() = modelStartup.cancelWait()

    fun startPerformanceBenchmark() = launchModelStartup(runBenchmark = true)

    fun testBackend(backend: InferenceBackend) = launchModelStartup(runBenchmark = true, only = backend)

    fun stopPerformanceBenchmark() {
        benchmarkJob?.cancel()
    }

    private fun launchModelStartup(runBenchmark: Boolean, only: InferenceBackend? = null) {
        val state = uiState.value
        if (!state.benchmarkResolved || state.modelStartup is ModelStartup.Loading || state.isProcessing ||
            state.modelState is ModelState.Importing || state.selectedModel.isBlank()) return
        if (runBenchmark) {
            val report = state.benchmarkReport ?: return
            if (!state.canTestModel || (only != null && report.measurements.none { it.backend == only })) return
            if (!llmEngine.isModelReady) {
                refreshModelStatus()
                return
            }
        } else if (state.showModelSettings || (readyForModelRequest() && !state.confirmingComputeMode) ||
            (state.confirmingComputeMode && (state.isStopping || state.modelAvailability != ModelAvailability.Available))) return
        modelStartup.start(ModelStartup.Loading(state.selectedModel, runBenchmark), only)
    }

    private suspend fun loadModelOnce(name: String, runBenchmark: Boolean, only: InferenceBackend?,
        onStage: (ModelLoadStage) -> Unit) {
        val session = GenerationForegroundService.acquire(context, GenerationForegroundService.Kind.Generation)
        try {
            session.awaitReady()
            modelFilesMutex.withLock {
                if (settingsRepository.selectedModel.first { it != null } != name) throw CancellationException()
                val state = uiState.value
                if (runBenchmark) {
                    check(llmEngine.isModelReady)
                    runBenchmarkTrial(requireNotNull(state.benchmarkReport), only)
                } else if (state.pendingComputeMode != null) {
                    // Serialized with model selection and profile saves. Only the first confirmed
                    // attempt commits the mode, so worker retries never repeat the unload.
                    modelParamsWrites.withLock { settingsRepository.setComputeMode(state.pendingComputeMode) }
                    mutableUiState.update { it.copy(pendingComputeMode = null) }
                    if (llmEngine.isModelReady) llmEngine.unload()
                }
                // A trial releases its allocation. Restore the saved mode with a small startup context.
                val settings = readRequestParams(name, state.modelProfile)
                modelParamsController.applyForRequest(settings.copy(
                    automaticMemory = true, contextSize = GenerationParams.MIN_CONTEXT_SIZE,
                    maxTokens = AutomaticContextPolicy.MINIMUM_ANSWER,
                    batchSizeAuto = false, batchSize = AutomaticContextPolicy.MINIMUM_BATCH,
                ))
                llmEngine.ensureLoaded(onStage).getOrThrow()
                check(llmEngine.isModelReady) { "Рабочий процесс модели завершился. Повторите запуск." }
                val hash = state.performanceBenchmark?.takeIf { it.modelName == name }?.modelSha256
                if (!state.modelStartedBefore && !hash.isNullOrBlank()) {
                    try {
                        settingsRepository.markModelStarted(hash)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.w(TAG, "Не удалось сохранить отметку о запуске модели", failure)
                    }
                }
            }
        } finally {
            session.close()
        }
    }

    private suspend fun resolveModelBenchmark(model: String) {
        benchmarkCompatibilityJob?.cancel()
        try {
            val saved = settingsRepository.openPerformanceBenchmark()
                ?.takeIf { model.isNotBlank() && it.modelName == model }
            val startedBefore = saved != null && settingsRepository.hasStartedModel(saved.modelSha256)
            if (settingsRepository.selectedModel.value != model) return
            val available = compatibleBackends
            val report = if (saved != null && saved.priority == null && available != null)
                saved.forAvailableBackends(available) else saved
            mutableUiState.update { it.copy(
                benchmarkResolved = true, performanceBenchmark = report,
                modelStartedBefore = startedBefore,
                benchmarkDraft = null, manualBenchmarkChoice = null,
                showPerformanceBenchmark = report != null && report.priority == null,
                startupDialogDismissedAfterBenchmark = false,
            ) }
            if (report != null && !report.compatibilityChecked) checkBenchmarkCompatibility()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableUiState.update { it.copy(benchmarkResolved = true,
                modelStartup = ModelStartup.Failed("Не удалось прочитать данные модели. Повторите запуск.")) }
        }
    }

    fun openPerformanceBenchmark() {
        val state = uiState.value
        if (!state.canOpenPerformanceBenchmark) return
        val saved = state.performanceBenchmark ?: return
        val report = compatibleBackends?.let { saved.forAvailableBackends(it) }
            ?: saved.copy(measurements = emptyList(), priority = null, compatibilityChecked = false)
        clearSavedModelSettings()
        mutableUiState.update { it.copy(
            showModelSettings = false,
            pendingComputeMode = null,
            benchmarkDraft = report, manualBenchmarkChoice = null, showPerformanceBenchmark = true,
            startupDialogDismissedAfterBenchmark = false,
            modelStartupDialogRequestId = it.modelStartupDialogRequestId + 1,
        ) }
        if (!report.compatibilityChecked) checkBenchmarkCompatibility()
    }

    fun checkBenchmarkCompatibility() {
        val state = uiState.value
        val pending = state.benchmarkReport ?: return
        val previous = state.performanceBenchmark ?: pending
        // Probing also binds :llm. A return to the idle dialog must not start a worker on its own.
        if (modelStartup.backgrounded || !readyForModelRequest() || pending.measurements.isNotEmpty() ||
            benchmarkCompatibilityJob?.isActive == true) return
        mutableUiState.update { it.copy(benchmarkDraft = pending.copy(compatibilityChecked = false)) }
        benchmarkCompatibilityJob = viewModelScope.launch {
            modelStartup.awaitRelease()
            val backends = try {
                benchmarkMutex.withLock { llmEngine.availableBenchmarkBackends() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            compatibleBackends = backends.takeIf { it.isNotEmpty() }
            val checked = previous.forAvailableBackends(backends)
            mutableUiState.update { current ->
                // A compatibility refresh in Settings must not overwrite a confirmed priority.
                if (previous.priority == null) current.copy(performanceBenchmark = checked, benchmarkDraft = null)
                else if (current.showPerformanceBenchmark) current.copy(benchmarkDraft = checked)
                else current
            }
        }
    }

    private suspend fun runBenchmarkTrial(report: PerformanceBenchmark, only: InferenceBackend?) = coroutineScope {
        // Stop cancels only the trial. Its parent still owns the foreground service and restores the model.
        val trial = launch(start = CoroutineStart.LAZY) {
            benchmarkMutex.withLock {
                llmEngine.runPerformanceTest(report, only) { progress ->
                    mutableUiState.update { if (it.showPerformanceBenchmark) it.copy(benchmarkDraft = progress) else it }
                }
            }
        }
        benchmarkJob = trial
        try {
            trial.join()
        } finally {
            benchmarkJob = null
        }
    }

    fun chooseBenchmarkBackend(backend: InferenceBackend) {
        mutableUiState.update { state ->
            if (state.showPerformanceBenchmark && !state.savingBenchmark &&
                state.benchmarkReport?.measurements?.any { it.backend == backend } == true)
                state.copy(manualBenchmarkChoice = backend) else state
        }
    }

    fun confirmPerformanceBenchmark() {
        val state = uiState.value
        if (!state.canTestModel) return
        val selected = state.benchmarkSelection ?: return
        val report = state.benchmarkReport?.copy(priority = selected) ?: return
        mutableUiState.update { it.copy(savingBenchmark = true) }
        viewModelScope.launch {
            modelFilesMutex.withLock {
                try {
                    modelParamsWrites.withLock { settingsRepository.confirmPerformanceBenchmark(report) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableUiState.update { it.copy(savingBenchmark = false, error = "Не удалось сохранить выбранную мощность.") }
                    return@launch
                }

                // The trial restored the old mode. Apply the first confirmed choice before accepting requests.
                if (state.needsPerformanceBenchmark && !modelStartup.backgrounded && !llmEngine.reuseBenchmarkBackend(report)) {
                    modelStartup.start(ModelStartup.Loading(report.modelName))
                }
            }
            // Startup reads the saved settings under modelFilesMutex. Leave worker retries to its usual dialog.
            uiState.first { current ->
                val loading = current.modelStartup as? ModelStartup.Loading
                loading == null || loading.waitingForWorker || loading.fileName != report.modelName
            }
            mutableUiState.update {
                if (it.selectedModel != report.modelName) it.copy(savingBenchmark = false)
                else it.copy(performanceBenchmark = report, benchmarkDraft = null, manualBenchmarkChoice = null,
                    showPerformanceBenchmark = false, savingBenchmark = false)
            }
        }
    }

    fun closePerformanceBenchmark() {
        mutableUiState.update { if (it.savingBenchmark) it else it.copy(showPerformanceBenchmark = false,
            benchmarkDraft = null, manualBenchmarkChoice = null, startupDialogDismissedAfterBenchmark = true) }
    }

    private fun updateAvailableModels() {
        viewModelScope.launch {
            modelFilesMutex.withLock { refreshAvailableModels() }
        }
    }

    private suspend fun refreshAvailableModels() {
        val models = withContext(Dispatchers.IO) {
            context.getExternalFilesDir("models")?.let { ModelFileCatalog(it).list() }.orEmpty()
        }
        mutableUiState.update { it.copy(availableModels = models) }
    }

    private fun modelFileCatalog(): ModelFileCatalog = ModelFileCatalog(
        requireNotNull(context.getExternalFilesDir("models")) { "Папка приложения недоступна" }
    )

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            modelFilesMutex.withLock {
                try {
                    mutableUiState.update { it.copy(modelState = ModelState.Importing(0f)) }
                    val (importedFileName, sha256) = withContext(Dispatchers.IO) {
                        val contentResolver = context.contentResolver
                        val fileName = requireModelFileName(getFileName(uri))
                        val targetDir = context.getExternalFilesDir("models") ?: error("Папка приложения недоступна")
                        check(targetDir.exists() || targetDir.mkdirs()) { "Не удалось создать папку моделей" }
                        val catalog = modelFileCatalog()
                        val targetFile = catalog.file(fileName)
                        require(!targetFile.exists()) { "Модель с таким именем уже импортирована" }
                        catalog.requireSpaceForAnother()

                        val totalSize = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                        if (totalSize >= 0) {
                            require(totalSize <= MAX_MODEL_FILE_BYTES) { "Размер модели превышает 8 ГБ" }
                            require(totalSize <= targetDir.usableSpace) { "Недостаточно места для импорта модели" }
                        }

                        val inputStream = contentResolver.openInputStream(uri) ?: error("Не удалось открыть файл")
                        val temporaryFile = File.createTempFile("model_", ".part", targetDir.canonicalFile)
                        val fingerprint = ModelFingerprint()
                        val buffer = ByteArray(1024 * 1024)
                        var bytesCopied = 0L
                        try {
                            inputStream.use { input ->
                                FileOutputStream(temporaryFile).use { output ->
                                    while (true) {
                                        val bytesRead = input.read(buffer)
                                        if (bytesRead == -1) break
                                        bytesCopied += bytesRead
                                        require(bytesCopied <= MAX_MODEL_FILE_BYTES) { "Размер модели превышает 8 ГБ" }
                                        output.write(buffer, 0, bytesRead)
                                        fingerprint.update(buffer, bytesRead)
                                        if (totalSize > 0) {
                                            val progress = bytesCopied.toFloat() / totalSize
                                            mutableUiState.update { it.copy(modelState = ModelState.Importing(progress)) }
                                        }
                                    }
                                }
                            }
                            require(bytesCopied > 0) { "Файл модели пуст" }
                            Files.move(temporaryFile.toPath(), targetFile.toPath())
                        } finally {
                            if (temporaryFile.exists()) temporaryFile.delete()
                        }
                        fileName to fingerprint.finish()
                    }

                    selectModelInternal(importedFileName, sha256)
                    checkModelPresence(importedFileName)
                    mutableUiState.update { it.copy(modelState = ModelState.Unloaded) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = error.message ?: "Ошибка импорта"
                    mutableUiState.update { state ->
                        state.copy(modelState = ModelState.Error(message), modelStartup =
                            if (state.modelStartup == ModelStartup.Ready) state.modelStartup else ModelStartup.Failed(message))
                    }
                } finally {
                    refreshAvailableModels()
                }
            }
        }
    }

    private fun getFileName(uri: Uri): String? {
        var result: String? = null
        if (uri.scheme == "content") {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            try {
                if (cursor != null && cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index != -1) {
                        result = cursor.getString(index)
                    }
                }
            } finally {
                cursor?.close()
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) {
                result = result?.substring(cut + 1)
            }
        }
        return result
    }

    private fun requireModelFileName(fileName: String?): String {
        val safeFileName = fileName?.trim().orEmpty()
        require(safeFileName.isNotBlank()) { "Не удалось определить имя файла модели" }
        require(safeFileName.length <= MAX_MODEL_FILE_NAME_LENGTH) { "Слишком длинное имя файла модели" }
        require(!safeFileName.contains('/') && !safeFileName.contains('\\')) { "Некорректное имя файла модели" }
        require(safeFileName.endsWith(".gguf", ignoreCase = true)) { "Поддерживаются только модели .gguf" }
        return safeFileName
    }

    private fun checkModelPresence(fileName: String?) {
        if (fileName == null) {
            mutableUiState.update { it.copy(modelAvailability = ModelAvailability.Checking) }
            return
        }

        if (fileName.isBlank()) {
            mutableUiState.update { it.copy(modelAvailability = ModelAvailability.Missing) }
            return
        }

        val stateBeforeCheck = mutableUiState.value
        mutableUiState.update { it.copy(modelAvailability = ModelAvailability.Checking) }
        viewModelScope.launch(Dispatchers.IO) {
            val privateFile = File(context.getExternalFilesDir("models"), fileName)
            val privateExists = privateFile.exists() && privateFile.length() > 0
            if (!privateExists && (stateBeforeCheck.selectedModel != fileName ||
                    stateBeforeCheck.modelAvailability != ModelAvailability.Missing)
            ) {
                Log.w(TAG, "Selected model file is missing; model dialogs remain hidden")
            }
            mutableUiState.update {
                if (it.selectedModel != fileName) it else it.copy(
                    modelAvailability = if (privateExists) {
                        ModelAvailability.Available
                    } else {
                        ModelAvailability.Missing
                    }
                )
            }
        }
    }

    fun updateInputText(text: String) = inputDraftController.updateText(text)

    fun retryInputDraftStorage() = inputDraftController.retryStorage()

    fun sendInputDraft() = inputDraftController.send { sendMessageInternal(it) }

    fun sendVoiceDraft() {
        val state = mutableUiState.value
        if (state.isVoiceDraftStorageBusy || savedTextDraftController.state.value.isBusy) return
        if (!state.voiceDraft.isVisible || !sendMessageInternal(state.voiceDraft.text, voiceReply = true)) return

        savedTextDraftController.resetPendingSave()
        mutableUiState.update { it.copy(voiceDraft = VoiceDraftState()) }
        clearPersistedVoiceDraft()
    }

    fun showSavedTextDrafts() {
        val state = mutableUiState.value
        if (!state.voiceDraft.isVisible || state.isVoiceDraftStorageBusy) return
        stopVoiceInput()
        mutableUiState.update { it.copy(voiceDraft = it.voiceDraft.copy(isRecording = false)) }
        savedTextDraftController.show()
    }

    fun closeSavedTextDrafts() = savedTextDraftController.close()

    fun reloadSavedTextDrafts() = savedTextDraftController.reload()

    fun deleteSavedTextDraft(id: String) {
        if (!mutableUiState.value.isVoiceDraftStorageBusy) savedTextDraftController.delete(id)
    }

    fun saveVoiceDraftAsText() {
        val state = mutableUiState.value
        if (!voiceDraftRestored || !state.voiceDraft.isVisible || state.voiceDraft.text.isBlank() ||
            state.isVoiceDraftStorageBusy || savedTextDraftController.state.value.isBusy) return
        stopVoiceInput()
        mutableUiState.update {
            it.copy(isVoiceDraftStorageBusy = true, voiceDraftStorageError = null,
                voiceDraft = it.voiceDraft.copy(isRecording = false))
        }
        viewModelScope.launch {
            try {
                if (voiceDraftPersistence.ordered { savedTextDraftController.save(state.voiceDraft.text) }) {
                    mutableUiState.update {
                        it.copy(voiceDraft = VoiceDraftState(noiseSuppressionEnabled = it.voiceDraft.noiseSuppressionEnabled))
                    }
                } else {
                    mutableUiState.update { it.copy(voiceDraftStorageError = savedTextDraftController.state.value.error) }
                }
            } finally {
                mutableUiState.update { it.copy(isVoiceDraftStorageBusy = false) }
            }
        }
    }

    fun openSavedTextDraft(id: String) {
        val state = mutableUiState.value
        if (!voiceDraftRestored || state.isVoiceDraftStorageBusy || savedTextDraftController.state.value.isBusy) return
        if (state.voiceDraft.text.isNotBlank()) {
            savedTextDraftController.reportError("Сначала сохраните или удалите текущий аудиочерновик.")
            return
        }
        val draft = savedTextDraftController.state.value.drafts.find { it.id == id } ?: return
        stopVoiceInput()
        mutableUiState.update { it.copy(isVoiceDraftStorageBusy = true, voiceDraftStorageError = null,
            voiceDraft = it.voiceDraft.copy(isRecording = false)) }
        viewModelScope.launch {
            try {
                if (voiceDraftPersistence.saveAndAwait(draft.text)) {
                    savedTextDraftController.resetPendingSave()
                    mutableUiState.update { it.copy(voiceDraft = it.voiceDraft.restored(draft.text)) }
                    savedTextDraftController.close()
                } else {
                    savedTextDraftController.reportError("Не удалось открыть текстовый черновик. Повторите попытку.")
                }
            } finally {
                mutableUiState.update { it.copy(isVoiceDraftStorageBusy = false) }
            }
        }
    }

    fun setChatMode(isCalendar: Boolean) {
        navigateTo(AppNavigationState(AppDestination.CHAT, isCalendar))
    }

    fun openCalendar() = navigateTo(AppNavigationState(AppDestination.CALENDAR, isCalendarMode = true))

    fun returnToConversation() = setChatMode(isCalendar = true)

    private fun navigateTo(navigation: AppNavigationState, scrollPosition: ChatScrollPosition? = null) {
        val target = navigation.normalized()
        val requestId = ++navigationRequestId
        requestedNavigation = target
        // Invalidate the old capture synchronously, before DataStore/history can suspend.
        moveVoiceConversation(target.chatId)
        viewModelScope.launch {
            try {
                navigationWrites.withLock {
                    if (requestId != navigationRequestId) return@withLock
                    if (scrollPosition != null) settingsRepository.setChatScrollPosition(scrollPosition)
                    if (requestId != navigationRequestId) return@withLock
                    settingsRepository.setNavigationState(target)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (requestId != navigationRequestId) return@launch
                requestedNavigation = null
                uiState.value.navigationState?.let { moveVoiceConversation(it.chatId) }
                mutableUiState.update { it.copy(error = error.userMessage()) }
            }
        }
    }

    private fun moveVoiceConversation(chatId: String) {
        val previousChatId = voiceConversation.chatId
        if (!voiceConversation.moveTo(chatId)) return
        val state = uiState.value
        val microphoneWasEnabled = state.isVoiceMode || state.voiceDraft.isRecording ||
            calendarDraftVoiceTarget != null || activeVoiceInputSessionId != null ||
            voiceStartJob?.isActive == true || listenOnVoiceReply
        cancelContextVoiceResume()
        cancelPendingVoiceModeShutdown()
        listenOnVoiceReply = false
        openVoiceDraftAfterRestore = false
        isManualMessagePlayback = false
        speechPlaybackConversation = null
        stopVoiceInput()
        speechPlaybackController?.stop(SpeechStopReason.ConversationChanged)
        voiceBackgroundSession?.close()
        voiceBackgroundSession = null
        val notice = if (microphoneWasEnabled) VoiceModeNotice(++nextVoiceModeNoticeId,
            if (previousChatId == "calendar") "Вы покинули календарь. Микрофон выключен."
            else "Вы покинули чат. Микрофон выключен.") else null
        mutableUiState.update {
            it.copy(isVoiceMode = false, voiceDraft = it.voiceDraft.copy(isRecording = false),
                voiceModeNotice = notice)
        }
    }

    fun clearVoiceModeNotice(id: Long) {
        mutableUiState.update { if (it.voiceModeNotice?.id == id) it.copy(voiceModeNotice = null) else it }
    }

    internal fun voiceInteractionTicket() = voiceConversation.ticket(uiState.value.activeChatId)

    internal fun isVoiceInteractionCurrent(ticket: ConversationVoiceSession.Ticket?) =
        voiceConversation.accepts(ticket, uiState.value.activeChatId)

    fun resolveChatContext(id: String, choice: ChatContextChoice) {
        val request = pendingContextRequest ?: return
        if (!contextDecisions.resolve(id, choice) || choice != ChatContextChoice.Cancel) return

        // The decision itself cancels this request. Wait for its normal cleanup before listening again.
        contextCancelResumeJob = viewModelScope.launch {
            request.job.join()
            val current = uiState.value
            if (generationJob === request.job && current.activeChatId == request.chatId &&
                current.selectedModel == request.modelName && voiceConversation.accepts(request.conversation, current.activeChatId)
            ) {
                resumeDialogueVoiceInput()
            }
        }
    }

    private fun cancelContextVoiceResume() {
        contextCancelResumeJob?.cancel()
        contextCancelResumeJob = null
    }

    fun setChatHistoryPolicy(policy: ChatHistoryPolicy) {
        viewModelScope.launch {
            try { chatContextRepository.update("general", policy = policy) }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableUiState.update { it.copy(error = error.userMessage()) }
            }
        }
    }

    private fun sendMessageInternal(text: String, preserveVoiceMode: Boolean = false, voiceReply: Boolean = false): Boolean {
        if (!checkModelReadyForRequest()) return false
        val trimmedText = text.trim()
        val state = mutableUiState.value
        val messageLimit = com.example.aiassistent1.domain.model.MessageInputLimits.forMode(state.isCalendarMode)
        when {
            voiceConversation.ticket(state.activeChatId) == null -> return false
            trimmedText.isEmpty() -> return false
            trimmedText.length > messageLimit -> {
                mutableUiState.update { it.copy(error = "Сообщение не должно превышать $messageLimit символов") }
                return false
            }
            state.isProcessing || state.isStopping || state.isClearingChat -> return false
        }

        listenOnVoiceReply = voiceReply || state.isVoiceMode
        stopVoiceInput()
        speechPlaybackController?.stop(SpeechStopReason.NewMessage)

        val userMessage = ChatMessage(
            role = MessageRole.USER,
            content = trimmedText,
            chatId = state.activeChatId
        )
        pendingChatMessages.put(userMessage)
        mutableUiState.update { currentState ->
            currentState.copy(
                messages = currentState.messages + userMessage,
                isProcessing = true,
                isCheckingRequest = true,
                isStopping = false,
                isVoiceMode = preserveVoiceMode,
                voiceDraft = currentState.voiceDraft.copy(isVisible = false, isRecording = false),
                error = null,
            )
        }

        startGenerationFlow(state.copy(messages = state.messages + userMessage), userMessage)
        if (state.isCalendarMode && state.navigationState?.destination == AppDestination.CALENDAR) {
            // Focus the accepted command before opening its existing conversation.
            navigateTo(
                AppNavigationState(AppDestination.CHAT, isCalendarMode = true),
                scrollPosition = ChatScrollPosition(anchorMessageId = userMessage.id),
            )
        }
        return true
    }

    private fun startGenerationFlow(
        requestState: ChatUiState = mutableUiState.value,
        newUserMessage: ChatMessage? = null,
    ) {
        val requestConversation = voiceConversation.ticket(requestState.activeChatId)
        generationJob = viewModelScope.launch {
            val requestJob = coroutineContext[Job] ?: error("Нет корутины текущего запроса")
            var assistantMessage: ChatMessage? = null
            var responseWriter: ChatResponseWriter? = null
            var backgroundSession: GenerationForegroundService.Session? = null
            var generationStarted = false
            val onReady: suspend () -> Unit = {
                withContext(Dispatchers.Main.immediate) {
                    currentCoroutineContext().ensureActive()
                    if (!generationStarted) {
                        generationStarted = true
                        mutableUiState.update { it.copy(isCheckingRequest = false) }
                        assistantMessage?.let { updateMessage(it, isStreaming = true) }
                    }
                }
            }
            try {
                val currentState = requestState
                val timeContext = calendarTimeZones.snapshot()
                // Rejected sends never enter this flow; retries have no new message and stay silent.
                if (newUserMessage != null) messageSendFeedback.play()
                modelParamsController.applyForRequest(readRequestParams(currentState.selectedModel, currentState.modelProfile))
                if (newUserMessage != null) withContext(Dispatchers.IO) { chatRepository.saveMessage(newUserMessage) }
                llmEngine.checkModelAvailability(if (currentState.isCalendarMode)
                    com.example.aiassistent1.domain.model.GenerationTask.CALENDAR
                    else com.example.aiassistent1.domain.model.GenerationTask.CHAT)
                backgroundSession = GenerationForegroundService.acquire(context, GenerationForegroundService.Kind.Generation)
                backgroundSession.awaitReady()
                val lastUserMessageContent = currentState.messages.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
                fun chatResponse(instruction: String? = null) = chatContextSession.respondEvents(
                    currentState.activeChatId, currentState.messages, onReady, responseInstruction = instruction,
                    localDateTime = timeContext.localDateTime,
                ) { pressure ->
                    if (!voiceConversation.accepts(requestConversation, uiState.value.activeChatId) ||
                        uiState.value.selectedModel != currentState.selectedModel) {
                        throw CancellationException("Чат или модель изменились")
                    }
                    // Release the generation session while the user chooses history; the engine mutex is already free.
                    backgroundSession?.close()
                    backgroundSession = null
                    val pending = PendingContextRequest(requestJob, currentState.activeChatId, currentState.selectedModel, requestConversation)
                    pendingContextRequest = pending
                    val choice = try {
                        contextDecisions.await(pressure)
                    } finally {
                        if (pendingContextRequest === pending) pendingContextRequest = null
                    }
                    if (!voiceConversation.accepts(requestConversation, uiState.value.activeChatId) ||
                        uiState.value.selectedModel != currentState.selectedModel) {
                        throw CancellationException("Чат или модель изменились")
                    }
                    if (choice != ChatContextChoice.Cancel) {
                        backgroundSession = GenerationForegroundService.acquire(context, GenerationForegroundService.Kind.Generation)
                        backgroundSession?.awaitReady()
                    }
                    choice
                }
                val responseFlowResult = if (currentState.isCalendarMode) sendMessage.events(
                    modelContextBuilder.build(
                        currentState.messages,
                        appendChatStyleInstruction = !currentState.isCalendarMode,
                        isCalendarMode = currentState.isCalendarMode,
                    ),
                    useSystemPrompt = true,
                    isCalendarMode = currentState.isCalendarMode,
                    localDateTime = timeContext.localDateTime,
                    onReady = onReady,
                    creationLocalDateTime = timeContext.inputLocalDateTime,
                ) else Result.success(chatResponse())
                val response = responseFlowResult.getOrElse { error ->
                    mutableUiState.update { it.copy(error = error.userMessage()) }
                    return@launch
                }

                assistantMessage = ChatMessage(
                    role = MessageRole.ASSISTANT,
                    content = "",
                    chatId = currentState.activeChatId
                )
                val writer = ChatResponseWriter(
                    initialMessage = assistantMessage!!,
                    saveMessage = { message ->
                        withContext(Dispatchers.IO) { chatRepository.saveMessage(message) }
                    },
                    onMessageChanged = { message, isStreaming ->
                        assistantMessage = message
                        if (generationStarted) updateMessage(message, isStreaming)
                    },
                )
                responseWriter = writer
                if (currentState.isCalendarMode) writer.collectSnapshots(response.textSnapshots())
                else writer.collectSnapshots(chatReplyTextStream.eventSnapshots(response, onRepetition = {
                    llmEngine.cancelGeneration()
                    Log.i(TAG, "CHAT_REPETITION_STOP: repetitions=5")
                }) {
                    currentCoroutineContext().ensureActive()
                    if (uiState.value.activeChatId != currentState.activeChatId ||
                        uiState.value.selectedModel != currentState.selectedModel) {
                        throw CancellationException("Чат или модель изменились")
                    }
                    chatResponse(ChatReplyTextStream.RETRY_INSTRUCTION)
                })

                // Сохраняем в БД только если есть контент
                val finalMessage = assistantMessage
                if (finalMessage != null) {
                    if (finalMessage.content.isNotBlank()) {
                        // Обычный чат живёт по своей логике: JSON-контракт парсится только в режиме календаря
                        if (currentState.isCalendarMode) {
                            val dateContext = com.example.aiassistent1.domain.parser.CalendarDateContext(
                                    today = timeContext.localDateTime.toLocalDate(),
                                    userMessagesNewestFirst = currentState.messages.asReversed()
                                        .filter { it.chatId == currentState.activeChatId && it.role == MessageRole.USER }
                                        .map { it.content },
                                    assistantMessagesNewestFirst = currentState.messages.asReversed()
                                        .filter { it.chatId == currentState.activeChatId && it.role == MessageRole.ASSISTANT }
                                        .map { it.content },
                                )
                            val parseOutcome = assistantResponseParser.parseResult(
                                finalMessage.content, dateContext,
                                timeZone = timeContext.zoneId,
                                creationDateContext = dateContext.copy(today = timeContext.inputLocalDateTime.toLocalDate()),
                                creationTimeZone = timeContext.inputZoneId,
                                creationTimeMode = timeContext.timeMode,
                            )
                            val parsed = parseOutcome.getOrNull()
                                ?.resolveImplicitCalendarAddDate(
                                    timeContext.inputLocalDateTime,
                                )
                            val messageToSave = if (parsed != null) {
                                finalMessage.copy(content = parsed.reply)
                            } else {
                                val rawModelJson = finalMessage.content.take(MAX_LOGCAT_PAYLOAD_LENGTH)
                                Log.e(TAG, "RAW_MODEL_JSON: $rawModelJson")
                                Log.e(
                                    TAG,
                                    "PARSE_ERROR: ${parseOutcome.exceptionOrNull()?.message ?: "неизвестная ошибка"}",
                                )
                                finalMessage.copy(content = "Не удалось разобрать ответ модели. Попробуйте изменить запрос.")
                            }

                            // Финальная запись следует после всех контрольных точек сырого JSON.
                            writer.complete(messageToSave)

                            if (parsed != null) {
                                handleParsedResponse(parsed, messageToSave.id, lastUserMessageContent, timeContext)
                            }
                        } else {
                            writer.complete(finalMessage)
                        }
                    } else {
                        // Если сообщение пустое после завершения (например, сброс), удаляем из UI
                        mutableUiState.update { state ->
                            state.copy(messages = state.messages.filterNot { it.id == finalMessage.id })
                        }
                    }
                }

                val spokenContent = assistantMessage?.content?.takeIf(String::isNotBlank)
                val playbackStarted = if (voiceConversation.accepts(requestConversation, uiState.value.activeChatId) &&
                    mutableUiState.value.autoPlaybackEnabled && spokenContent != null) {
                    // Direct voice input also permits interruption of its automatically spoken reply.
                    if (listenOnVoiceReply) mutableUiState.update { it.copy(isVoiceMode = true) }
                    speakInConversation(spokenContent, requestConversation)
                } else {
                    false
                }
                listenOnVoiceReply = false
                if (!playbackStarted) {
                    viewModelScope.launch {
                        kotlinx.coroutines.yield()
                        if (voiceConversation.accepts(requestConversation, uiState.value.activeChatId)) resumeDialogueVoiceInput()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableUiState.update { it.copy(error = error.userMessage()) }
            } finally {
                try {
                    // No-op after a successful final write; also flushes the tail on ordinary errors.
                    responseWriter?.interrupt()
                } catch (storageError: Exception) {
                    mutableUiState.update { state ->
                        state.copy(error = listOfNotNull(
                            state.error,
                            "Не удалось сохранить ответ: ${storageError.userMessage()}",
                        ).joinToString("\n"))
                    }
                }
                // Финальная проверка: если в списке осталось пустое сообщение, удаляем его
                assistantMessage?.let { final ->
                    if (final.content.isBlank()) {
                        pendingChatMessages.remove(final.id)
                        mutableUiState.update { state ->
                            state.copy(messages = state.messages.filterNot { it.id == final.id })
                        }
                    }
                }
                mutableUiState.update { it.copy(isProcessing = false, isCheckingRequest = false, isStopping = false) }
                applyCurrentModelParamsIfIdle()
                backgroundSession?.close()
            }
        }
    }

    fun selectModel(modelName: String) {
        viewModelScope.launch {
            modelFilesMutex.withLock {
                try {
                    selectModelInternal(modelName)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = error.message ?: "Не удалось выбрать модель"
                    mutableUiState.update { state ->
                        if (state.modelStartup == ModelStartup.Ready) state.copy(error = message)
                        else state.copy(modelStartup = ModelStartup.Failed(message))
                    }
                } finally {
                    refreshAvailableModels()
                }
            }
        }
    }

    private suspend fun selectModelInternal(modelName: String, importedSha256: String? = null) {
        val exists = withContext(Dispatchers.IO) {
            modelFileCatalog().list().any { it.fileName == modelName }
        }
        require(exists) { "Файл модели не найден" }
        val currentModel = settingsRepository.selectedModel.first { it != null }.orEmpty()
        if (currentModel == modelName) {
            // Import may restore a previously selected but missing file without a StateFlow emission.
            if (importedSha256 != null) settingsRepository.setSelectedModel(modelName, importedSha256)
            if (importedSha256 != null || uiState.value.modelAvailability == ModelAvailability.Missing) {
                resolveModelBenchmark(modelName)
            }
            mutableUiState.update { if (it.modelStartup is ModelStartup.Failed) it.copy(modelStartup = ModelStartup.Idle) else it }
            observeParams(modelName)
            checkModelPresence(modelName)
            return
        }
        unloadActiveModel()
        settingsRepository.setSelectedModel(modelName, importedSha256)
        settingsRepository.selectedModel.first { it == modelName }
    }

    fun deleteModel(modelName: String) {
        viewModelScope.launch {
            modelFilesMutex.withLock {
                try {
                    val models = withContext(Dispatchers.IO) { modelFileCatalog().list() }
                    require(models.any { it.fileName == modelName }) { "Файл модели не найден" }
                    val currentModel = settingsRepository.selectedModel.first { it != null }.orEmpty()
                    val deletingSelected = currentModel == modelName
                    if (deletingSelected) unloadActiveModel()
                    withContext(Dispatchers.IO) { modelFileCatalog().delete(modelName) }
                    if (deletingSelected) {
                        val nextModel = withContext(Dispatchers.IO) {
                            modelFileCatalog().list().firstOrNull()?.fileName.orEmpty()
                        }
                        settingsRepository.setSelectedModel(nextModel)
                        settingsRepository.selectedModel.first { it == nextModel }
                        checkModelPresence(nextModel)
                    }
                    mutableUiState.update { it.copy(snackbarMessage = "Модель удалена", snackbarEventId = null) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    mutableUiState.update { it.copy(error = error.message ?: "Не удалось удалить модель") }
                } finally {
                    refreshAvailableModels()
                }
            }
        }
    }

    private suspend fun unloadActiveModel() {
        modelStartup.forgetSelection()
        mutableUiState.update { it.copy(modelStartup = ModelStartup.Idle) }
        val previousGeneration = generationJob
        stopGeneration(resumeDialogue = false)
        previousGeneration?.join()
        llmEngine.unload()
        mutableUiState.update { it.copy(isStopping = false, isProcessing = false, isCheckingRequest = false) }
    }

    fun copyToClipboard(text: String) {
        if (text.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("AI Assistant Message", text)
        clipboard.setPrimaryClip(clip)
        mutableUiState.update { it.copy(snackbarMessage = "Текст скопирован", snackbarEventId = null) }
    }

    fun setShowDeleteMessageConfirmation(show: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowDeleteMessageConfirmation(show)
        }
    }

    fun setShowClearChatConfirmation(show: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowClearChatConfirmation(show)
        }
    }

    fun deleteMessage(id: String) {
        viewModelScope.launch {
            pendingChatMessages.remove(id)
            // Сначала немедленно удаляем из UI
            mutableUiState.update { it.copy(messages = it.messages.filterNot { it.id == id }) }
            // Затем удаляем из базы данных
            withContext(Dispatchers.IO) {
                chatRepository.deleteMessage(id)
            }
        }
    }

    fun retry() {
        val state = uiState.value
        if (!checkModelReadyForRequest()) return
        if (state.isProcessing || state.isStopping || state.isClearingChat) return
        val conversation = voiceConversation.ticket(state.activeChatId) ?: return

        setVoiceMode(false)
        
        val lastUserMessage = state.messages.findLast { it.role == MessageRole.USER } ?: return
        val lastUserMessageIndex = state.messages.indexOf(lastUserMessage)

        // Берем историю до последнего сообщения пользователя включительно
        val historyToRetry = state.messages.take(lastUserMessageIndex + 1)
        
        viewModelScope.launch {
            // Удаляем из БД сообщения после последнего пользовательского
            val messagesToDelete = state.messages.drop(lastUserMessageIndex + 1)
            messagesToDelete.forEach { pendingChatMessages.remove(it.id) }
            withContext(Dispatchers.IO) {
                messagesToDelete.forEach { chatRepository.deleteMessage(it.id) }
            }

            if (!voiceConversation.accepts(conversation, uiState.value.activeChatId) ||
                uiState.value.selectedModel != state.selectedModel || uiState.value.isClearingChat) return@launch
            
            // Сначала обновляем UI (удаляем лишнее), затем запускаем генерацию
            mutableUiState.update { it.copy(
                messages = historyToRetry,
                isProcessing = true,
                isCheckingRequest = true,
                isStopping = false, // Сбрасываем флаг остановки при повторе
                error = null,
            ) }
            
            startGenerationFlow()
        }
    }

    /** Called at touch time, before an optional Android permission dialog. */
    fun interruptPlaybackForMicrophone(): Boolean {
        val speaking = isSpeechPlaybackActive()
        if (speaking) {
            cancelPendingVoiceModeShutdown()
            listenOnVoiceReply = false
            speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
        }
        return speaking
    }

    fun onMicrophoneTap(forceStart: Boolean = false) {
        val state = mutableUiState.value
        if (voiceConversation.ticket(state.activeChatId) == null) return
        if (state.isClearingChat) {
            if (state.isVoiceMode) setVoiceMode(false)
            return
        }
        if (forceStart || isSpeechPlaybackActive()) {
            cancelPendingVoiceModeShutdown()
            stopVoiceInput()
            listenOnVoiceReply = false
            manualVoiceInput = true
            awaitingInterruptedInput = true
            mutableUiState.update { it.copy(isVoiceMode = true, error = null,
                voiceDraft = it.voiceDraft.copy(isVisible = false, isRecording = false)) }
            speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
            startVoiceInput()
            return
        }
        if (state.isProcessing) return

        if (state.voiceDraft.isVisible) {
            hideVoiceDraftAndEnterVoiceMode()
        } else {
            setVoiceMode(!state.isVoiceMode)
        }
    }

    fun startVoiceDraft(forceStart: Boolean = false) {
        val state = mutableUiState.value
        if (state.voiceDraft.isVisible) {
            collapseVoiceDraft()
            return
        }
        if (state.isVoiceDraftStorageBusy) return
        if (state.isClearingChat) return
        if (voiceConversation.ticket(state.activeChatId) == null) return
        val wasSpeaking = !state.voiceDraft.isLimitReached && (forceStart || isSpeechPlaybackActive())
        if (wasSpeaking) {
            cancelPendingVoiceModeShutdown()
            listenOnVoiceReply = false
            speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
        }
        if (state.isProcessing && !wasSpeaking) return
        if (!voiceDraftRestored) {
            openVoiceDraftAfterRestore = !openVoiceDraftAfterRestore
            restoreVoiceDraft()
            return
        }

        cancelPendingVoiceModeShutdown()
        if (state.isVoiceMode || state.voiceDraft.isRecording) stopVoiceInput()
        mutableUiState.update { current ->
            current.copy(
                isVoiceMode = false,
                voiceDraft = current.voiceDraft.opened(),
                error = null,
            )
        }
        if (mutableUiState.value.voiceDraft.isRecording) {
            speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
            startVoiceInput(continuous = true)
        }
    }

    fun setVoiceDraftNoiseSuppression(enabled: Boolean) {
        if (mutableUiState.value.isVoiceDraftStorageBusy) return
        val draft = mutableUiState.value.voiceDraft
        if (!draft.isVisible || draft.noiseSuppressionEnabled == enabled) return
        try {
            if (draft.isRecording) activeVoiceInputSessionId?.let { voiceInput?.setNoiseSuppressionEnabled(it, enabled) }
            mutableUiState.update { it.copy(voiceDraft = it.voiceDraft.copy(noiseSuppressionEnabled = enabled)) }
        } catch (error: Exception) {
            mutableUiState.update { it.copy(error = error.message ?: "Не удалось переключить шумоподавление") }
        }
    }

    private fun collapseVoiceDraft() {
        chatClear.cancelVoiceResume()
        cancelPendingVoiceModeShutdown()
        openVoiceDraftAfterRestore = false
        stopVoiceInput()
        mutableUiState.update {
            it.copy(isVoiceMode = false, voiceDraft = it.voiceDraft.copy(isVisible = false, isRecording = false))
        }
    }

    fun deleteVoiceDraft() {
        if (mutableUiState.value.isVoiceDraftStorageBusy || savedTextDraftController.state.value.isBusy) return
        chatClear.cancelVoiceResume()
        openVoiceDraftAfterRestore = false
        stopVoiceInput()
        mutableUiState.update { it.copy(isVoiceDraftStorageBusy = true,
            voiceDraftStorageError = null, isVoiceMode = false,
            voiceDraft = it.voiceDraft.copy(isRecording = false)) }
        viewModelScope.launch {
            try {
                if (voiceDraftPersistence.clearAndAwait()) {
                    savedTextDraftController.resetPendingSave()
                    mutableUiState.update { it.copy(voiceDraft = VoiceDraftState()) }
                }
            } finally {
                mutableUiState.update { it.copy(isVoiceDraftStorageBusy = false) }
            }
        }
    }

    internal fun onAppLeaving() = modelStartup.onAppLeaving()

    fun onAppBackgrounded(isChangingConfigurations: Boolean) {
        if (!isChangingConfigurations) {
            checkStartupAfterSettings = uiState.value.showModelSettings
            inputDraftController.retryStorage()
            modelStartup.onBackgrounded()
        }
    }

    private suspend fun releaseBackgroundModel() {
        benchmarkCompatibilityJob?.cancel()
        try {
            llmEngine.releaseForBackground()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Не удалось завершить выгрузку модели при сворачивании", error)
        }
    }

    fun setVoiceMode(enabled: Boolean) {
        if (!enabled) {
            chatClear.cancelVoiceResume()
            listenOnVoiceReply = false
        }
        val state = mutableUiState.value
        if (state.isVoiceMode == enabled || (enabled && (state.isProcessing || state.isClearingChat))) return
        if (!enabled) cancelContextVoiceResume()
        if (enabled) cancelPendingVoiceModeShutdown()
        mutableUiState.update { it.copy(isVoiceMode = enabled, error = null) }
        if (enabled && !mutableUiState.value.isProcessing) startVoiceInput()
        if (!enabled) {
            stopVoiceInput()
        }
    }

    fun stopGeneration(resumeDialogue: Boolean = true) {
        chatClear.cancelVoiceResume()
        if (uiState.value.isClearingChat) setVoiceMode(false)
        cancelContextVoiceResume()
        speechPlaybackController?.stop(SpeechStopReason.User)
        if (!uiState.value.isProcessing) return
        if (resumeDialogue && !uiState.value.dialogueModeEnabled) {
            setVoiceMode(false)
        }

        val activeGeneration = generationJob
        val conversation = voiceConversation.ticket(uiState.value.activeChatId)

        // Устанавливаем флаг остановки для изменения текста в UI
        mutableUiState.update { it.copy(isStopping = true) }
        
        // Прерываем native процесс
        llmEngine.cancelGeneration()
        // Отменяем корутину генерации
        activeGeneration?.cancel()
        // Возвращаем немедленный сброс флага обработки, как было раньше
        mutableUiState.update { it.copy(isProcessing = false, isCheckingRequest = false) }
        // The generation coroutine releases its own session in finally.
        if (resumeDialogue) {
            viewModelScope.launch {
                activeGeneration?.join()
                if (voiceConversation.accepts(conversation, uiState.value.activeChatId)) resumeDialogueVoiceInput()
            }
        }
    }

    fun clearChat() {
        val state = mutableUiState.value
        val request = chatClear.begin(state.activeChatId, state.selectedModel, state.isVoiceMode) ?: return
        cancelContextVoiceResume()
        cancelPendingVoiceModeShutdown()
        listenOnVoiceReply = false
        isManualMessagePlayback = false
        speechPlaybackConversation = null
        val activeGeneration = generationJob
        mutableUiState.update { it.copy(isClearingChat = true) }
        llmEngine.cancelGeneration()
        stopVoiceInput()
        speechPlaybackController?.stop(SpeechStopReason.User)
        activeGeneration?.cancel()

        viewModelScope.launch {
            chatClear.execute(request, activeGeneration,
                clearHistory = {
                    pendingChatMessages.clear(request.chatId)
                    withContext(Dispatchers.IO) { chatRepository.deleteAllMessages(request.chatId) }
                    if (!state.isCalendarMode) chatContextRepository.update(request.chatId, excludedTurnIds = emptySet())
                    if (chatClear.accepts(request, uiState.value.activeChatId))
                        settingsRepository.setChatScrollPosition(ChatScrollPosition())
                },
                current = { uiState.value.let { ChatClearController.Current(it.activeChatId, it.selectedModel, it.isVoiceMode) } },
                completed = { result ->
                    // The user may have left and returned while deletion was running.
                    // Release only the busy state; a stale operation cannot change that chat's voice state.
                    mutableUiState.update { it.copy(isClearingChat = chatClear.isClearing(it.activeChatId)) }
                    if (result.currentConversation) {
                        mutableUiState.update {
                            it.copy(messages = if (result.error == null) emptyList() else it.messages,
                                isProcessing = false, isCheckingRequest = false, isStopping = false,
                                isClearingChat = false,
                                voiceDraft = it.voiceDraft.copy(isVisible = false, isRecording = false),
                                error = result.error?.userMessage())
                        }
                        if (result.resumeListening) startVoiceInput()
                    }
                },
            )
        }
    }

    fun clearError() {
        mutableUiState.update { it.copy(error = null) }
    }

    fun clearSnackbar() {
        mutableUiState.update { it.copy(snackbarMessage = null, snackbarEventId = null) }
    }

    fun showCalendarLinkError(error: Throwable) {
        val message = if (error is NoSuchElementException) {
            "Событие не найдено в локальном календаре"
        } else {
            "Не удалось открыть событие в календаре. Повторите попытку."
        }
        mutableUiState.update { it.copy(error = message) }
    }

    fun stopSpeechPlayback() {
        isManualMessagePlayback = false
        speechPlaybackController?.stop(SpeechStopReason.User)
        resumeDialogueVoiceInput()
    }

    fun speakMessage(text: String) {
        if (text.isBlank() || uiState.value.isClearingChat) return
        val conversation = voiceInteractionTicket() ?: return
        if (speechPlaybackController == null) return

        cancelPendingVoiceModeShutdown()
        isManualMessagePlayback = true
        stopVoiceInput()
        if (!speakInConversation(text, conversation)) {
            isManualMessagePlayback = false
            resumeDialogueVoiceInput()
        }
    }

    private fun speakInConversation(text: String, conversation: ConversationVoiceSession.Ticket?): Boolean {
        if (!voiceConversation.accepts(conversation, uiState.value.activeChatId)) return false
        val controller = speechPlaybackController ?: return false
        speechPlaybackConversation = conversation
        val started = controller.speak(text) { awaitVoiceForPlayback(conversation) }
        if (!started) speechPlaybackConversation = null
        return started
    }

    /** Activation needs ready capture; direct input needs confirmed recorder release. */
    private suspend fun awaitVoiceForPlayback(conversation: ConversationVoiceSession.Ticket?) {
        val provider = voiceInput ?: return
        val ready = withTimeoutOrNull(30_000) {
            VoicePlaybackPreparation(
                preferences = settingsRepository::readAudioPreferences,
                activationListening = { uiState.value.isVoiceMode && calendarDraftVoiceTarget == null },
                pauseCapture = { stopVoiceInput(); provider.stopAndAwait() },
                requestCapture = {
                    val policy = settingsRepository.readAudioPreferences().inputPolicy()
                    if (voiceStartJob?.isActive != true &&
                        (activeVoiceInputSessionId == null || activeVoiceInputPolicy != policy)) {
                        stopVoiceInput()
                        startVoiceInput()
                    }
                    val startup = voiceStartJob
                    startup?.join()
                    if (voiceStartJob !== startup || activeVoiceInputPolicy != policy)
                        throw VoiceInputSessionChangedException()
                    activeVoiceInputSessionId ?: throw VoiceInputSessionChangedException()
                },
                awaitCapture = provider::awaitReady,
                isCurrentCapture = { it == activeVoiceInputSessionId },
                ensureConversation = {
                    if (!voiceConversation.accepts(conversation, uiState.value.activeChatId))
                        throw CancellationException("Режим разговора изменился")
                },
            ).await()
            true
        }
        check(ready == true) { "Не удалось подготовить голосовой ввод к озвучиванию. Повторите попытку." }
    }

    private fun handleParsedResponse(
        response: com.example.aiassistent1.domain.model.AssistantResponse,
        messageId: String,
        originalQuery: String,
        timeContext: com.example.aiassistent1.domain.model.CalendarTimeContext,
    ) {
        when (val params = response.params) {
            is com.example.aiassistent1.domain.model.CalendarAddParams -> {
                startCalendarEventDraft(params, messageId, timeContext)
            }
            is com.example.aiassistent1.domain.model.CalendarSearchParams -> {
                viewModelScope.launch {
                    val command = calendarCommandMapper.map(params, timeContext.zoneId).getOrElse { error ->
                        mutableUiState.update { it.copy(error = error.userMessage()) }
                        return@launch
                    }
                    calendarCommandExecutor.execute(command, requestId = messageId, timeZone = timeContext.zoneId)
                        .onSuccess { outcome ->
                            when (outcome) {
                                is com.example.aiassistent1.calendar.core.domain.CalendarCommandResult.Found -> {
                                    val resultsText = if (outcome.events.isNotEmpty()) {
                                        "\n\nНайдено:\n" + outcome.events.joinToString("\n") {
                                            com.example.aiassistent1.presentation.formatting.formatCalendarSearchEvent(it, timeContext.zoneId)
                                                .withCalendarNotes(it.notes)
                                        }
                                    } else "\n\nНичего не найдено."
                                    replaceAssistantReply(messageId, response.reply + resultsText)
                                }
                                is com.example.aiassistent1.calendar.core.domain.CalendarCommandResult.NeedsFields ->
                                    replaceAssistantReply(messageId, if (outcome.fields.contains(com.example.aiassistent1.calendar.core.domain.MissingCalendarField.QUERY)) {
                                        "Уточните название события для поиска."
                                    } else {
                                        "Уточните параметры поиска событий."
                                    })
                                else -> replaceAssistantReply(messageId, "Не удалось выполнить поиск событий.")
                            }
                        }
                        .onFailure { error ->
                            mutableUiState.update { it.copy(error = "Ошибка поиска: ${error.message}") }
                        }
                }
            }
            is com.example.aiassistent1.domain.model.CalendarSumParams -> handleCalendarSum(params, messageId, timeContext.zoneId)
            // intent="chat": the model itself decided this is not a calendar command.
            else -> promptCalendarChatFallback(originalQuery)
        }
    }

    private fun promptCalendarChatFallback(query: String) {
        if (query.isBlank()) return
        mutableUiState.update { it.copy(calendarChatPrompt = CalendarChatPromptUiState(query = query)) }
    }

    fun confirmCalendarChatPrompt() {
        val prompt = uiState.value.calendarChatPrompt ?: return
        mutableUiState.update { it.copy(calendarChatPrompt = null) }
        viewModelScope.launch {
            try {
                settingsRepository.setSystemPromptEnabled(false)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableUiState.update { it.copy(error = error.userMessage()) }
                return@launch
            }
            // Wait for the chat/calendar switch to actually take effect before sending,
            // otherwise the new message could land while activeChatId still points at "calendar".
            uiState.first { !it.isCalendarMode }
            sendMessageInternal(prompt.query)
        }
    }

    fun dismissCalendarChatPrompt() {
        mutableUiState.update { it.copy(calendarChatPrompt = null) }
    }

    private fun handleCalendarSum(params: com.example.aiassistent1.domain.model.CalendarSumParams, messageId: String, zoneId: ZoneId) {
        viewModelScope.launch {
            val command = calendarCommandMapper.map(params, zoneId).getOrElse { error ->
                replaceAssistantReply(messageId, "Не удалось подготовить сумму событий.")
                mutableUiState.update { it.copy(error = error.userMessage()) }
                return@launch
            }
            calendarCommandExecutor.execute(command, requestId = messageId, timeZone = zoneId)
                .onSuccess { outcome ->
                    val text = when (outcome) {
                        is com.example.aiassistent1.calendar.core.domain.CalendarCommandResult.NeedsFields -> "Не указан период для подсчёта ценности событий."
                        is com.example.aiassistent1.calendar.core.domain.CalendarCommandResult.Sum -> "Суммарная ценность событий: ${outcome.total}."
                        else -> "Не удалось подсчитать ценность событий."
                    }
                    replaceAssistantReply(messageId, text)
                }
                .onFailure { error ->
                    replaceAssistantReply(messageId, "Не удалось подсчитать ценность событий.")
                    mutableUiState.update { it.copy(error = error.userMessage()) }
                }
        }
    }

    fun setHideCurrentMonth(hide: Boolean) {
        viewModelScope.launch { settingsRepository.setHideCurrentMonth(hide) }
    }

    fun setHideCurrentYear(hide: Boolean) {
        viewModelScope.launch { settingsRepository.setHideCurrentYear(hide) }
    }

    fun setOrientationLocked(locked: Boolean) {
        viewModelScope.launch { settingsRepository.setOrientationLocked(locked) }
    }

    fun setScreenOrientation(orientation: ScreenOrientation) {
        viewModelScope.launch { settingsRepository.setScreenOrientation(orientation) }
    }

    fun setProximityScreenOffEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setProximityScreenOffEnabled(enabled) }
    }

    fun setSmoothResponseEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSmoothResponseEnabled(enabled)
        }
    }

    fun setCalendarModelReplyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setCalendarModelReplyEnabled(enabled)
        }
    }

    fun setSystemPromptEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSystemPromptEnabled(enabled)
        }
    }

    fun setDialogueModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDialogueModeEnabled(enabled)
        }
    }

    fun setAutoPlaybackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoPlaybackEnabled(enabled)
        }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch {
            settingsRepository.setSpeechRate(rate)
        }
    }

    fun saveChatScrollPosition(position: ChatScrollPosition) {
        viewModelScope.launch {
            settingsRepository.setChatScrollPosition(position)
        }
    }

    fun saveFloatingControlPositions(positions: FloatingControlPositions) {
        viewModelScope.launch {
            settingsRepository.setFloatingControlPositions(positions)
        }
    }

    private fun com.example.aiassistent1.domain.model.AssistantResponse.resolveImplicitCalendarAddDate(
        now: LocalDateTime,
    ): com.example.aiassistent1.domain.model.AssistantResponse {
        val calendarParams = params as? CalendarAddParams ?: return this
        if (!calendarParams.startsAt.isNullOrBlank() || !calendarParams.date.isNullOrBlank()) return this

        val knownTime = calendarParams.time
            ?.takeIf { isCalendarTime(it) }
            ?.let { LocalTime.parse(it, DateTimeFormatter.ofPattern("HH:mm")) }
        val resolvedDate = resolveImplicitCalendarAddDate(now, knownTime)
        val resolvedParams = if (knownTime != null) {
            calendarParams.copy(
                startsAt = "$resolvedDate" + "T" + knownTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                date = null,
                time = null,
            )
        } else {
            calendarParams.copy(date = resolvedDate.toString())
        }
        return copy(
            params = resolvedParams,
        )
    }

    private fun startCalendarEventDraft(params: CalendarAddParams, requestId: String, timeContext: com.example.aiassistent1.domain.model.CalendarTimeContext) {
        runCatching {
            params.toNewCalendarDraft(
                requestId = requestId.ifBlank { java.util.UUID.randomUUID().toString() },
                createdAtEpochMillis = uiState.value.messages.firstOrNull { it.id == requestId }
                    ?.createdAtEpochMillis ?: System.currentTimeMillis(),
                context = timeContext,
            )
        }.onSuccess(calendarDraftController::add)
            .onFailure { error -> mutableUiState.update { it.copy(error = error.userMessage()) } }
    }

    fun openCalendarDraft(id: String) {
        stopCalendarDraftVoiceInput()
        calendarDraftController.open(id)
    }

    fun showCalendarDrafts() {
        stopCalendarDraftVoiceInput()
        calendarDraftController.showList()
    }

    fun closeCalendarDraftEditor() {
        stopCalendarDraftVoiceInput()
        calendarDraftController.close()
    }

    fun discardCalendarDraft(id: String) {
        if (calendarDraftVoiceTarget?.first == id) stopCalendarDraftVoiceInput()
        calendarDraftController.discard(id)
    }

    fun updateCalendarDraftField(id: String, field: CalendarEventField, value: String) {
        if (calendarDraftVoiceTarget?.first == id) stopCalendarDraftVoiceInput()
        calendarDraftController.edit(id, field, value)
    }

    fun updateCalendarDraftNotes(id: String, value: String) = calendarDraftController.editNotes(id, value)

    fun updateCalendarDraftSchedule(id: String, value: com.example.aiassistent1.domain.model.CalendarScheduleInput) {
        val draft = calendarDraftController.find(id) ?: return
        if (!draft.isEditable || draft.isFormatting || draft.isVoiceInputActive) return
        calendarDraftController.update(id) { it.copy(scheduleInput = value.copy(mode = it.scheduleInput.mode), error = null) }
    }

    fun retryCalendarDraftStorage() = calendarDraftController.retryStorage()

    fun retrySavedCalendarCards() = savedCalendarCards.retry()

    fun confirmCalendarDraftTimeZone(id: String, keepMoment: Boolean) {
        viewModelScope.launch {
            try {
                val current = calendarTimeZones.snapshot().zoneId
                calendarDraftController.update(id) { it.confirmTimeZone(current, keepMoment) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                calendarDraftController.update(id, persist = false) { it.copy(error = error.userMessage()) }
            }
        }
    }

    fun createCalendarDraftEvent(id: String) {
        if (calendarDraftVoiceTarget?.first == id) stopCalendarDraftVoiceInput()
        viewModelScope.launch {
            try {
                val current = calendarTimeZones.snapshot().zoneId
                val existing = calendarDraftController.find(id) ?: return@launch
                if (existing.isSaving || existing.savedEventId != null) return@launch
                // A legacy interrupted save may already have committed. Never reinterpret or duplicate it.
                if (existing.saveRequested && existing.timeZoneId == null && existing.scheduleInput.mode != com.example.aiassistent1.calendar.core.domain.CalendarTimeMode.FLOATING) {
                    val receipt = calendarCommandExecutor.findReceipt(existing.requestId).getOrThrow()
                    if (receipt != null) {
                        calendarDraftController.update(id) { it.copy(savedEventId = receipt.eventId, saveRequested = false, error = null) }
                        calendarDraftController.close()
                    } else {
                        calendarDraftController.update(id) { it.copy(saveRequested = false,
                            error = "Событие ещё не сохранено. Подтвердите часовой пояс черновика.") }
                    }
                    return@launch
                }
                if (existing.needsTimeZoneConfirmation(current)) {
                    calendarDraftController.update(id, persist = false) { it.copy(error = "Подтвердите часовой пояс черновика перед сохранением.") }
                    return@launch
                }
                calendarDraftController.save(id) { draft ->
                    val start = com.example.aiassistent1.calendar.core.domain.CalendarTime.dateTime(requireNotNull(draft.startsAt))
                    val zone = draft.zoneId
                    val localEnd = draft.endsAt?.let(com.example.aiassistent1.calendar.core.domain.CalendarTime::dateTime)
                        ?: draft.durationMinutes?.let { minutes ->
                            if (draft.scheduleInput.mode == com.example.aiassistent1.calendar.core.domain.CalendarTimeMode.FLOATING) start.plusMinutes(minutes.toLong())
                            else start.atZone(zone).plusMinutes(minutes.toLong()).toLocalDateTime()
                        }
                    val schedule = draft.scheduleInput.build(start, localEnd, zone)
                    val command = CalendarCommand.Add(
                        title = draft.title, date = start.toLocalDate(), time = start.toLocalTime(),
                        durationMinutes = draft.durationMinutes, value = draft.value, notes = draft.notes,
                        endsAt = if (schedule != null) localEnd else draft.endsAt?.let(com.example.aiassistent1.calendar.core.domain.CalendarTime::dateTime),
                        schedule = schedule,
                    )
                    val outcome = calendarCommandExecutor.execute(command, draft.requestId, confirmed = true,
                        timeZone = zone).getOrThrow()
                    check(outcome is CalendarCommandResult.Completed) { "Не удалось сохранить событие." }
                    mutableUiState.update {
                        it.copy(
                            snackbarMessage = "Событие сохранено в локальном календаре",
                            snackbarEventId = outcome.receipt.eventId,
                        )
                    }
                    outcome.receipt.eventId
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                calendarDraftController.update(id, persist = false) { it.copy(error = error.userMessage()) }
            }
        }
    }

    fun startCalendarDraftVoiceInput(id: String, field: CalendarEventField) {
        if (uiState.value.isClearingChat) return
        if (voiceInteractionTicket() == null) return
        speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
        val draft = calendarDraftController.find(id) ?: return
        if (!draft.isEditable || draft.isFormatting || calendarDraftController.state.value.selectedId != id) return
        if (calendarDraftVoiceTarget == (id to field)) {
            stopCalendarDraftVoiceInput()
            return
        }
        stopCalendarDraftVoiceInput()
        stopVoiceInput()
        if (voiceInput == null) {
            calendarDraftController.update(id, persist = false) { it.copy(error = "Голосовой ввод недоступен.") }
            return
        }
        calendarDraftVoiceTarget = id to field
        cancelPendingVoiceModeShutdown()
        speechPlaybackController?.stop(SpeechStopReason.User)
        calendarDraftController.update(id, persist = false) { it.copy(isVoiceInputActive = true, activeField = field, error = null) }
        startVoiceInput()
    }

    private fun stopCalendarDraftVoiceInput() {
        val target = calendarDraftVoiceTarget ?: return
        calendarDraftVoiceTarget = null
        stopVoiceInput()
        calendarDraftController.update(target.first, persist = false) { it.copy(isVoiceInputActive = false) }
    }

    fun formatCalendarDraftField(id: String, field: CalendarEventField) {
        val draft = calendarDraftController.find(id) ?: return
        if (!draft.isEditable || draft.isFormatting) return
        val rawValue = draft.fieldText(field)
        if (rawValue.isBlank()) return
        val validated = validateCalendarField(field, rawValue)
        if (validated.isSuccess || field == CalendarEventField.Title) {
            calendarDraftController.update(id, persist = false) { it.copy(isFormatting = true, formattingField = field) }
            calendarDraftController.finishFormatting(id, field, rawValue, validated)
            return
        }
        if (uiState.value.isProcessing) {
            calendarDraftController.update(id, persist = false) { it.copy(error = "Дождитесь завершения ответа перед форматированием поля.") }
            return
        }
        if (!checkModelReadyForRequest()) return
        stopCalendarDraftVoiceInput()
        calendarDraftController.update(id, persist = false) { it.copy(isFormatting = true, formattingField = field, error = null) }
        mutableUiState.update { it.copy(isProcessing = true) }
        generationJob = viewModelScope.launch {
            var background: GenerationForegroundService.Session? = null
            try {
                background = GenerationForegroundService.acquire(context, GenerationForegroundService.Kind.Generation)
                background.awaitReady()
                modelParamsController.applyForRequest(readRequestParams(uiState.value.selectedModel, ModelProfile.CALENDAR))
                val result = formatCalendarField(field.modelName, field.expectedFormat, rawValue)
                    .mapCatching { validateCalendarField(field, it).getOrThrow() }
                calendarDraftController.finishFormatting(id, field, rawValue, result)
            } catch (error: CancellationException) {
                calendarDraftController.finishFormatting(id, field, rawValue,
                    Result.failure(IllegalStateException("Распознавание остановлено. Введённый текст сохранён.")))
                throw error
            } catch (error: Exception) {
                calendarDraftController.finishFormatting(id, field, rawValue, Result.failure(error))
            } finally {
                background?.close()
                mutableUiState.update { it.copy(isProcessing = false, isStopping = false) }
                applyCurrentModelParamsIfIdle()
                if (kotlin.coroutines.coroutineContext[Job]?.isActive == true) resumeDialogueVoiceInput()
            }
        }
    }

    private fun validateCalendarField(field: CalendarEventField, rawValue: String): Result<String> = runCatching {
        when (field) {
            CalendarEventField.Title -> rawValue.trim().also { require(it.isNotEmpty()) { "Название события не может быть пустым." } }
            CalendarEventField.Date -> LocalDate.parse(rawValue.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
                .format(DateTimeFormatter.ISO_LOCAL_DATE)
            CalendarEventField.Time -> LocalTime.parse(rawValue.trim(), DateTimeFormatter.ofPattern("HH:mm"))
                .format(DateTimeFormatter.ofPattern("HH:mm"))
            CalendarEventField.DurationMinutes -> rawValue.trim().toInt().also {
                require(it > 0) { "Длительность должна быть больше нуля." }
            }.toString()
            CalendarEventField.Value -> rawValue.trim().toLongOrNull()?.toString()
                ?: error("Ценность должна быть целым числом.")
        }
    }

    private fun isCalendarDateTime(value: String): Boolean =
        runCatching { LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }.isSuccess

    private fun isCalendarDate(value: String): Boolean =
        runCatching { LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE) }.isSuccess

    private fun isCalendarTime(value: String): Boolean =
        runCatching { LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm")) }.isSuccess

    private fun formatCalendarEventStart(epochMillis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalDateTime()
            .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    private fun eventDurationMinutes(startEpochMillis: Long, endEpochMillis: Long): Long =
        (endEpochMillis - startEpochMillis) / MILLIS_PER_MINUTE

    override fun onCleared() {
        cancelPendingVoiceModeShutdown()
        stopGeneration(resumeDialogue = false)
        stopVoiceInput()
        (voiceInput as? AutoCloseable)?.close()
        voiceBackgroundSession?.close()
        voiceBackgroundSession = null
        speechPlaybackController?.close()
        llmEngine.close()
    }

    private fun observeSpeechPlayback() {
        val controller = speechPlaybackController ?: return
        viewModelScope.launch {
            controller.state.collect { playbackState ->
                mutableUiState.update { it.copy(speechPlaybackState = playbackState) }
                // A delayed Stopped -> Idle from the old mode cannot close a newly enabled mic.
                if (!voiceConversation.accepts(speechPlaybackConversation, uiState.value.activeChatId)) {
                    isManualMessagePlayback = false
                    previousSpeechPlaybackState = playbackState
                    return@collect
                }
                if (playbackState is SpeechPlaybackState.Playing || playbackState is SpeechPlaybackState.Generating) {
                    val preferences = settingsRepository.readAudioPreferences()
                    // Reading settings may suspend while a manual microphone tap stops TTS.
                    // An obsolete Playing event must not close the user's new recording.
                    if (controller.state.value != playbackState) return@collect
                    if (!preferences.voiceInterruptionEnabled) stopVoiceInput()
                    else if (calendarDraftVoiceTarget == null && uiState.value.isVoiceMode) startVoiceInput()
                }
                // A stopped TTS must not close the microphone or restart V3's command window.
                if (awaitingInterruptedInput || uiState.value.voiceDraft.isRecording || calendarDraftVoiceTarget != null ||
                    (playbackState is SpeechPlaybackState.Idle && uiState.value.isProcessing)) {
                    isManualMessagePlayback = false
                    cancelPendingVoiceModeShutdown()
                    previousSpeechPlaybackState = playbackState
                    return@collect
                }
                if (isManualMessagePlayback &&
                    (playbackState is SpeechPlaybackState.Idle || playbackState is SpeechPlaybackState.Error)
                ) {
                    isManualMessagePlayback = false
                    if ((uiState.value.dialogueModeEnabled || wakeWordEnabled) && uiState.value.isVoiceMode &&
                        !uiState.value.isProcessing
                    ) {
                        startVoiceInput()
                    } else {
                        scheduleVoiceModeShutdown()
                    }
                } else if (playbackState is SpeechPlaybackState.Idle &&
                    previousSpeechPlaybackState !is SpeechPlaybackState.Idle
                ) {
                    if ((uiState.value.dialogueModeEnabled || wakeWordEnabled) && uiState.value.isVoiceMode &&
                        !uiState.value.isProcessing
                    ) {
                        startVoiceInput()
                    } else {
                        scheduleVoiceModeShutdown()
                    }
                } else if (playbackState !is SpeechPlaybackState.Idle) {
                    cancelPendingVoiceModeShutdown()
                }
                previousSpeechPlaybackState = playbackState
            }
        }
    }

    private fun scheduleVoiceModeShutdown() {
        cancelPendingVoiceModeShutdown()
        if (!uiState.value.isVoiceMode || uiState.value.isClearingChat) return
        val conversation = voiceConversation.ticket(uiState.value.activeChatId) ?: return
        voiceModeShutdownJob = viewModelScope.launch {
            delay(VOICE_MODE_SHUTDOWN_DELAY_MILLIS)
            if (voiceConversation.accepts(conversation, uiState.value.activeChatId) &&
                uiState.value.speechPlaybackState is SpeechPlaybackState.Idle) {
                setVoiceMode(false)
            }
        }
    }

    private fun cancelPendingVoiceModeShutdown() {
        voiceModeShutdownJob?.cancel()
        voiceModeShutdownJob = null
    }

    private fun resumeDialogueVoiceInput() {
        val state = uiState.value
        if (state.isClearingChat) return
        if (calendarDraftVoiceTarget != null) return
        if ((!state.dialogueModeEnabled && !wakeWordEnabled && !awaitingInterruptedInput) || !state.isVoiceMode || state.isProcessing) return

        cancelPendingVoiceModeShutdown()
        startVoiceInput()
    }

    private fun observeVoiceInput() {
        val inputProvider = voiceInput ?: return
        viewModelScope.launch {
            inputProvider.observeInput().collect { event ->
                val preferences = settingsRepository.readAudioPreferences()
                if (event.sessionId != activeVoiceInputSessionId) return@collect
                if (isSpeechPlaybackActive() && !preferences.voiceInterruptionEnabled) return@collect
                val state = mutableUiState.value
                if (state.isVoiceMode && !manualVoiceInput && activeVoiceInputPolicy != preferences.inputPolicy()) return@collect
                if (!voiceConversation.accepts(activeVoiceConversation, state.activeChatId)) return@collect
                when {
                    calendarDraftVoiceTarget != null -> {
                        val target = calendarDraftVoiceTarget
                        stopCalendarDraftVoiceInput()
                        if (target != null) calendarDraftController.edit(target.first, target.second, event.transcript)
                    }
                    state.voiceDraft.isRecording && !state.isProcessing -> {
                        appendVoiceDraftTranscript(event.transcript)
                    }
                    state.isVoiceMode && !state.isProcessing -> {
                        sendMessageInternal(event.transcript, preserveVoiceMode = state.dialogueModeEnabled || wakeWordEnabled, voiceReply = true)
                    }
                }
            }
        }
    }

    private fun observeVoiceBackgroundSession() {
        viewModelScope.launch {
            uiState.collect { state ->
                if (!state.isVoiceMode && !state.voiceDraft.isRecording &&
                    calendarDraftVoiceTarget == null
                ) {
                    voiceBackgroundSession?.close()
                    voiceBackgroundSession = null
                }
            }
        }
    }

    private fun startVoiceInput(continuous: Boolean = false) {
        if (voiceInput == null || uiState.value.isClearingChat) return
        val conversation = voiceConversation.ticket(uiState.value.activeChatId) ?: return
        voiceStartJob?.cancel()
        voiceStartJob = viewModelScope.launch {
            try {
                var prefs = settingsRepository.readAudioPreferences()
                if (!voiceConversation.accepts(conversation, uiState.value.activeChatId)) return@launch
                var capture = VoicePlaybackInputPolicy.capture(prefs, isSpeechPlaybackActive(),
                    continuous || manualVoiceInput || calendarDraftVoiceTarget != null)
                if (capture == VoicePlaybackInputPolicy.Capture.STOP) {
                    activeVoiceInputSessionId = null
                    activeVoiceInputPolicy = null
                    activeVoiceConversation = null
                    voiceInput.stop()
                    return@launch
                }
                val background = voiceBackgroundSession ?: GenerationForegroundService.acquire(
                    context, GenerationForegroundService.Kind.Microphone,
                ).also { voiceBackgroundSession = it }
                background.awaitReady()
                if (!voiceConversation.accepts(conversation, uiState.value.activeChatId)) return@launch
                // The selected mode may change while the foreground service is starting.
                prefs = settingsRepository.readAudioPreferences()
                capture = VoicePlaybackInputPolicy.capture(prefs, isSpeechPlaybackActive(),
                    continuous || manualVoiceInput || calendarDraftVoiceTarget != null)
                if (isSpeechPlaybackActive() && !prefs.voiceInterruptionEnabled) {
                    if (manualVoiceInput || continuous || calendarDraftVoiceTarget != null) {
                        speechPlaybackController?.stop(SpeechStopReason.VoiceInput)
                    } else {
                        activeVoiceInputSessionId = null
                        activeVoiceInputPolicy = null
                        activeVoiceConversation = null
                        voiceInput.stop()
                        return@launch
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!voiceConversation.accepts(conversation, uiState.value.activeChatId)) return@launch
                activeVoiceInputSessionId = when {
                    capture == VoicePlaybackInputPolicy.Capture.ACTIVATION -> voiceInput.startWakeWord()
                    continuous || manualVoiceInput -> voiceInput.startContinuous(
                        noiseSuppressionEnabled = if (continuous && uiState.value.voiceDraft.isRecording)
                            uiState.value.voiceDraft.noiseSuppressionEnabled else true,
                    )
                    else -> voiceInput.start()
                }
                activeVoiceInputPolicy = prefs.inputPolicy()
                activeVoiceConversation = conversation
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                stopCalendarDraftVoiceInput()
                activeVoiceInputSessionId = null
                activeVoiceInputPolicy = null
                activeVoiceConversation = null
                voiceBackgroundSession?.close()
                voiceBackgroundSession = null
                mutableUiState.update {
                    it.copy(
                        error = error.userMessage(),
                        isVoiceMode = false,
                        voiceDraft = it.voiceDraft.copy(isRecording = false),
                    )
                }
            }
        }
    }

    private fun observeVoiceInputErrors() {
        val inputProvider = voiceInput ?: return
        viewModelScope.launch {
            inputProvider.observeErrors().collect { event ->
                if (event.sessionId != activeVoiceInputSessionId) return@collect
                val state = mutableUiState.value
                if (!voiceConversation.accepts(activeVoiceConversation, state.activeChatId)) return@collect
                if (!state.isVoiceMode && !state.voiceDraft.isRecording &&
                    state.calendarEventDraft?.isVoiceInputActive != true
                ) return@collect

                mutableUiState.update {
                    it.copy(
                        error = event.cause.message ?: "Не удалось обработать голосовой ввод",
                        isVoiceMode = false,
                        voiceDraft = it.voiceDraft.copy(isRecording = false),
                    )
                }
                stopCalendarDraftVoiceInput()
                activeVoiceInputSessionId = null
                activeVoiceInputPolicy = null
                activeVoiceConversation = null
            }
        }
    }

    private fun hideVoiceDraftAndEnterVoiceMode() {
        val state = mutableUiState.value
        if (!state.voiceDraft.isVisible) return

        stopVoiceInput()
        mutableUiState.update {
            it.copy(
                isVoiceMode = true,
                voiceDraft = state.voiceDraft.copy(isVisible = false, isRecording = false),
                error = null,
            )
        }
        startVoiceInput()
    }

    private fun stopVoiceInput() {
        awaitingInterruptedInput = false
        manualVoiceInput = false
        calendarDraftVoiceTarget?.let { target ->
            calendarDraftVoiceTarget = null
            calendarDraftController.update(target.first, persist = false) { it.copy(isVoiceInputActive = false) }
        }
        voiceStartJob?.cancel()
        voiceStartJob = null
        activeVoiceInputSessionId = null
        activeVoiceInputPolicy = null
        activeVoiceConversation = null
        voiceInput?.stop()
    }

    private fun isSpeechPlaybackActive(): Boolean = speechPlaybackController?.state?.value.let {
        it is SpeechPlaybackState.Playing || it is SpeechPlaybackState.Generating
    }

    private fun restoreVoiceDraft() {
        if (voiceDraftRestoreInProgress || voiceDraftRestored) return
        voiceDraftRestoreInProgress = true
        viewModelScope.launch {
            try {
                val draft = voiceDraftPersistence.restore()
                voiceDraftRestored = !voiceDraftPersistence.restoreFailed
                if (draft != null) {
                    mutableUiState.update { state ->
                        state.copy(voiceDraft = state.voiceDraft.restored(draft).let {
                            if (openVoiceDraftAfterRestore) it.copy(isVisible = false) else it
                        }, voiceDraftStorageError = null)
                    }
                }
                if (voiceDraftRestored && openVoiceDraftAfterRestore) {
                    openVoiceDraftAfterRestore = false
                    startVoiceDraft()
                }
            } finally {
                voiceDraftRestoreInProgress = false
            }
        }
    }

    private suspend fun appendVoiceDraftTranscript(transcript: String) {
        val current = mutableUiState.value.voiceDraft
        val updated = current.appendTranscript(transcript)
        if (updated == current) return
        mutableUiState.update { it.copy(isVoiceDraftStorageBusy = true, voiceDraftStorageError = null) }
        if (updated.isLimitReached) stopVoiceInput()
        try {
            if (voiceDraftPersistence.saveAndAwait(updated.text)) {
                // A collapse, navigation or microphone stop during the write stays in effect.
                mutableUiState.update {
                    it.copy(voiceDraft = it.voiceDraft.copy(text = updated.text,
                        isVisible = it.voiceDraft.isVisible && !updated.isLimitReached,
                        isRecording = it.voiceDraft.isRecording && !updated.isLimitReached))
                }
            } else {
                stopVoiceInput()
                mutableUiState.update { it.copy(voiceDraft = it.voiceDraft.copy(isRecording = false)) }
            }
        } finally {
            mutableUiState.update { it.copy(isVoiceDraftStorageBusy = false) }
        }
    }

    private fun clearPersistedVoiceDraft() {
        voiceDraftPersistence.clear()
    }

    fun observeAppSession() {
        activeChatJob?.cancel()
        mutableUiState.update { it.copy(sessionError = null) }
        activeChatJob = viewModelScope.launch {
            try {
                ObserveAppSessionUseCase(settingsRepository, chatRepository)().collect { session ->
                    // An older in-flight write/history read cannot undo the latest navigation intent.
                    // Retain the latest target even after observing it: an old buffered result must
                    // not undo a rapid Calendar -> Chat -> Calendar round trip.
                    if (requestedNavigation != null && requestedNavigation != session.navigation) return@collect
                    moveVoiceConversation(session.navigation.chatId)
                    if (uiState.value.activeChatId != session.navigation.chatId) cancelContextVoiceResume()
                    if (uiState.value.activeChatId != session.navigation.chatId && contextDecisions.pressure.value != null) {
                        stopGeneration(resumeDialogue = false)
                    }
                    if (uiState.value.activeChatId != session.navigation.chatId) closeCalendarDraftEditor()
                    val messages = pendingChatMessages.merge(session.navigation.chatId, session.messages)
                    mutableUiState.update { state ->
                        state.copy(
                            navigationState = session.navigation,
                            systemPromptEnabled = session.navigation.isCalendarMode,
                            activeChatId = session.navigation.chatId,
                            isClearingChat = chatClear.isClearing(session.navigation.chatId),
                            messages = messages,
                            isHistoryLoaded = true,
                            chatScrollPosition = session.scrollPosition,
                            isChatScrollPositionLoaded = true,
                            sessionError = null,
                        )
                    }
                    applyCurrentModelParamsIfIdle()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableUiState.update {
                    it.copy(sessionError = error.userMessage(), error = error.userMessage())
                }
            }
        }
    }

    private fun observeModelState() {
        viewModelScope.launch {
            llmEngine.state.collect { modelState ->
                mutableUiState.update { current ->
                    val startup = when {
                        current.modelStartup is ModelStartup.Loading || modelStartup.releasing -> current.modelStartup
                        modelState == ModelState.Ready && llmEngine.isModelReady -> ModelStartup.Ready
                        modelState is ModelState.Error -> ModelStartup.Failed(modelState.message)
                        modelState == ModelState.Unloaded && current.modelStartup == ModelStartup.Ready -> ModelStartup.Idle
                        else -> current.modelStartup
                    }
                    current.copy(modelState = modelState, modelStartup = startup)
                }
            }
        }
    }

    private fun updateMessage(message: ChatMessage, isStreaming: Boolean = false) {
        if (pendingChatMessages.isDiscarded(message)) return
        pendingChatMessages.put(message, isStreaming)
        mutableUiState.update { state ->
            if (state.activeChatId != message.chatId) state
            else state.copy(messages = if (state.messages.any { it.id == message.id }) {
                state.messages.map { current -> if (current.id == message.id) message else current }
            } else {
                state.messages + message
            })
        }
    }

    private suspend fun replaceAssistantReply(messageId: String, reply: String) {
        val originalMessage = pendingChatMessages.find(messageId) ?: mutableUiState.value.messages
            .firstOrNull { it.id == messageId }
            // A calendar command can finish after the user has switched to the other chat.
            ?: withContext(Dispatchers.IO) {
                chatRepository.observeMessages("calendar").first().firstOrNull { it.id == messageId }
            }
            ?: return
        val updatedMessage = originalMessage.copy(content = reply)
        updateMessage(updatedMessage)
        withContext(Dispatchers.IO) { chatRepository.saveMessage(updatedMessage) }
    }

    private fun Throwable.userMessage(): String = message ?: "Не удалось сгенерировать ответ"

    private companion object {
        const val MODEL_SETTINGS_OPEN = "modelSettingsOpen"
        val benchmarkMutex = Mutex()
        const val TAG = "ChatViewModel"
        const val MAX_LOGCAT_PAYLOAD_LENGTH = 3500
        const val MAX_MODEL_FILE_NAME_LENGTH = 128
        const val MAX_MODEL_FILE_BYTES = 8L * 1024 * 1024 * 1024
        const val VOICE_MODE_SHUTDOWN_DELAY_MILLIS = 1_000L
        const val MILLIS_PER_MINUTE = 60_000L
        const val MILLIS_PER_DAY = 24L * 60L * MILLIS_PER_MINUTE
    }
}
