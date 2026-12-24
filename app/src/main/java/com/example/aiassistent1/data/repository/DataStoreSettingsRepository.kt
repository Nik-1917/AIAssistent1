package com.example.aiassistent1.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.aiassistent1.domain.interfaces.SettingsRepository
import com.example.aiassistent1.data.model.GgufMetadataReader
import com.example.aiassistent1.data.model.ModelFingerprint
import com.example.aiassistent1.data.model.ModelFileStamp
import com.example.aiassistent1.data.local.ChatDatabase
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.model.benchmarkMode
import com.example.aiassistent1.data.model.ModelMemoryGuard
import com.example.aiassistent1.domain.model.DeviceContextLimit
import com.example.aiassistent1.domain.model.MemoryLimitStatus
import com.example.aiassistent1.domain.model.ContextResponseRatio
import com.example.aiassistent1.domain.model.ModelContextLimits
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.CalendarViewState
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.FloatingControlPositions
import com.example.aiassistent1.domain.model.ScreenOrientation
import com.example.aiassistent1.domain.model.ScreenPreferences
import com.example.aiassistent1.domain.model.SpeechRate
import com.example.aiassistent1.domain.model.AssistantDisplayName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val profileFile: java.io.File? = null,
    private val readModelContextLength: suspend (String) -> Int? = { null },
    private val readModelMemoryLimit: suspend (String, GenerationParams) -> DeviceContextLimit? = { _, _ -> null },
    private val memoryChanges: kotlinx.coroutines.flow.Flow<Long> = flowOf(0L),
    private val refreshMemory: () -> Unit = {},
    private val hadChatDatabaseAtStartup: Boolean = false,
    private val modelsDirectory: () -> java.io.File? = { null },
) : SettingsRepository {
    constructor(context: Context, scope: CoroutineScope, memoryGuard: ModelMemoryGuard) : this(context.settingsStore, scope,
        java.io.File(context.noBackupFilesDir, "voice_profile.bin"),
        readModelContextLength = { modelName ->
            withContext(Dispatchers.IO) {
                context.getExternalFilesDir("models")?.let { GgufMetadataReader.readInDirectory(it, modelName) }
            }
        },
        readModelMemoryLimit = { modelName, params ->
            withContext(Dispatchers.IO) {
                val file = context.getExternalFilesDir("models")
                    ?.let { GgufMetadataReader.resolveInDirectory(it, modelName) }
                file?.let { memoryGuard.assess(it, params) }
                    ?: DeviceContextLimit(0, MemoryLimitStatus.METADATA_UNAVAILABLE)
            }
        },
        memoryChanges = memoryGuard.changes,
        refreshMemory = memoryGuard::refresh,
        hadChatDatabaseAtStartup = context.getDatabasePath(ChatDatabase.FILE_NAME).isFile,
        modelsDirectory = { context.getExternalFilesDir("models") },
    )

    private val appDestinationKey = stringPreferencesKey("last_app_destination")
    private val selectedModelKey = stringPreferencesKey("selected_model")
    private val computeModeKey = stringPreferencesKey("compute_mode")
    private val showDeleteMessageConfirmationKey = booleanPreferencesKey("show_delete_message_confirmation")
    private val showClearChatConfirmationKey = booleanPreferencesKey("show_clear_chat_confirmation")
    private val legacyCompactDatesEnabledKey = booleanPreferencesKey("compact_dates_enabled")
    private val hideCurrentMonthKey = booleanPreferencesKey("hide_current_month")
    private val hideCurrentYearKey = booleanPreferencesKey("hide_current_year")
    private val orientationLockedKey = booleanPreferencesKey("screen_orientation_locked")
    private val screenOrientationKey = stringPreferencesKey("screen_orientation")
    private val proximityScreenOffEnabledKey = booleanPreferencesKey("proximity_screen_off_enabled")
    private val smoothResponseEnabledKey = booleanPreferencesKey("smooth_response_enabled")
    private val calendarModelReplyEnabledKey = booleanPreferencesKey("calendar_model_reply_enabled")
    private val systemPromptEnabledKey = booleanPreferencesKey("system_prompt_enabled")
    private val dialogueModeEnabledKey = booleanPreferencesKey("dialogue_mode_enabled")
    private val autoPlaybackEnabledKey = booleanPreferencesKey("auto_playback_enabled")
    private val speechRateKey = floatPreferencesKey("speech_rate")
    private val chatScrollAnchorMessageIdKey = stringPreferencesKey("chat_scroll_anchor_message_id")
    private val chatScrollOffsetKey = intPreferencesKey("chat_scroll_offset")
    private val speechCardXdpKey = floatPreferencesKey("speech_card_x_dp")
    private val speechCardYdpKey = floatPreferencesKey("speech_card_y_dp")
    private val calendarButtonXdpKey = floatPreferencesKey("calendar_button_x_dp")
    private val calendarButtonYdpKey = floatPreferencesKey("calendar_button_y_dp")
    private val floatingControlsRelativeToHeaderKey = booleanPreferencesKey("floating_controls_relative_to_header")
    private val calendarVisibleMonthKey = stringPreferencesKey("calendar_visible_month")
    private val calendarSelectedDateKey = stringPreferencesKey("calendar_selected_date")
    private val isFirstRunKey = booleanPreferencesKey("is_first_run")
    private val benchmarkKey = stringPreferencesKey("first_launch_performance")
    private fun fingerprintKey(name: String) = stringPreferencesKey("model_fingerprint/$name")
    private fun reportKey(hash: String) = stringPreferencesKey("model_benchmark/$hash")
    private fun startedKey(hash: String) = booleanPreferencesKey("model_started/$hash")
    private fun modeKey(hash: String) = stringPreferencesKey("model_compute_mode/$hash")

    private fun Preferences.modelHash(name: String) = this[fingerprintKey(name)]?.substringAfterLast(':')
    private fun Preferences.savedReport(hash: String) = this[reportKey(hash)]?.let(::readPerformanceBenchmark)
        ?.takeIf { it.modelSha256 == hash && it.priority != null }

    private val voiceIdEnabledKey = booleanPreferencesKey("voice_id_enabled")
    private val voiceRevisionKey = androidx.datastore.preferences.core.longPreferencesKey("voice_id_revision")
    private val audioPolicyRevisionKey = androidx.datastore.preferences.core.longPreferencesKey("audio_policy_revision")
    private val wakeWordEnabledKey = booleanPreferencesKey("wake_word_enabled")
    // New opt-in: the removed legacy barge_in_enabled value must not enable interruption.
    private val voiceInterruptionEnabledKey = booleanPreferencesKey("activation_voice_interruption_enabled")
    private val recordingDirectoryKey = stringPreferencesKey("conference_recording_directory")
    override suspend fun setRecordingDirectory(uri: String?) {
        dataStore.edit { if (uri == null) it.remove(recordingDirectoryKey) else it[recordingDirectoryKey] = uri }
    }
    override val audioPreferences = dataStore.data.map { p ->
        com.example.aiassistent1.domain.model.AudioPreferences(
            // Owner verification was retired. Ignore even a previously persisted opt-in.
            voiceIdEnabled = false,
            needsEnrollment = p[voiceIdNeedsEnrollmentKey] ?: false,
            revision = p[voiceRevisionKey] ?: 0L,
            policyRevision = p[audioPolicyRevisionKey] ?: 0L,
            wakeWord = p[customWakeWordKey] ?: "Ассистент",
            wakeWordEnabled = p[wakeWordEnabledKey] ?: false,
            allowVoiceInterruption = p[voiceInterruptionEnabledKey] ?: false,
            autoSummary = p[autoSummaryEnabledKey] ?: false,
            conferenceEffects = p[conferenceModeEffectsEnabledKey] ?: false,
            soundUri = p[activationSoundUriKey], haptics = p[hapticFeedbackEnabledKey] ?: true,
            messageSentSoundEnabled = p[messageSentSoundEnabledKey] ?: true,
            activationTimeoutSoundEnabled = p[activationTimeoutSoundEnabledKey] ?: true,
            recordingDirectory = p[recordingDirectoryKey],
            wakeWordEngine = com.example.aiassistent1.domain.model.WakeWordEngine.fromStored(p[wakeWordEngineKey]),
        )
    }
    override suspend fun readAudioPreferences() = audioPreferences.first()
    private val wakeWordEngineKey = stringPreferencesKey("wake_word_engine")
    override suspend fun setWakeWordEngine(engine: com.example.aiassistent1.domain.model.WakeWordEngine) {
        dataStore.edit {
            if (it[wakeWordEngineKey] != engine.name) {
                it[wakeWordEngineKey] = engine.name
                invalidateAudioPolicy(it)
            }
        }
    }
    override suspend fun setWakeWordEnabled(enabled: Boolean) {
        dataStore.edit {
            if ((it[wakeWordEnabledKey] ?: false) != enabled) {
                it[wakeWordEnabledKey] = enabled
                invalidateAudioPolicy(it)
            }
        }
    }
    override suspend fun setVoiceActivationMode(mode: com.example.aiassistent1.domain.model.VoiceActivationMode) {
        dataStore.edit {
            val name = if (mode == com.example.aiassistent1.domain.model.VoiceActivationMode.NAME) {
                normalizeActivationName(displayName(it).takeUnless { name -> name == AssistantDisplayName.DEFAULT }
                    ?: it[customWakeWordKey] ?: "Ассистент")
            } else null
            it[assistantDisplayNameKey] = name ?: displayName(it)
            val nameChanged = name != null && name != (it[customWakeWordKey] ?: "Ассистент")
            if (name != null) it[customWakeWordKey] = name
            it[voiceIdEnabledKey] = false
            val enabled = mode != com.example.aiassistent1.domain.model.VoiceActivationMode.DIRECT
            val engine = when (mode) {
                com.example.aiassistent1.domain.model.VoiceActivationMode.PERSONAL_WORD -> "METRIC_KWS"
                com.example.aiassistent1.domain.model.VoiceActivationMode.NAME -> "LEGACY_ASR"
                else -> it[wakeWordEngineKey] ?: "LEGACY_ASR"
            }
            if ((it[wakeWordEnabledKey] ?: false) != enabled || it[wakeWordEngineKey] != engine || nameChanged) {
                it[wakeWordEnabledKey] = enabled
                it[wakeWordEngineKey] = engine
                invalidateAudioPolicy(it)
            }
        }
    }
    override suspend fun setVoiceInterruptionEnabled(enabled: Boolean) {
        dataStore.edit {
            if ((it[voiceInterruptionEnabledKey] ?: false) != enabled) {
                it[voiceInterruptionEnabledKey] = enabled
                invalidateAudioPolicy(it)
            }
        }
    }
    private fun invalidateAudioPolicy(p: androidx.datastore.preferences.core.MutablePreferences) {
        p[audioPolicyRevisionKey] = (p[audioPolicyRevisionKey] ?: 0L) + 1L
    }
    override suspend fun invalidateAudioSession() { dataStore.edit { invalidateAudioPolicy(it) } }
    override suspend fun completeVoiceEnrollment(revision: Long): Boolean {
        var accepted = false
        dataStore.edit {
            if ((it[voiceRevisionKey] ?: 0L) == revision) {
                it[voiceIdNeedsEnrollmentKey] = false
                invalidateAudioPolicy(it)
                accepted = true
            }
        }
        return accepted
    }
    private fun invalidateProfile(p: androidx.datastore.preferences.core.MutablePreferences) {
        p[voiceRevisionKey] = (p[voiceRevisionKey] ?: 0L) + 1L
        p[voiceIdNeedsEnrollmentKey] = true
        invalidateAudioPolicy(p)
        profileFile?.let { android.util.AtomicFile(it).delete() }
    }
    private val voiceIdNeedsEnrollmentKey = booleanPreferencesKey("voice_id_needs_enrollment")
    private val customWakeWordKey = stringPreferencesKey("custom_wake_word")
    private val assistantDisplayNameKey = stringPreferencesKey("assistant_display_name")
    private val autoSummaryEnabledKey = booleanPreferencesKey("auto_summary_enabled")
    private val conferenceModeEffectsEnabledKey = booleanPreferencesKey("conference_mode_effects_enabled")
    private val activationSoundUriKey = stringPreferencesKey("activation_sound_uri")
    private val messageSentSoundEnabledKey = booleanPreferencesKey("message_sent_sound_enabled")
    private val activationTimeoutSoundEnabledKey = booleanPreferencesKey("activation_timeout_sound_enabled")
    private val hapticFeedbackEnabledKey = booleanPreferencesKey("haptic_feedback_enabled")
    
    // Кэш для StateFlow параметров, чтобы не пересоздавать их

    // No placeholder emission: navigation becomes available only after reading storage.
    override val navigationState = dataStore.data.map { preferences ->
        AppNavigationState(
            destination = AppDestination.entries.firstOrNull {
                it.name == preferences[appDestinationKey]
            } ?: AppDestination.CHAT,
            isCalendarMode = preferences[systemPromptEnabledKey] ?: true,
        ).normalized()
    }.distinctUntilChanged()

    override suspend fun setAppDestination(destination: AppDestination) {
        dataStore.edit { preferences ->
            preferences[appDestinationKey] = destination.name
            if (destination == AppDestination.CALENDAR) preferences[systemPromptEnabledKey] = true
        }
    }

    override suspend fun setNavigationState(state: AppNavigationState) {
        val target = state.normalized()
        dataStore.edit { preferences ->
            preferences[appDestinationKey] = target.destination.name
            preferences[systemPromptEnabledKey] = target.isCalendarMode
        }
    }

    override val selectedModel: StateFlow<String?> = dataStore.data
        .map { preferences ->
            val selectedModel: String? = preferences[selectedModelKey] ?: ""
            selectedModel
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    override val showDeleteMessageConfirmation: StateFlow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[showDeleteMessageConfirmationKey] ?: true
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    override val showClearChatConfirmation: StateFlow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[showClearChatConfirmationKey] ?: true
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    // Each new choice overrides the old shared switch; an explicitly saved legacy choice wins over defaults.
    override val hideCurrentMonth: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[hideCurrentMonthKey] ?: preferences[legacyCompactDatesEnabledKey] ?: false }
        .stateIn(scope, SharingStarted.Eagerly, false)

    override suspend fun setHideCurrentMonth(hide: Boolean) {
        dataStore.edit { it[hideCurrentMonthKey] = hide }
    }

    override val hideCurrentYear: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[hideCurrentYearKey] ?: preferences[legacyCompactDatesEnabledKey] ?: true }
        .stateIn(scope, SharingStarted.Eagerly, true)

    override suspend fun setHideCurrentYear(hide: Boolean) {
        dataStore.edit { it[hideCurrentYearKey] = hide }
    }

    override val screenPreferences = dataStore.data.map { preferences ->
        ScreenPreferences(
            orientationLocked = preferences[orientationLockedKey] ?: false,
            orientation = ScreenOrientation.entries.firstOrNull {
                it.name == preferences[screenOrientationKey]
            } ?: ScreenOrientation.PORTRAIT,
            proximityScreenOffEnabled = preferences[proximityScreenOffEnabledKey] ?: true,
        )
    }.distinctUntilChanged()

    override suspend fun setOrientationLocked(locked: Boolean) {
        // Keep the chosen orientation when the lock is disabled.
        dataStore.edit { it[orientationLockedKey] = locked }
    }

    override suspend fun setProximityScreenOffEnabled(enabled: Boolean) {
        dataStore.edit { it[proximityScreenOffEnabledKey] = enabled }
    }

    override suspend fun setScreenOrientation(orientation: ScreenOrientation) {
        dataStore.edit { preferences ->
            // A delayed UI event must not change the unavailable selector.
            if (preferences[orientationLockedKey] == true) {
                preferences[screenOrientationKey] = orientation.name
            }
        }
    }

    override val smoothResponseEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[smoothResponseEnabledKey] ?: false }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    override val calendarModelReplyEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[calendarModelReplyEnabledKey] ?: true }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = true,
        )

    override val systemPromptEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[systemPromptEnabledKey] ?: true }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = true,
        )

    override val dialogueModeEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[dialogueModeEnabledKey] ?: false }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    override val autoPlaybackEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[autoPlaybackEnabledKey] ?: true }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = true,
        )

    override val speechRate: StateFlow<Float> = dataStore.data
        .map { preferences -> SpeechRate.normalize(preferences[speechRateKey] ?: SpeechRate.DEFAULT) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = SpeechRate.DEFAULT,
        )

    override val chatScrollPosition: kotlinx.coroutines.flow.Flow<ChatScrollPosition> = dataStore.data
        .map { preferences ->
            ChatScrollPosition(
                anchorMessageId = preferences[chatScrollAnchorMessageIdKey],
                offset = (preferences[chatScrollOffsetKey] ?: 0).coerceAtLeast(0),
            )
        }

    override val floatingControlPositions: kotlinx.coroutines.flow.Flow<FloatingControlPositions> = dataStore.data
        .map { preferences ->
            val hasSavedPositions = listOf(speechCardXdpKey, speechCardYdpKey, calendarButtonXdpKey, calendarButtonYdpKey)
                .any { preferences[it] != null }
            val defaults = if (hasSavedPositions) {
                // Older versions stored offsets from the middle of the available area.
                FloatingControlPositions(0f, 0f, 0f, 0f, isRelativeToHeader = false)
            } else {
                FloatingControlPositions()
            }
            FloatingControlPositions(
                speechCardXdp = preferences[speechCardXdpKey] ?: defaults.speechCardXdp,
                speechCardYdp = preferences[speechCardYdpKey] ?: defaults.speechCardYdp,
                calendarButtonXdp = preferences[calendarButtonXdpKey] ?: defaults.calendarButtonXdp,
                calendarButtonYdp = preferences[calendarButtonYdpKey] ?: defaults.calendarButtonYdp,
                isRelativeToHeader = preferences[floatingControlsRelativeToHeaderKey] ?: defaults.isRelativeToHeader,
            )
        }

    override val isFirstRun: kotlinx.coroutines.flow.Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[isFirstRunKey] ?: true
        }

    override val calendarViewState: kotlinx.coroutines.flow.Flow<CalendarViewState> = dataStore.data
        .map { preferences ->
            CalendarViewState(
                visibleMonth = preferences[calendarVisibleMonthKey]?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
                selectedDate = preferences[calendarSelectedDateKey]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            )
        }

    override suspend fun setSelectedModel(modelName: String, importedSha256: String?) {
        val imported = importedSha256?.let { modelIdentity(modelName, cached = null, importedHash = it) }
        dataStore.edit { preferences ->
            if (imported != null) preferences[fingerprintKey(modelName)] = imported.fingerprint
            preferences[selectedModelKey] = modelName
        }
    }

    override fun getParamsForModel(modelName: String, profile: ModelProfile) = combine(dataStore.data, memoryChanges) { preferences, _ ->
        readModelParams(preferences, modelName, profile)
    }
        .distinctUntilChanged()

    override fun refreshModelMemory() = refreshMemory()

    override suspend fun setComputeMode(mode: ComputeMode) {
        dataStore.edit { preferences ->
            val hash = preferences[selectedModelKey]?.let { preferences.modelHash(it) }
            val key = if (hash != null && reportKey(hash) in preferences) modeKey(hash) else computeModeKey
            preferences[key] = mode.name
        }
    }

    private fun readComputeMode(preferences: Preferences): ComputeMode {
        preferences[computeModeKey]?.let { saved ->
            return ComputeMode.entries.firstOrNull { it.name == saved } ?: ComputeMode.AUTO
        }
        // Preserve an explicit CPU choice when merging old per-model/profile settings.
        return if (preferences.asMap().any { (key, value) ->
                key.name.startsWith("model_params/") && key.name.endsWith("/computeMode") &&
                    value == ComputeMode.CPU.name
            }) ComputeMode.CPU else ComputeMode.AUTO
    }

    private fun modelParamsPrefix(modelName: String, profile: ModelProfile) =
        "model_params/${profile.storageKey}/$modelName/"

    private suspend fun readModelParams(preferences: Preferences, modelName: String, profile: ModelProfile): GenerationParams {
        val prefix = modelParamsPrefix(modelName, profile)
        val defaults = profile.defaults
        // Legacy shared settings belong to calendar only. Chat starts with its own defaults.
        val legacyPrefix = if (profile == ModelProfile.CALENDAR) "${modelName}_" else null
        fun intValue(name: String, default: Int): Int = preferences[intPreferencesKey(prefix + name)]
            ?: legacyPrefix?.let { preferences[intPreferencesKey(it + name)] } ?: default
        fun floatValue(name: String, default: Float): Float = preferences[floatPreferencesKey(prefix + name)]
            ?: legacyPrefix?.let { preferences[floatPreferencesKey(it + name)] } ?: default
        val hash = preferences.modelHash(modelName)
        val priority = hash?.let { preferences.savedReport(it)?.priority }
        val mode = if (hash != null && priority != null) preferences[modeKey(hash)] else null
        val common = defaults.copy(
            temperature = floatValue("temperature", defaults.temperature),
            topP = floatValue("topP", defaults.topP),
            topK = intValue("topK", defaults.topK),
            repeatPenalty = floatValue("repeatPenalty", defaults.repeatPenalty),
            gpuLayers = intValue("gpuLayers", defaults.gpuLayers),
            computeMode = ComputeMode.entries.firstOrNull { it.name == mode } ?: readComputeMode(preferences),
            preferredGpu = priority?.takeUnless { it == InferenceBackend.CPU },
            cpuThreadsAuto = preferences[booleanPreferencesKey(prefix + "cpuThreadsAuto")] ?: defaults.cpuThreadsAuto,
            cpuThreads = preferences[intPreferencesKey(prefix + "cpuThreads")] ?: defaults.cpuThreads,
            trainedContextLength = readModelContextLength(modelName),
        )
        if (profile == ModelProfile.CALENDAR) {
            // Calendar always allocates for the request with its fixed batch, including on upgrade.
            val limit = readModelMemoryLimit(modelName, common.copy(batchSizeAuto = false))
            return common.copy(deviceContextLimit = limit).normalizedForAutomaticSettings()
        }
        val automatic = preferences[booleanPreferencesKey(prefix + "automaticMemory")] ?: true
        val storedContext = preferences[intPreferencesKey(prefix + "contextSize")]
        // Older manual records can already contain a chosen size without the configured flag.
        val configured = preferences[booleanPreferencesKey(prefix + "manualMemoryConfigured")] == true ||
            (!automatic && storedContext != null)
        val params = common.copy(
            contextSize = storedContext ?: defaults.contextSize,
            maxTokens = intValue("maxTokens", defaults.maxTokens),
            automaticMemory = automatic,
            manualMemoryConfigured = configured,
            otherRatioContextSize = preferences[intPreferencesKey(prefix + "otherRatioContextSize")],
            batchSizeAuto = automatic && (preferences[booleanPreferencesKey(prefix + "batchSizeAuto")] ?: defaults.batchSizeAuto),
            batchSize = intValue("batchSize", defaults.batchSize),
            contextResponseRatio = ContextResponseRatio.fromStored(intValue("contextResponseRatio", defaults.contextResponseRatio.divisor)),
        )
        val resolved = if (!params.automaticMemory && !params.manualMemoryConfigured)
            params.withAutomaticMemory(false) else params
        return resolved
            .copy(deviceContextLimit = readModelMemoryLimit(modelName, resolved)).normalizedForAutomaticSettings()
    }

    override suspend fun updateParamsForModel(modelName: String, profile: ModelProfile, params: GenerationParams) {
        val normalized = params.copy(
            trainedContextLength = readModelContextLength(modelName),
            deviceContextLimit = readModelMemoryLimit(modelName, params),
        ).normalizedForAutomaticSettings()
        val prefix = modelParamsPrefix(modelName, profile)
        dataStore.edit { preferences ->
            if (preferences[computeModeKey] == null) {
                preferences[computeModeKey] = readComputeMode(preferences).name
            }
            if (profile == ModelProfile.CHAT) {
                // A transient RAM block must not overwrite the last usable automatic context.
                val context = if (normalized.automaticMemory && !normalized.manualMemoryConfigured &&
                    normalized.deviceContextLimit?.canLoad == false) {
                    ModelContextLimits(normalized.trainedContextLength, contextMultiple = normalized.contextResponseRatio.divisor)
                        .normalize(preferences[intPreferencesKey(prefix + "contextSize")] ?: profile.defaults.contextSize)
                } else normalized.contextSize
                preferences[intPreferencesKey(prefix + "contextSize")] = context
                preferences[intPreferencesKey(prefix + "maxTokens")] = normalized.contextResponseRatio.maximumFor(context)
                preferences[intPreferencesKey(prefix + "contextResponseRatio")] = normalized.contextResponseRatio.divisor
                val otherContextKey = intPreferencesKey(prefix + "otherRatioContextSize")
                val otherContext = normalized.otherRatioContextSize
                if (otherContext == null) preferences.remove(otherContextKey)
                else preferences[otherContextKey] = otherContext
                preferences[booleanPreferencesKey(prefix + "automaticMemory")] = normalized.automaticMemory
                preferences[booleanPreferencesKey(prefix + "manualMemoryConfigured")] = normalized.manualMemoryConfigured
                preferences[booleanPreferencesKey(prefix + "batchSizeAuto")] = normalized.batchSizeAuto
                preferences[intPreferencesKey(prefix + "batchSize")] = normalized.batchSize
            }
            preferences[floatPreferencesKey(prefix + "temperature")] = normalized.temperature
            preferences[floatPreferencesKey(prefix + "topP")] = normalized.topP
            preferences[intPreferencesKey(prefix + "topK")] = normalized.topK
            preferences[floatPreferencesKey(prefix + "repeatPenalty")] = normalized.repeatPenalty
            preferences[intPreferencesKey(prefix + "gpuLayers")] = normalized.gpuLayers
            preferences[booleanPreferencesKey(prefix + "cpuThreadsAuto")] = normalized.cpuThreadsAuto
            preferences[intPreferencesKey(prefix + "cpuThreads")] = normalized.cpuThreads
        }
    }

    override suspend fun setShowDeleteMessageConfirmation(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[showDeleteMessageConfirmationKey] = show
        }
    }

    override suspend fun setShowClearChatConfirmation(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[showClearChatConfirmationKey] = show
        }
    }

    override suspend fun setSmoothResponseEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[smoothResponseEnabledKey] = enabled
        }
    }

    override suspend fun setCalendarModelReplyEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[calendarModelReplyEnabledKey] = enabled
        }
    }

    override suspend fun setSystemPromptEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[systemPromptEnabledKey] = enabled
            preferences[appDestinationKey] = AppDestination.CHAT.name
        }
    }

    override suspend fun setDialogueModeEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[dialogueModeEnabledKey] = enabled
        }
    }

    override suspend fun setAutoPlaybackEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[autoPlaybackEnabledKey] = enabled
        }
    }

    override suspend fun setSpeechRate(rate: Float) {
        dataStore.edit { preferences ->
            preferences[speechRateKey] = SpeechRate.normalize(rate)
        }
    }

    override suspend fun setChatScrollPosition(position: ChatScrollPosition) {
        dataStore.edit { preferences ->
            position.anchorMessageId?.let { id ->
                preferences[chatScrollAnchorMessageIdKey] = id
            } ?: preferences.remove(chatScrollAnchorMessageIdKey)
            preferences[chatScrollOffsetKey] = position.offset.coerceAtLeast(0)
        }
    }

    override suspend fun setFloatingControlPositions(positions: FloatingControlPositions) {
        dataStore.edit { preferences ->
            preferences[speechCardXdpKey] = positions.speechCardXdp
            preferences[speechCardYdpKey] = positions.speechCardYdp
            preferences[calendarButtonXdpKey] = positions.calendarButtonXdp
            preferences[calendarButtonYdpKey] = positions.calendarButtonYdp
            preferences[floatingControlsRelativeToHeaderKey] = positions.isRelativeToHeader
        }
    }

    override suspend fun setFirstRunCompleted() {
        dataStore.edit { preferences ->
            preferences[isFirstRunKey] = false
        }
    }

    private val PerformanceBenchmark.fingerprint get() = "$fileSize:$fileModified:$modelSha256"

    private suspend fun modelIdentity(name: String, cached: String?, importedHash: String? = null) =
        withContext(Dispatchers.IO) {
            val file = modelsDirectory()?.let { GgufMetadataReader.resolveInDirectory(it, name) }
                ?.takeIf { it.isFile && it.length() > 0 } ?: return@withContext null
            val size = file.length()
            val modified = file.lastModified()
            val hash = importedHash ?: cached?.takeIf { it.startsWith("$size:$modified:") }
                ?.substringAfterLast(':') ?: ModelFingerprint().read(file)
            check(file.length() == size && file.lastModified() == modified) { "Файл модели изменился" }
            ModelFingerprint.remember(ModelFileStamp(file.path, size, modified), hash)
            PerformanceBenchmark(name, size, modified, modelSha256 = hash)
        }

    override suspend fun openPerformanceBenchmark(): PerformanceBenchmark? {
        val snapshot = dataStore.data.first()
        val name = snapshot[selectedModelKey].orEmpty()
        // Reading a large legacy GGUF must never hold a DataStore write transaction.
        val model = if (name.isBlank()) null else modelIdentity(name, snapshot[fingerprintKey(name)])
        var result: PerformanceBenchmark? = null
        dataStore.edit { preferences ->
            if (preferences[selectedModelKey].orEmpty() != name) return@edit
            if (preferences[isFirstRunKey] != false) {
                if (!hadChatDatabaseAtStartup && preferences[benchmarkKey] == null) {
                    preferences[benchmarkKey] = PerformanceBenchmark().toStorage()
                }
                preferences[isFirstRunKey] = false
            }
            if (model == null) {
                if (name.isNotBlank()) preferences.remove(fingerprintKey(name))
                if (preferences[benchmarkKey] != null) result = PerformanceBenchmark()
                return@edit
            }

            val hash = model.modelSha256
            preferences[fingerprintKey(name)] = model.fingerprint
            val report = preferences.savedReport(hash)
            if (report != null) {
                result = report.copy(modelName = name, fileSize = model.fileSize, fileModified = model.fileModified)
                return@edit
            }

            // A legacy report has no digest. Only migrate it for the exact recorded file stamp.
            val old = preferences[benchmarkKey]?.let(::readPerformanceBenchmark)
                ?.takeIf { it.modelName == name && it.fileSize == model.fileSize && it.fileModified == model.fileModified }
            val winner = old?.winner
            result = old?.copy(modelSha256 = hash, priority = winner) ?: model
            if (winner != null) {
                val explicitMode = computeModeKey in preferences || preferences.asMap().keys.any {
                    it.name.startsWith("model_params/") && it.name.endsWith("/computeMode")
                }
                val mode = if (explicitMode) readComputeMode(preferences) else winner.benchmarkMode()
                preferences[reportKey(hash)] = checkNotNull(result).toStorage()
                preferences[modeKey(hash)] = mode.name
                preferences.remove(benchmarkKey)
            }
        }
        return result
    }

    override suspend fun hasStartedModel(modelSha256: String): Boolean {
        if (modelSha256.isBlank()) return false
        val preferences = dataStore.data.first()
        // Existing installations could confirm a benchmark only after a successful startup.
        return preferences[startedKey(modelSha256)] == true || preferences.savedReport(modelSha256) != null
    }

    override suspend fun markModelStarted(modelSha256: String) {
        require(modelSha256.isNotBlank())
        dataStore.edit { it[startedKey(modelSha256)] = true }
    }

    override suspend fun confirmPerformanceBenchmark(report: PerformanceBenchmark) {
        val priority = requireNotNull(report.priority)
        require(report.measurements.any { it.backend == priority } && report.modelSha256.isNotBlank())
        val current = modelIdentity(report.modelName, report.fingerprint)
        check(current?.fingerprint == report.fingerprint) { "Файл модели изменился" }
        dataStore.edit { preferences ->
            check(preferences[selectedModelKey] == report.modelName &&
                preferences[fingerprintKey(report.modelName)] == report.fingerprint) { "Выбранная модель изменилась" }
            preferences[reportKey(report.modelSha256)] = report.toStorage()
            preferences[modeKey(report.modelSha256)] = priority.benchmarkMode().name
            val old = preferences[benchmarkKey]?.let(::readPerformanceBenchmark)
            if (old?.modelName.isNullOrBlank() || old?.modelName == report.modelName) preferences.remove(benchmarkKey)
        }
    }

    override suspend fun setCalendarViewState(state: CalendarViewState) {
        dataStore.edit { preferences ->
            state.visibleMonth?.let { preferences[calendarVisibleMonthKey] = it.toString() }
            state.selectedDate?.let { preferences[calendarSelectedDateKey] = it.toString() }
        }
    }

    override val voiceIdEnabled: StateFlow<Boolean> = MutableStateFlow(false)

    override suspend fun setVoiceIdEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            val oldEnabled = preferences[voiceIdEnabledKey] ?: false
            preferences[voiceIdEnabledKey] = false
            if (oldEnabled) invalidateAudioPolicy(preferences)
        }
    }

    override val voiceIdNeedsEnrollment: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[voiceIdNeedsEnrollmentKey] ?: false }
        .stateIn(scope, SharingStarted.Eagerly, false)

    override suspend fun setVoiceIdNeedsEnrollment(needsEnrollment: Boolean) {
        dataStore.edit { if (needsEnrollment) invalidateProfile(it) else it[voiceIdNeedsEnrollmentKey] = false }
    }

    override val customWakeWord: StateFlow<String> = dataStore.data
        .map { preferences -> preferences[customWakeWordKey] ?: "Ассистент" }
        .stateIn(scope, SharingStarted.Eagerly, "Ассистент")

    override suspend fun setCustomWakeWord(word: String) {
        val normalized = normalizeActivationName(word)
        dataStore.edit { preferences ->
            val oldWord = preferences[customWakeWordKey] ?: "Ассистент"
            if (oldWord != normalized) {
                preferences[customWakeWordKey] = normalized
                invalidateAudioPolicy(preferences)
            }
            if (isNameActivation(preferences)) preferences[assistantDisplayNameKey] = normalized
        }
    }

    private fun isNameActivation(preferences: Preferences): Boolean =
        preferences[wakeWordEnabledKey] == true &&
            com.example.aiassistent1.domain.model.WakeWordEngine.fromStored(preferences[wakeWordEngineKey]) !=
            com.example.aiassistent1.domain.model.WakeWordEngine.METRIC_KWS

    private fun displayName(preferences: Preferences): String = if (isNameActivation(preferences)) {
        // Preserve the actual call name on upgrade when the old header and call fields differed.
        preferences[customWakeWordKey] ?: "Ассистент"
    } else preferences[assistantDisplayNameKey] ?: AssistantDisplayName.DEFAULT

    private fun normalizeActivationName(value: String): String {
        val name = value.trim().replace(Regex("\\s+"), " ")
        require(name.length in 2..40 && name.any { it.isLetter() } &&
            name.all { it.isLetter() || it == ' ' || it == '-' }) {
            "Для вызова укажите имя: от 2 до 40 букв, пробелов или дефисов"
        }
        return name
    }

    override val assistantDisplayName = dataStore.data
        .map(::displayName)
        .distinctUntilChanged()

    override suspend fun setAssistantDisplayName(name: String) {
        val normalized = AssistantDisplayName.normalize(name)
        dataStore.edit { preferences ->
            if (isNameActivation(preferences)) {
                val activationName = normalizeActivationName(name)
                if (activationName != (preferences[customWakeWordKey] ?: "Ассистент")) {
                    preferences[customWakeWordKey] = activationName
                    invalidateAudioPolicy(preferences)
                }
            }
            // Direct input and v3 only rename the header; their audio policy/profile stays intact.
            preferences[assistantDisplayNameKey] = normalized
        }
    }

    override val autoSummaryEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[autoSummaryEnabledKey] ?: false }
        .stateIn(scope, SharingStarted.Eagerly, false)

    override suspend fun setAutoSummaryEnabled(enabled: Boolean) {
        dataStore.edit { it[autoSummaryEnabledKey] = enabled }
    }

    override val conferenceModeEffectsEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[conferenceModeEffectsEnabledKey] ?: false }
        .stateIn(scope, SharingStarted.Eagerly, false)

    override suspend fun setConferenceModeEffectsEnabled(enabled: Boolean) {
        dataStore.edit { it[conferenceModeEffectsEnabledKey] = enabled }
    }

    override val activationSoundUri: StateFlow<String?> = dataStore.data
        .map { preferences -> preferences[activationSoundUriKey] }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override suspend fun setActivationSoundUri(uri: String?) {
        dataStore.edit { preferences ->
            if (uri == null) preferences.remove(activationSoundUriKey)
            else preferences[activationSoundUriKey] = uri
        }
    }

    override val hapticFeedbackEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[hapticFeedbackEnabledKey] ?: true }
        .stateIn(scope, SharingStarted.Eagerly, true)

    override suspend fun setMessageSentSoundEnabled(enabled: Boolean) {
        dataStore.edit { it[messageSentSoundEnabledKey] = enabled }
    }

    override suspend fun setActivationTimeoutSoundEnabled(enabled: Boolean) {
        dataStore.edit { it[activationTimeoutSoundEnabledKey] = enabled }
    }

    override suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        dataStore.edit { it[hapticFeedbackEnabledKey] = enabled }
    }
}
