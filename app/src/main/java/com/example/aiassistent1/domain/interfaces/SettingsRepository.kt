package com.example.aiassistent1.domain.interfaces

import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.CalendarViewState
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.FloatingControlPositions
import com.example.aiassistent1.domain.model.ScreenOrientation
import com.example.aiassistent1.domain.model.ScreenPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val audioPreferences: Flow<com.example.aiassistent1.domain.model.AudioPreferences>
    suspend fun readAudioPreferences(): com.example.aiassistent1.domain.model.AudioPreferences
    suspend fun completeVoiceEnrollment(revision: Long): Boolean
    suspend fun setWakeWordEnabled(enabled: Boolean)
    suspend fun setWakeWordEngine(engine: com.example.aiassistent1.domain.model.WakeWordEngine)
    suspend fun setVoiceActivationMode(mode: com.example.aiassistent1.domain.model.VoiceActivationMode)
    suspend fun setVoiceInterruptionEnabled(enabled: Boolean)
    suspend fun invalidateAudioSession()
    suspend fun setRecordingDirectory(uri: String?)
    val navigationState: Flow<AppNavigationState>
    suspend fun setAppDestination(destination: AppDestination)
    suspend fun setNavigationState(state: AppNavigationState)

    val selectedModel: StateFlow<String?>
    suspend fun setSelectedModel(modelName: String, importedSha256: String? = null)

    /** Emits only after reading storage, without a temporary default snapshot. */
    fun getParamsForModel(modelName: String, profile: ModelProfile): Flow<GenerationParams>
    suspend fun updateParamsForModel(modelName: String, profile: ModelProfile, params: GenerationParams)
    /** Shared by all tasks of the selected model. Profile writes must not change this setting. */
    suspend fun setComputeMode(mode: ComputeMode)
    fun refreshModelMemory() = Unit

    val showDeleteMessageConfirmation: StateFlow<Boolean>
    suspend fun setShowDeleteMessageConfirmation(show: Boolean)

    val showClearChatConfirmation: StateFlow<Boolean>
    suspend fun setShowClearChatConfirmation(show: Boolean)

    val hideCurrentMonth: StateFlow<Boolean>
    suspend fun setHideCurrentMonth(hide: Boolean)

    val hideCurrentYear: StateFlow<Boolean>
    suspend fun setHideCurrentYear(hide: Boolean)

    /** Emits saved screen settings together, without a temporary default snapshot. */
    val screenPreferences: Flow<ScreenPreferences>
    suspend fun setOrientationLocked(locked: Boolean)
    suspend fun setScreenOrientation(orientation: ScreenOrientation)
    suspend fun setProximityScreenOffEnabled(enabled: Boolean)

    val smoothResponseEnabled: StateFlow<Boolean>
    suspend fun setSmoothResponseEnabled(enabled: Boolean)

    val calendarModelReplyEnabled: StateFlow<Boolean>
    suspend fun setCalendarModelReplyEnabled(enabled: Boolean)

    val systemPromptEnabled: StateFlow<Boolean>
    suspend fun setSystemPromptEnabled(enabled: Boolean)

    val dialogueModeEnabled: StateFlow<Boolean>
    suspend fun setDialogueModeEnabled(enabled: Boolean)

    val autoPlaybackEnabled: StateFlow<Boolean>
    suspend fun setAutoPlaybackEnabled(enabled: Boolean)

    val speechRate: StateFlow<Float>
    suspend fun setSpeechRate(rate: Float)

    val chatScrollPosition: Flow<ChatScrollPosition>
    suspend fun setChatScrollPosition(position: ChatScrollPosition)

    val floatingControlPositions: Flow<FloatingControlPositions>
    suspend fun setFloatingControlPositions(positions: FloatingControlPositions)

    val calendarViewState: Flow<CalendarViewState>
    suspend fun setCalendarViewState(state: CalendarViewState)

    val isFirstRun: Flow<Boolean>
    suspend fun setFirstRunCompleted()
    suspend fun openPerformanceBenchmark(): PerformanceBenchmark?
    suspend fun confirmPerformanceBenchmark(report: PerformanceBenchmark)
    suspend fun hasStartedModel(modelSha256: String): Boolean
    suspend fun markModelStarted(modelSha256: String)

    /** Retired owner verification. Legacy callers always observe false and cannot enable it. */
    val voiceIdEnabled: StateFlow<Boolean>
    suspend fun setVoiceIdEnabled(enabled: Boolean)

    val voiceIdNeedsEnrollment: StateFlow<Boolean>
    suspend fun setVoiceIdNeedsEnrollment(needsEnrollment: Boolean)

    val customWakeWord: StateFlow<String>
    suspend fun setCustomWakeWord(word: String)

    /** One visible name: also the call name in NAME mode; display-only in DIRECT and PERSONAL_WORD. */
    val assistantDisplayName: Flow<String>
    suspend fun setAssistantDisplayName(name: String)

    val autoSummaryEnabled: StateFlow<Boolean>
    suspend fun setAutoSummaryEnabled(enabled: Boolean)

    val conferenceModeEffectsEnabled: StateFlow<Boolean>
    suspend fun setConferenceModeEffectsEnabled(enabled: Boolean)


    val activationSoundUri: StateFlow<String?>
    suspend fun setActivationSoundUri(uri: String?)

    suspend fun setMessageSentSoundEnabled(enabled: Boolean)
    suspend fun setActivationTimeoutSoundEnabled(enabled: Boolean)

    val hapticFeedbackEnabled: StateFlow<Boolean>
    suspend fun setHapticFeedbackEnabled(enabled: Boolean)
}
