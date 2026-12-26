package com.example.aiassistent1.presentation.viewmodel

import com.example.aiassistent1.domain.model.ChatMessage
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.ModelParameterProfiles
import com.example.aiassistent1.domain.model.FloatingControlPositions
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.ModelLoadStage
import com.example.aiassistent1.domain.model.SpeechRate
import com.example.aiassistent1.domain.model.ScreenPreferences
import com.example.aiassistent1.domain.model.StoredModel
import com.example.aiassistent1.presentation.playback.SpeechPlaybackState

enum class ModelAvailability {
    Checking,
    Missing,
    Available,
}

sealed interface ModelStartup {
    data object Idle : ModelStartup
    data class Loading(
        val fileName: String,
        val forBenchmark: Boolean = false,
        val waitingForWorker: Boolean = false,
        val retryAtElapsedMillis: Long? = null,
        val stage: ModelLoadStage = ModelLoadStage.INITIALIZING,
    ) : ModelStartup
    data object StartDeclined : ModelStartup
    data class Failed(val message: String) : ModelStartup
    data object Ready : ModelStartup
}

data class ChatUiState(
    val navigationState: AppNavigationState? = null,
    val sessionError: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val isHistoryLoaded: Boolean = false,
    val inputDraft: ChatInputDraftState = ChatInputDraftState(),
    val chatScrollPosition: ChatScrollPosition = ChatScrollPosition(),
    val isChatScrollPositionLoaded: Boolean = false,
    val floatingControlPositions: FloatingControlPositions = FloatingControlPositions(),
    val isFloatingControlPositionsLoaded: Boolean = false,
    val modelState: ModelState = ModelState.Unloaded,
    val modelStartup: ModelStartup = ModelStartup.Idle,
    val modelStartedBefore: Boolean = false,
    val modelStartupDialogRequestId: Long = 0L,
    val showModelSettings: Boolean = false,
    // A settings edit must never change the parameters used by the running model.
    val pendingComputeMode: ComputeMode? = null,
    val benchmarkResolved: Boolean = false,
    val performanceBenchmark: PerformanceBenchmark? = null,
    val benchmarkDraft: PerformanceBenchmark? = null,
    val manualBenchmarkChoice: InferenceBackend? = null,
    val savingBenchmark: Boolean = false,
    val showPerformanceBenchmark: Boolean = false,
    val startupDialogDismissedAfterBenchmark: Boolean = false,
    val modelAvailability: ModelAvailability = ModelAvailability.Checking,
    val calendarDrafts: CalendarDraftsState = CalendarDraftsState(),
    val calendarChatPrompt: CalendarChatPromptUiState? = null,
    val isProcessing: Boolean = false,
    val isCheckingRequest: Boolean = false,
    val isClearingChat: Boolean = false,
    val isVoiceMode: Boolean = false,
    val voiceDraft: VoiceDraftState = VoiceDraftState(),
    val isVoiceDraftStorageBusy: Boolean = false,
    val voiceDraftStorageError: String? = null,
    val savedTextDrafts: SavedTextDraftsState = SavedTextDraftsState(),
    val speechPlaybackState: SpeechPlaybackState = SpeechPlaybackState.Idle,
    val error: String? = null,
    val snackbarMessage: String? = null,
    val snackbarEventId: String? = null,
    val voiceModeNotice: VoiceModeNotice? = null,
    val isStopping: Boolean = false,
    val showDeleteMessageConfirmation: Boolean = true,
    val showClearChatConfirmation: Boolean = true,
    val hideCurrentMonth: Boolean = false,
    val hideCurrentYear: Boolean = true,
    val screenPreferences: ScreenPreferences? = null,
    val smoothResponseEnabled: Boolean = false,
    val calendarModelReplyEnabled: Boolean = true,
    val systemPromptEnabled: Boolean = true,
    val dialogueModeEnabled: Boolean = false,
    val autoPlaybackEnabled: Boolean = true,
    val activeChatId: String = "general",
    val speechRate: Float = SpeechRate.DEFAULT,
    val availableModels: List<StoredModel> = emptyList(),
    val selectedModel: String = "",
    val modelProfiles: ModelParameterProfiles = ModelParameterProfiles(),
    val areModelParamsLoaded: Boolean = false,
    val chatHistoryPolicy: com.example.aiassistent1.domain.model.ChatHistoryPolicy = com.example.aiassistent1.domain.model.ChatHistoryPolicy.ASK,
    val chatContextPressure: com.example.aiassistent1.domain.model.ChatContextPressure? = null,
    val savedCalendarCards: Map<String, SavedCalendarEventCardState> = emptyMap(),
) {
    val isCalendarMode: Boolean get() = activeChatId == "calendar"
    val benchmarkReport get() = benchmarkDraft ?: performanceBenchmark
    val benchmarkSelection get() = manualBenchmarkChoice ?: benchmarkReport?.priority ?: benchmarkReport?.fastest
    val needsPerformanceBenchmark: Boolean get() = performanceBenchmark?.let { it.priority == null } == true
    private val hasAvailableBenchmarkModel: Boolean get() =
        benchmarkResolved && modelAvailability == ModelAvailability.Available &&
            selectedModel.isNotBlank() && benchmarkReport?.modelName == selectedModel &&
            modelState !is ModelState.Importing

    val canOpenPerformanceBenchmark: Boolean get() = hasAvailableBenchmarkModel &&
        !isProcessing && !savingBenchmark && modelStartup !is ModelStartup.Loading

    val shouldShowPerformanceBenchmark: Boolean get() =
        !showModelSettings && showPerformanceBenchmark && hasAvailableBenchmarkModel && when (modelStartup) {
            ModelStartup.Ready -> true
            is ModelStartup.Loading -> (modelStartup.forBenchmark || savingBenchmark) && modelStartup.fileName == selectedModel
            else -> false
        }

    val canTestModel: Boolean get() = canOpenPerformanceBenchmark && showPerformanceBenchmark &&
        modelStartup == ModelStartup.Ready && !benchmarkReport?.measurements.isNullOrEmpty()
    val modelProfile: ModelProfile get() = ModelProfile.forCalendarMode(isCalendarMode)
    val modelParams: GenerationParams get() = modelProfiles[modelProfile]
    val settingsComputeMode: ComputeMode get() = pendingComputeMode ?: modelParams.computeMode
    val confirmingComputeMode: Boolean get() = pendingComputeMode != null && !showModelSettings &&
        modelStartup !is ModelStartup.Loading && modelState !is ModelState.Importing
    val isGenerating: Boolean get() = isProcessing && !isCheckingRequest
    val calendarEventDraft: CalendarEventDraftUiState? get() = calendarDrafts.selected
}
