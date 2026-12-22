package com.example.aiassistent1.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.BackendMeasurement
import com.example.aiassistent1.domain.model.BenchmarkPhase
import com.example.aiassistent1.domain.model.InferenceBackend
import com.example.aiassistent1.domain.model.PerformanceBenchmark
import com.example.aiassistent1.domain.model.CpuThreadSettings
import com.example.aiassistent1.domain.model.DeviceContextLimit
import com.example.aiassistent1.domain.model.MemoryLimitStatus
import com.example.aiassistent1.domain.model.ModelProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreSettingsRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test fun startupHistoryFollowsTheModelContentsWithoutRequiringABenchmark() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = TestPreferencesDataStore()
        fun settings() = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
        val repo = settings()
        val file = File(dir, "first.gguf").apply { writeText("first") }
        repo.setSelectedModel(file.name)
        val hash = requireNotNull(repo.openPerformanceBenchmark()).modelSha256
        assertFalse(repo.hasStartedModel(hash))
        repo.markModelStarted(hash)
        val reopened = settings()
        val copy = file.copyTo(File(dir, "renamed.gguf"))
        reopened.setSelectedModel(copy.name)
        val report = requireNotNull(reopened.openPerformanceBenchmark())
        assertNull(report.priority)
        assertTrue(reopened.hasStartedModel(report.modelSha256))
        copy.writeText("replacement")
        assertFalse(reopened.hasStartedModel(requireNotNull(reopened.openPerformanceBenchmark()).modelSha256))
    }

    @Test fun `only Done commits the priority and manual mode follows its own model across restarts`() = runTest {
        val existing = DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope, hadChatDatabaseAtStartup = true)
        assertNull(existing.openPerformanceBenchmark())
        val dir = temporaryFolder.newFolder()
        val store = TestPreferencesDataStore()
        val repo = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
        assertEquals(PerformanceBenchmark(), repo.openPerformanceBenchmark())
        val a = File(dir, "first.gguf").apply { writeText("abc") }
        val b = File(dir, "second.gguf").apply { writeText("def") }
        repo.setSelectedModel(a.name)
        val first = requireNotNull(repo.openPerformanceBenchmark()).withCandidates(InferenceBackend.entries)
            .withMeasurement(BackendMeasurement(InferenceBackend.CPU, BenchmarkPhase.ANSWERED, 60, 100, "Hi"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", first.modelSha256)
        assertNull(repo.openPerformanceBenchmark()?.priority)
        assertEquals(ComputeMode.AUTO, repo.getParamsForModel(a.name, ModelProfile.CHAT).first().computeMode)
        repo.confirmPerformanceBenchmark(first.copy(priority = InferenceBackend.CPU))
        assertTrue(repo.hasStartedModel(first.modelSha256))
        repo.setSelectedModel(b.name)
        val second = requireNotNull(repo.openPerformanceBenchmark()).withCandidates(InferenceBackend.entries)
        assertNull(second.priority)
        assertFalse(second.modelSha256 == first.modelSha256)
        assertEquals(ComputeMode.AUTO, repo.getParamsForModel(b.name, ModelProfile.CALENDAR).first().computeMode)
        assertFalse(runCatching { repo.confirmPerformanceBenchmark(first.copy(priority = InferenceBackend.OPENCL)) }.isSuccess)
        repo.confirmPerformanceBenchmark(second.copy(priority = InferenceBackend.OPENCL))
        for (profile in ModelProfile.entries) {
            assertEquals(ComputeMode.CPU, repo.getParamsForModel(a.name, profile).first().computeMode)
            val params = repo.getParamsForModel(b.name, profile).first()
            assertEquals(ComputeMode.AUTO, params.computeMode)
            assertEquals(InferenceBackend.OPENCL, params.preferredGpu)
        }
        repo.setComputeMode(ComputeMode.CPU)
        val reopened = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
        assertEquals(InferenceBackend.OPENCL, reopened.openPerformanceBenchmark()?.priority)
        assertEquals(ComputeMode.CPU, reopened.getParamsForModel(b.name, ModelProfile.CHAT).first().computeMode)
        reopened.setSelectedModel(a.name)
        assertEquals(first.copy(priority = InferenceBackend.CPU), reopened.openPerformanceBenchmark())
        reopened.setComputeMode(ComputeMode.AUTO)
        reopened.setSelectedModel(b.name)
        assertEquals(InferenceBackend.OPENCL, reopened.openPerformanceBenchmark()?.priority)
        assertEquals(ComputeMode.CPU, reopened.getParamsForModel(b.name, ModelProfile.CHAT).first().computeMode)
        assertEquals(ComputeMode.AUTO, reopened.getParamsForModel(a.name, ModelProfile.CHAT).first().computeMode)
        reopened.confirmPerformanceBenchmark(second.copy(priority = InferenceBackend.VULKAN))
        assertEquals(InferenceBackend.VULKAN, reopened.getParamsForModel(b.name, ModelProfile.CHAT).first().preferredGpu)
        assertEquals(ComputeMode.AUTO, reopened.getParamsForModel(b.name, ModelProfile.CHAT).first().computeMode)
    }

    @Test fun `fingerprint follows a renamed file and rejects stale measurements after replacement`() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = TestPreferencesDataStore()
        val repo = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
        val file = File(dir, "a.gguf").apply { writeText("abc") }
        val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        repo.setSelectedModel(file.name, hash)
        val report = requireNotNull(repo.openPerformanceBenchmark()).withCandidates(InferenceBackend.entries)
            .copy(priority = InferenceBackend.OPENCL)
        repo.confirmPerformanceBenchmark(report)
        val other = file.copyTo(File(dir, "renamed.gguf"))
        repo.setSelectedModel(other.name)
        val renamed = requireNotNull(repo.openPerformanceBenchmark())
        assertEquals(other.name, renamed.modelName)
        assertEquals(InferenceBackend.OPENCL, renamed.priority)
        other.writeText("different")
        assertFalse(runCatching { repo.confirmPerformanceBenchmark(renamed) }.isSuccess)
        assertNull(repo.openPerformanceBenchmark()?.priority)
        assertNull(repo.getParamsForModel(other.name, ModelProfile.CHAT).first().preferredGpu)
        other.writeText("abc")
        repo.setSelectedModel(other.name, hash)
        assertEquals(InferenceBackend.OPENCL, repo.openPerformanceBenchmark()?.priority)
    }

    @Test fun `invalid report requires setup and does not apply its previous mode`() = runTest {
        val dir = temporaryFolder.newFolder()
        val file = File(dir, "a.gguf").apply { writeText("abc") }
        val store = TestPreferencesDataStore()
        val repo = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
        repo.setSelectedModel(file.name)
        val report = requireNotNull(repo.openPerformanceBenchmark()).withCandidates(listOf(InferenceBackend.CPU))
        repo.confirmPerformanceBenchmark(report.copy(priority = InferenceBackend.CPU))
        store.edit { it[stringPreferencesKey("model_benchmark/${report.modelSha256}")] = "{" }
        assertNull(repo.openPerformanceBenchmark()?.priority)
        assertEquals(ComputeMode.AUTO, repo.getParamsForModel(file.name, ModelProfile.CHAT).first().computeMode)
    }

    @Test fun `legacy benchmark migrates only for its file and respects previously changed mode`() = runTest {
        val dir = temporaryFolder.newFolder()
        val file = File(dir, "first.gguf").apply { writeText("abc") }
        val other = File(dir, "other.gguf").apply { writeText("xxx") }
        val legacy = """{"model":"first.gguf","size":3,"modified":${file.lastModified()},"CPU":{"phase":"ANSWERED","elapsed":89,"answer":"hi"},"VULKAN":{"phase":"TIMED_OUT"},"OPENCL":{"phase":"UNAVAILABLE"}}"""
        for (manual in listOf(null, ComputeMode.AUTO)) {
            val store = TestPreferencesDataStore()
            val repo = DataStoreSettingsRepository(store, backgroundScope, modelsDirectory = { dir })
            store.edit { it[stringPreferencesKey("first_launch_performance")] = legacy }
            if (manual != null) repo.setComputeMode(manual)
            repo.setSelectedModel(other.name)
            assertNull(repo.openPerformanceBenchmark()?.priority)
            repo.setSelectedModel(file.name)
            assertEquals(InferenceBackend.CPU, repo.openPerformanceBenchmark()?.priority)
            assertEquals(manual ?: ComputeMode.CPU, repo.getParamsForModel(file.name, ModelProfile.CHAT).first().computeMode)
        }
        assertEquals(PerformanceBenchmark(), readPerformanceBenchmark("""{"model":"first.gguf","size":12,"modified":7,"CPU":{"phase":"ANSWERED","elapsed":89}}"""))
    }

    @Test
    fun `old manual profiles reopen as automatic for calendar and remain manual for chat`() = runTest {
        val store = TestPreferencesDataStore()
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        for (profile in ModelProfile.entries) {
            for (configured in listOf(false, true)) {
                val name = "saved-$configured.gguf"
                val prefix = "model_params/${profile.storageKey}/$name/"
                store.edit {
                    it[booleanPreferencesKey(prefix + "automaticMemory")] = false
                    it[booleanPreferencesKey(prefix + "manualMemoryConfigured")] = configured
                    it[booleanPreferencesKey(prefix + "batchSizeAuto")] = false
                    it[intPreferencesKey(prefix + "batchSize")] = 256
                    it[intPreferencesKey(prefix + "contextSize")] = 4096
                    it[intPreferencesKey(prefix + "topK")] = 31
                }
                val saved = repository.getParamsForModel(name, profile).first()
                if (profile == ModelProfile.CALENDAR) {
                    assertEquals(profile.defaults.copy(topK = 31), saved)
                    continue
                }
                assertFalse(saved.automaticMemory)
                assertEquals(256, saved.effectiveBatchSize)
                val roundTrip = saved.withAutomaticMemory(true)
                    .withAutomaticMemory(false, profile.defaults.batchSize)
                repository.updateParamsForModel(name, profile, roundTrip)
                val reopened = DataStoreSettingsRepository(store, backgroundScope)
                assertEquals(256, reopened.getParamsForModel(name, profile).first().effectiveBatchSize)
            }
        }
    }

    @Test
    fun `compute mode is shared by all models and stale profile saves cannot change it`() = runTest {
        val store = TestPreferencesDataStore(preferencesOf(intPreferencesKey("first_gpuLayers") to 0))
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals(ComputeMode.AUTO,
            repository.getParamsForModel("first", ModelProfile.CALENDAR).first().computeMode)
        repository.setComputeMode(ComputeMode.CPU)
        repository.updateParamsForModel("first", ModelProfile.CHAT,
            ModelProfile.CHAT.defaults.copy(temperature = 0.9f, computeMode = ComputeMode.AUTO))
        for (model in listOf("first", "second")) {
            for (profile in ModelProfile.entries) {
                assertEquals(ComputeMode.CPU, repository.getParamsForModel(model, profile).first().computeMode)
            }
        }
        assertEquals(0.9f, repository.getParamsForModel("first", ModelProfile.CHAT).first().temperature)
        repository.setComputeMode(ComputeMode.AUTO)
        repository.updateParamsForModel("first", ModelProfile.CALENDAR,
            ModelProfile.CALENDAR.defaults.copy(computeMode = ComputeMode.CPU))
        assertEquals(ComputeMode.AUTO, repository.getParamsForModel("first", ModelProfile.CALENDAR).first().computeMode)
    }

    @Test
    fun `legacy CPU in any profile becomes shared until an explicit global choice`() = runTest {
        for (legacyProfile in ModelProfile.entries) {
            val store = TestPreferencesDataStore(preferencesOf(
                stringPreferencesKey("model_params/${legacyProfile.storageKey}/old.gguf/computeMode") to "CPU",
                stringPreferencesKey("model_params/chat/new.gguf/computeMode") to "AUTO",
            ))
            val repository = DataStoreSettingsRepository(store, backgroundScope)
            for (profile in ModelProfile.entries) {
                assertEquals(ComputeMode.CPU, repository.getParamsForModel("new.gguf", profile).first().computeMode)
            }
            repository.updateParamsForModel("new.gguf", ModelProfile.CHAT, ModelProfile.CHAT.defaults)
            assertEquals("CPU", store.data.first()[stringPreferencesKey("compute_mode")])
            repository.setComputeMode(ComputeMode.AUTO)
            assertEquals(ComputeMode.AUTO, repository.getParamsForModel("old.gguf", legacyProfile).first().computeMode)
        }
    }

    @Test
    fun `global compute mode survives reopening the preferences file`() = runTest {
        val file = File(temporaryFolder.root, "compute.preferences_pb")
        val writerJob = Job(backgroundScope.coroutineContext[Job])
        val writerStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(backgroundScope.coroutineContext + writerJob), produceFile = { file })
        DataStoreSettingsRepository(writerStore, backgroundScope).setComputeMode(ComputeMode.CPU)
        writerJob.cancelAndJoin()
        val reader = DataStoreSettingsRepository(PreferenceDataStoreFactory.create(
            scope = backgroundScope, produceFile = { file }), backgroundScope)
        for (profile in ModelProfile.entries) {
            assertEquals(ComputeMode.CPU, reader.getParamsForModel("another.gguf", profile).first().computeMode)
        }
    }

    @Test
    fun `global mode change reaches both active profile observers`() = runTest {
        val repository = DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope)
        val observed = ModelProfile.entries.associateWith { mutableListOf<ComputeMode>() }
        for (profile in ModelProfile.entries) {
            backgroundScope.launch {
                repository.getParamsForModel("model.gguf", profile).collect { observed.getValue(profile) += it.computeMode }
            }
        }
        runCurrent()
        repository.setComputeMode(ComputeMode.CPU)
        runCurrent()
        repository.setComputeMode(ComputeMode.AUTO)
        runCurrent()
        observed.values.forEach { assertEquals(listOf(ComputeMode.AUTO, ComputeMode.CPU, ComputeMode.AUTO), it) }
    }

    @Test
    fun `old saved mode is restored when page preference does not yet exist`() = runTest {
        for (isCalendar in listOf(false, true)) {
            val store = TestPreferencesDataStore(preferencesOf(booleanPreferencesKey("system_prompt_enabled") to isCalendar))
            val repository = DataStoreSettingsRepository(store, backgroundScope)

            assertEquals(AppNavigationState(AppDestination.CHAT, isCalendar), repository.navigationState.first())
        }
    }

    @Test
    fun `new installation uses calendar conversation and unknown destination keeps saved mode`() = runTest {
        assertEquals(
            AppNavigationState(AppDestination.CHAT, true),
            DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope).navigationState.first(),
        )
        val store = TestPreferencesDataStore(preferencesOf(
            stringPreferencesKey("last_app_destination") to "UNKNOWN",
            booleanPreferencesKey("system_prompt_enabled") to false,
        ))
        assertEquals(
            AppNavigationState(AppDestination.CHAT, false),
            DataStoreSettingsRepository(store, backgroundScope).navigationState.first(),
        )
    }

    @Test
    fun `opening chat from calendar saves destination and mode in one emission`() = runTest {
        val repository = DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope)
        repository.setAppDestination(AppDestination.CALENDAR)
        val states = mutableListOf<AppNavigationState>()
        backgroundScope.launch { repository.navigationState.collect { states += it } }
        runCurrent()

        repository.setSystemPromptEnabled(false)
        runCurrent()

        assertEquals(listOf(
            AppNavigationState(AppDestination.CALENDAR, true),
            AppNavigationState(AppDestination.CHAT, false),
        ), states)
    }

    @Test
    fun `opening calendar selects calendar commands and returning retains them`() = runTest {
        val repository = DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope)
        for (isCalendar in listOf(false, true)) {
            repository.setSystemPromptEnabled(isCalendar)
            repository.setAppDestination(AppDestination.CALENDAR)
            assertEquals(AppNavigationState(AppDestination.CALENDAR, true), repository.navigationState.first())
            repository.setAppDestination(AppDestination.CHAT)
            assertEquals(AppNavigationState(AppDestination.CHAT, true), repository.navigationState.first())
        }
    }

    @Test
    fun `restores all pages from the reopened actual preferences file`() = runTest {
        for (state in listOf(
            AppNavigationState(AppDestination.CHAT, false),
            AppNavigationState(AppDestination.CHAT, true),
            AppNavigationState(AppDestination.CALENDAR, false),
            AppNavigationState(AppDestination.CALENDAR, true),
        )) {
            val file = File(temporaryFolder.newFolder(), "settings.preferences_pb")
            val writerJob = Job(backgroundScope.coroutineContext[Job])
            val writerScope = CoroutineScope(backgroundScope.coroutineContext + writerJob)
            val writerStore = PreferenceDataStoreFactory.create(scope = writerScope, produceFile = { file })
            // Seed a disk snapshot in one transaction; repository mutations are tested above.
            writerStore.edit { preferences ->
                preferences[booleanPreferencesKey("system_prompt_enabled")] = state.isCalendarMode
                preferences[stringPreferencesKey("last_app_destination")] = state.destination.name
            }
            writerJob.cancelAndJoin()

            val readerStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
            val reader = DataStoreSettingsRepository(readerStore, backgroundScope)
            assertEquals(state.normalized(), reader.navigationState.first())
        }
    }

    @Test
    fun `switching from general chat to calendar stores page and calendar mode atomically`() = runTest {
        val repository = DataStoreSettingsRepository(TestPreferencesDataStore(), backgroundScope)
        repository.setSystemPromptEnabled(false)
        val states = mutableListOf<AppNavigationState>()
        backgroundScope.launch { repository.navigationState.collect { states += it } }
        runCurrent()

        repository.setNavigationState(AppNavigationState(AppDestination.CALENDAR, false))
        runCurrent()
        repository.setNavigationState(AppNavigationState(AppDestination.CHAT, true))
        runCurrent()
        repository.setNavigationState(AppNavigationState(AppDestination.CHAT, false))
        runCurrent()

        assertEquals(listOf(AppNavigationState(AppDestination.CHAT, false),
            AppNavigationState(AppDestination.CALENDAR, true), AppNavigationState(AppDestination.CHAT, true),
            AppNavigationState(AppDestination.CHAT, false)), states)
    }

    @Test
    fun `reading legacy calendar with general flag repairs routing without rewriting preferences`() = runTest {
        val store = TestPreferencesDataStore(preferencesOf(
            stringPreferencesKey("last_app_destination") to AppDestination.CALENDAR.name,
            booleanPreferencesKey("system_prompt_enabled") to false,
        ))
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals("calendar", repository.navigationState.first().chatId)
        assertEquals(false, store.data.first()[booleanPreferencesKey("system_prompt_enabled")])
    }

    @Test
    fun `navigation never changes activation voice identity or interruption preferences`() = runTest {
        val original = preferencesOf(
            booleanPreferencesKey("wake_word_enabled") to true,
            stringPreferencesKey("wake_word_engine") to "METRIC_KWS",
            booleanPreferencesKey("voice_id_enabled") to true,
            booleanPreferencesKey("barge_in_enabled") to true,
        )
        val store = TestPreferencesDataStore(original)
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        val audio = repository.readAudioPreferences()
        for (navigation in listOf(AppNavigationState(AppDestination.CHAT, false),
            AppNavigationState(AppDestination.CALENDAR, true), AppNavigationState(AppDestination.CHAT, true))) {
            repository.setNavigationState(navigation)
            assertEquals(audio, repository.readAudioPreferences())
            for ((key, value) in original.asMap()) assertEquals(value, store.data.first().asMap()[key])
        }
    }
    @Test
    fun `date switches default to month visible and year hidden and save independently`() = runTest {
        val unrelatedKey = booleanPreferencesKey("wake_word_enabled")
        val store = TestPreferencesDataStore(preferencesOf(unrelatedKey to true))
        val writer = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals(false, writer.hideCurrentMonth.value)
        assertEquals(true, writer.hideCurrentYear.value)
        runCurrent()
        assertEquals(false, writer.hideCurrentMonth.value)
        assertEquals(true, writer.hideCurrentYear.value)
        for (hideMonth in listOf(false, true)) {
            for (hideYear in listOf(false, true)) {
                val previousYear = writer.hideCurrentYear.value
                writer.setHideCurrentMonth(hideMonth)
                runCurrent()
                assertEquals(previousYear, writer.hideCurrentYear.value)
                writer.setHideCurrentYear(hideYear)
                runCurrent()
                assertEquals(hideMonth, writer.hideCurrentMonth.value)
                assertEquals(hideYear, writer.hideCurrentYear.value)
                val saved = store.data.first()
                assertEquals(hideMonth, saved[booleanPreferencesKey("hide_current_month")])
                assertEquals(hideYear, saved[booleanPreferencesKey("hide_current_year")])
                assertEquals(true, saved[unrelatedKey])
                assertEquals(null, saved[booleanPreferencesKey("compact_dates_enabled")])
                val reader = DataStoreSettingsRepository(store, backgroundScope)
                runCurrent()
                assertEquals(hideMonth, reader.hideCurrentMonth.value)
                assertEquals(hideYear, reader.hideCurrentYear.value)
            }
        }
    }

    @Test
    fun `saved compact choice is inherited by both switches until each is changed`() = runTest {
        val legacyKey = booleanPreferencesKey("compact_dates_enabled")
        for (enabled in listOf(true, false)) {
            val original = preferencesOf(legacyKey to enabled)
            val store = TestPreferencesDataStore(original)
            val repository = DataStoreSettingsRepository(store, backgroundScope)
            runCurrent()
            assertEquals(enabled, repository.hideCurrentMonth.value)
            assertEquals(enabled, repository.hideCurrentYear.value)
            assertEquals(original, store.data.first())

            repository.setHideCurrentMonth(!enabled)
            runCurrent()
            val reopened = DataStoreSettingsRepository(store, backgroundScope)
            runCurrent()
            assertEquals(!enabled, reopened.hideCurrentMonth.value)
            assertEquals(enabled, reopened.hideCurrentYear.value)
            repository.setHideCurrentYear(!enabled)
            runCurrent()
            assertEquals(!enabled, reopened.hideCurrentMonth.value)
            assertEquals(!enabled, reopened.hideCurrentYear.value)
            assertEquals(enabled, store.data.first()[legacyKey])
        }
    }

    @Test
    fun `changing only year preserves the legacy month choice`() = runTest {
        for (enabled in listOf(true, false)) {
            val store = TestPreferencesDataStore(preferencesOf(booleanPreferencesKey("compact_dates_enabled") to enabled))
            val repository = DataStoreSettingsRepository(store, backgroundScope)
            repository.setHideCurrentYear(!enabled)
            runCurrent()
            assertEquals(enabled, repository.hideCurrentMonth.value)
            assertEquals(!enabled, repository.hideCurrentYear.value)
        }
    }

    @Test
    fun `date switches restore every combination from reopened preferences files`() = runTest {
        for (hideMonth in listOf(false, true)) {
            for (hideYear in listOf(false, true)) {
                val file = File(temporaryFolder.newFolder(), "date-settings.preferences_pb")
                val writerJob = Job(backgroundScope.coroutineContext[Job])
                val writerScope = CoroutineScope(backgroundScope.coroutineContext + writerJob)
                val writerStore = PreferenceDataStoreFactory.create(scope = writerScope, produceFile = { file })
                // New choices take priority over an old saved shared switch.
                writerStore.edit {
                    it[booleanPreferencesKey("compact_dates_enabled")] = true
                    it[booleanPreferencesKey("hide_current_month")] = hideMonth
                    it[booleanPreferencesKey("hide_current_year")] = hideYear
                }
                writerJob.cancelAndJoin()
                val readerStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
                val reader = DataStoreSettingsRepository(readerStore, backgroundScope)
                readerStore.data.first()
                runCurrent()
                assertEquals(hideMonth, reader.hideCurrentMonth.value)
                assertEquals(hideYear, reader.hideCurrentYear.value)
            }
        }
    }

    @Test
    fun `legacy compact choice restores both switches from reopened preferences files`() = runTest {
        for (enabled in listOf(true, false)) {
            val file = File(temporaryFolder.newFolder(), "date-settings.preferences_pb")
            val writerJob = Job(backgroundScope.coroutineContext[Job])
            val writerScope = CoroutineScope(backgroundScope.coroutineContext + writerJob)
            val writerStore = PreferenceDataStoreFactory.create(scope = writerScope, produceFile = { file })
            // Single disk transaction, as in the navigation persistence test above.
            writerStore.edit { it[booleanPreferencesKey("compact_dates_enabled")] = enabled }
            writerJob.cancelAndJoin()
            val readerStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
            val reader = DataStoreSettingsRepository(readerStore, backgroundScope)
            readerStore.data.first()
            runCurrent()
            assertEquals(enabled, reader.hideCurrentMonth.value)
            assertEquals(enabled, reader.hideCurrentYear.value)
        }
    }

    @Test
    fun `new profiles have independent defaults and only calendar inherits legacy settings`() = runTest {
        val legacy = ModelProfile.CALENDAR.defaults.copy(contextSize = 1952, maxTokens = 64, temperature = 0.55f,
            topP = 0.72f, topK = 32, repeatPenalty = 1.3f, gpuLayers = 2)
        val store = TestPreferencesDataStore(preferencesOf(
            intPreferencesKey("legacy_contextSize") to legacy.contextSize,
            intPreferencesKey("legacy_maxTokens") to legacy.maxTokens,
            floatPreferencesKey("legacy_temperature") to legacy.temperature,
            floatPreferencesKey("legacy_topP") to legacy.topP,
            intPreferencesKey("legacy_topK") to legacy.topK,
            floatPreferencesKey("legacy_repeatPenalty") to legacy.repeatPenalty,
            intPreferencesKey("legacy_gpuLayers") to legacy.gpuLayers,
        ))
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        for (profile in ModelProfile.entries) {
            assertEquals(profile.defaults, repository.getParamsForModel("new", profile).first())
        }
        assertEquals(legacy.copy(contextSize = ModelProfile.CALENDAR.defaults.contextSize, maxTokens = ModelProfile.CALENDAR.defaults.maxTokens),
            repository.getParamsForModel("legacy", ModelProfile.CALENDAR).first())
        assertEquals(ModelProfile.CHAT.defaults, repository.getParamsForModel("legacy", ModelProfile.CHAT).first())

        val changed = ModelProfile.CALENDAR.defaults.copy(topK = 42)
        repository.updateParamsForModel("legacy", ModelProfile.CALENDAR, changed)
        val reopened = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals(changed, reopened.getParamsForModel("legacy", ModelProfile.CALENDAR).first())
        assertEquals(ModelProfile.CHAT.defaults, reopened.getParamsForModel("legacy", ModelProfile.CHAT).first())
        // Reading and saving the calendar profile does not rewrite the legacy snapshot.
        assertEquals(1952, store.data.first()[intPreferencesKey("legacy_contextSize")])
        assertEquals(0.55f, store.data.first()[floatPreferencesKey("legacy_temperature")])
    }

    @Test
    fun `one atomic profile update keeps the other profile and other models unchanged`() = runTest {
        val store = TestPreferencesDataStore()
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        val calendarObserved = mutableListOf<GenerationParams>()
        val chatObserved = mutableListOf<GenerationParams>()
        backgroundScope.launch {
            repository.getParamsForModel("first", ModelProfile.CALENDAR).collect { calendarObserved += it }
        }
        backgroundScope.launch {
            repository.getParamsForModel("first", ModelProfile.CHAT).collect { chatObserved += it }
        }
        runCurrent()
        val requested = GenerationParams(contextSize = 4096, maxTokens = 64, temperature = 0.8f,
            topP = 0.75f, topK = 32, repeatPenalty = 1.3f, gpuLayers = 2)
        val expected = ModelProfile.CALENDAR.defaults.copy(temperature = 0.8f, topP = 0.75f, topK = 32,
            repeatPenalty = 1.3f, gpuLayers = 2)
        repository.updateParamsForModel("first", ModelProfile.CALENDAR, requested)
        runCurrent()
        assertEquals(listOf(ModelProfile.CALENDAR.defaults, expected), calendarObserved)
        assertEquals(listOf(ModelProfile.CHAT.defaults), chatObserved)

        val chat = ModelProfile.CHAT.defaults.withMaxTokens(3072).copy(topK = 40)
        repository.updateParamsForModel("first", ModelProfile.CHAT, chat)
        runCurrent()
        assertEquals(listOf(ModelProfile.CALENDAR.defaults, expected), calendarObserved)
        assertEquals(listOf(ModelProfile.CHAT.defaults, chat), chatObserved)
        for (profile in ModelProfile.entries) {
            assertEquals(profile.defaults, repository.getParamsForModel("second", profile).first())
        }
        val saved = store.data.first()
        assertNull(saved[intPreferencesKey("model_params/calendar/first/contextSize")])
        assertNull(saved[intPreferencesKey("model_params/calendar/first/maxTokens")])
        assertEquals(8192, saved[intPreferencesKey("model_params/chat/first/contextSize")])
        assertEquals(2048, saved[intPreferencesKey("model_params/chat/first/maxTokens")])
        assertEquals(40, saved[intPreferencesKey("model_params/chat/first/topK")])
    }

    @Test
    fun `both model profiles survive reopening the real preferences file`() = runTest {
        val file = File(temporaryFolder.newFolder(), "model-settings.preferences_pb")
        val writerJob = Job(backgroundScope.coroutineContext[Job])
        val writerScope = CoroutineScope(backgroundScope.coroutineContext + writerJob)
        val writerStore = PreferenceDataStoreFactory.create(scope = writerScope, produceFile = { file })
        val snapshotStore = TestPreferencesDataStore()
        val writer = DataStoreSettingsRepository(snapshotStore, writerScope)
        val calendar = ModelProfile.CALENDAR.defaults.copy(
            temperature = 0.4f, cpuThreadsAuto = false, cpuThreads = 1,
        )
        val chat = ModelProfile.CHAT.defaults.withMaxTokens(3072).copy(
            topK = 32, temperature = 0.8f, batchSize = 1024, cpuThreads = CpuThreadSettings.availableProcessors,
        )
        writer.updateParamsForModel("assistant.gguf", ModelProfile.CALENDAR, calendar)
        writer.updateParamsForModel("assistant.gguf", ModelProfile.CHAT, chat)
        // Write one complete snapshot: Android's mock SDK uses renameTo on Windows,
        // which cannot replace an existing file. Profile mutations are tested above.
        writerStore.updateData { snapshotStore.data.first() }
        writerJob.cancelAndJoin()

        val readerStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        val reader = DataStoreSettingsRepository(readerStore, backgroundScope)
        assertEquals(calendar, reader.getParamsForModel("assistant.gguf", ModelProfile.CALENDAR).first())
        assertEquals(chat, reader.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first())
    }

    @Test
    fun `model settings wait for storage instead of first emitting temporary defaults`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val saved = ModelProfile.CHAT.defaults.withContextSize(4096).copy(temperature = 0.6f)
        val store = TestPreferencesDataStore(preferencesOf(
            intPreferencesKey("model_params/chat/assistant.gguf/contextSize") to saved.contextSize,
            floatPreferencesKey("model_params/chat/assistant.gguf/temperature") to saved.temperature,
        ), readGate = gate)
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        val firstValue = async { repository.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first() }
        runCurrent()
        assertFalse(firstValue.isCompleted)
        gate.complete(Unit)
        assertEquals(saved, firstValue.await())
    }

    @Test
    fun `calendar ignores obsolete batch preferences and stale manual saves`() = runTest {
        val store = TestPreferencesDataStore(preferencesOf(
            intPreferencesKey("model_params/calendar/assistant.gguf/batchSize") to 200,
            booleanPreferencesKey("model_params/calendar/assistant.gguf/batchSizeAuto") to false,
            intPreferencesKey("model_params/calendar/assistant.gguf/topK") to 0,
        ))
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals(ModelProfile.CALENDAR.defaults.copy(topK = 1),
            repository.getParamsForModel("assistant.gguf", ModelProfile.CALENDAR).first())
        assertEquals(ModelProfile.CHAT.defaults,
            repository.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first())

        val manual = ModelProfile.CALENDAR.defaults.withAutomaticMemory(false).copy(batchSize = 128, topK = 25)
        repository.updateParamsForModel("assistant.gguf", ModelProfile.CALENDAR, manual)
        val auto = ModelProfile.CHAT.defaults.copy(batchSizeAuto = true, batchSize = 1024)
        repository.updateParamsForModel("assistant.gguf", ModelProfile.CHAT, auto)
        assertEquals(ModelProfile.CALENDAR.defaults.copy(topK = 25),
            repository.getParamsForModel("assistant.gguf", ModelProfile.CALENDAR).first())
        assertEquals(auto, repository.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first())
        assertEquals(ModelProfile.CALENDAR.defaults, repository.getParamsForModel("other.gguf", ModelProfile.CALENDAR).first())
        val saved = store.data.first()
        assertEquals(false, saved[booleanPreferencesKey("model_params/calendar/assistant.gguf/batchSizeAuto")])
        assertEquals(200, saved[intPreferencesKey("model_params/calendar/assistant.gguf/batchSize")])
        assertEquals(true, saved[booleanPreferencesKey("model_params/chat/assistant.gguf/batchSizeAuto")])
        assertEquals(1024, saved[intPreferencesKey("model_params/chat/assistant.gguf/batchSize")])
    }

    @Test
    fun `cpu mode and manual value persist atomically per model and profile with device bounds`() = runTest {
        val store = TestPreferencesDataStore(preferencesOf(
            booleanPreferencesKey("model_params/calendar/assistant.gguf/cpuThreadsAuto") to true,
            intPreferencesKey("model_params/calendar/assistant.gguf/cpuThreads") to Int.MAX_VALUE,
        ))
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        assertEquals(ModelProfile.CALENDAR.defaults.copy(cpuThreads = CpuThreadSettings.availableProcessors),
            repository.getParamsForModel("assistant.gguf", ModelProfile.CALENDAR).first())
        assertEquals(ModelProfile.CHAT.defaults, repository.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first())

        val observed = mutableListOf<GenerationParams>()
        backgroundScope.launch {
            repository.getParamsForModel("assistant.gguf", ModelProfile.CALENDAR).collect { observed += it }
        }
        runCurrent()
        val manual = ModelProfile.CALENDAR.defaults.copy(cpuThreadsAuto = false, cpuThreads = Int.MIN_VALUE)
        val expected = manual.copy(cpuThreads = 1)
        repository.updateParamsForModel("assistant.gguf", ModelProfile.CALENDAR, manual)
        runCurrent()
        val auto = ModelProfile.CHAT.defaults.copy(cpuThreadsAuto = true, cpuThreads = 1)
        repository.updateParamsForModel("assistant.gguf", ModelProfile.CHAT, auto)
        runCurrent()
        assertEquals(expected, observed.last())
        assertEquals(1, observed.drop(1).size)
        assertEquals(auto, repository.getParamsForModel("assistant.gguf", ModelProfile.CHAT).first())
        for (profile in ModelProfile.entries) {
            assertEquals(profile.defaults, repository.getParamsForModel("other.gguf", profile).first())
        }
        val saved = store.data.first()
        assertEquals(false, saved[booleanPreferencesKey("model_params/calendar/assistant.gguf/cpuThreadsAuto")])
        assertEquals(1, saved[intPreferencesKey("model_params/calendar/assistant.gguf/cpuThreads")])
        assertEquals(true, saved[booleanPreferencesKey("model_params/chat/assistant.gguf/cpuThreadsAuto")])
        assertEquals(1, saved[intPreferencesKey("model_params/chat/assistant.gguf/cpuThreads")])
    }

    @Test
    fun `manual memory preset and mode persist by exact model name`() = runTest {
        val store = TestPreferencesDataStore()
        val repository = DataStoreSettingsRepository(store, backgroundScope)
        val first = repository.getParamsForModel("first.gguf", ModelProfile.CHAT).first()
        assertEquals(true, first.automaticMemory)
        val manual = first.withAutomaticMemory(false).copy(topK = 35)
        assertEquals(4096, manual.contextSize)
        assertEquals(1024, manual.maxTokens)
        assertEquals(4, manual.contextResponseRatio.divisor)
        repository.updateParamsForModel("first.gguf", ModelProfile.CHAT, manual)
        assertEquals(manual, repository.getParamsForModel("first.gguf", ModelProfile.CHAT).first())
        assertEquals(ModelProfile.CHAT.defaults,
            repository.getParamsForModel("second.gguf", ModelProfile.CHAT).first())
        assertEquals(ModelProfile.CALENDAR.defaults,
            repository.getParamsForModel("first.gguf", ModelProfile.CALENDAR).first())

        repository.updateParamsForModel("first.gguf", ModelProfile.CHAT, manual.withAutomaticMemory(true))
        val restored = repository.getParamsForModel("first.gguf", ModelProfile.CHAT).first()
            .withAutomaticMemory(false)
        assertEquals(manual, restored)
        val saved = store.data.first()
        assertEquals(true, saved[booleanPreferencesKey("model_params/chat/first.gguf/automaticMemory")])
        assertEquals(true, saved[booleanPreferencesKey("model_params/chat/first.gguf/manualMemoryConfigured")])
        assertEquals(1024, saved[intPreferencesKey("model_params/chat/first.gguf/maxTokens")])
    }

    @Test
    fun `temporary RAM block does not replace saved manual context and answer`() = runTest {
        val store = TestPreferencesDataStore()
        val repository = DataStoreSettingsRepository(store, backgroundScope,
            readModelContextLength = { 8192 },
            readModelMemoryLimit = { _, _ -> DeviceContextLimit(0, MemoryLimitStatus.LOW_MEMORY) })
        val manual = ModelProfile.CHAT.defaults.withAutomaticMemory(false).withContextSize(1024)
        repository.updateParamsForModel("blocked.gguf", ModelProfile.CHAT, manual)
        val saved = store.data.first()
        assertEquals(1024, saved[intPreferencesKey("model_params/chat/blocked.gguf/contextSize")])
        assertEquals(256, saved[intPreferencesKey("model_params/chat/blocked.gguf/maxTokens")])
        val restored = repository.getParamsForModel("blocked.gguf", ModelProfile.CHAT).first()
        assertEquals(1024, restored.contextSize)
        assertEquals(256, restored.maxTokens)
    }

    @Test
    fun `new manual presets preserve previously stored sizes and ratios`() = runTest {
        for (divisor in listOf(2, 4)) {
            val prefix = "model_params/chat/existing.gguf/"
            val store = TestPreferencesDataStore(preferencesOf(
                booleanPreferencesKey(prefix + "automaticMemory") to false,
                booleanPreferencesKey(prefix + "manualMemoryConfigured") to true,
                booleanPreferencesKey(prefix + "batchSizeAuto") to false,
                intPreferencesKey(prefix + "contextSize") to 1024,
                intPreferencesKey(prefix + "maxTokens") to 1024 / divisor,
                intPreferencesKey(prefix + "contextResponseRatio") to divisor,
                intPreferencesKey(prefix + "batchSize") to 256,
            ))
            val repository = DataStoreSettingsRepository(store, backgroundScope)
            val restored = repository.getParamsForModel("existing.gguf", ModelProfile.CHAT).first()
            assertEquals(1024, restored.contextSize)
            assertEquals(1024 / divisor, restored.maxTokens)
            assertEquals(divisor, restored.contextResponseRatio.divisor)
            assertEquals(256, restored.batchSize)
            assertEquals(restored, restored.withAutomaticMemory(true).withAutomaticMemory(false))
        }
    }
}
