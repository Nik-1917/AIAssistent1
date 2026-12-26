package com.example.aiassistent1.presentation.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.aiassistent1.di.AppModule
import com.example.aiassistent1.domain.model.AppDestination
import com.example.aiassistent1.domain.model.AppNavigationState
import com.example.aiassistent1.presentation.viewmodel.CalendarViewModel
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ChatViewModel
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@Composable
fun AIAssistantApp(
    chatViewModel: ChatViewModel,
    calendarViewModel: CalendarViewModel,
    modifier: Modifier = Modifier,
    onContentReady: () -> Unit = {},
) {
    val uiState = chatViewModel.uiState.collectAsStateWithLifecycle().value
    val scope = rememberCoroutineScope()
    val voiceNotice = uiState.voiceModeNotice
    LaunchedEffect(voiceNotice?.id) {
        if (voiceNotice != null) {
            delay(INFORMATION_NOTICE_DURATION_MILLIS)
            chatViewModel.clearVoiceModeNotice(voiceNotice.id)
        }
    }
    val navigation = uiState.navigationState
    if (navigation == null) {
        if (uiState.sessionError != null) {
            Surface(modifier = modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("Не удалось загрузить сохранённую страницу и сообщения.")
                    Button(onClick = chatViewModel::observeAppSession) {
                        Text("Повторить")
                    }
                }
            }
            SideEffect(onContentReady)
        }
        return
    }

    ConversationLifecycleEffects(chatViewModel, uiState)
    val context = LocalContext.current
    val timeZoneWatches = remember(context) { AppModule.provideCalendarTimeZoneWatches(context) }
    CalendarTimeZoneProvider(chatViewModel.calendarTimeZones, timeZoneWatches) {
    UserDateTimeProvider(hideCurrentMonth = uiState.hideCurrentMonth, hideCurrentYear = uiState.hideCurrentYear) {
        AnimatedContent(
            targetState = navigation,
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            // Both chat modes share one screen and its effects; keep mode-only switches in place.
            contentKey = { it.destination },
            transitionSpec = {
                if (targetState.animationPageIndex > initialState.animationPageIndex) {
                    (slideInHorizontally(animationSpec = tween(360)) { fullWidth -> fullWidth } + fadeIn())
                        .togetherWith(
                            slideOutHorizontally(animationSpec = tween(300)) { fullWidth -> -fullWidth / 5 } + fadeOut(),
                        )
                } else {
                    (slideInHorizontally(animationSpec = tween(360)) { fullWidth -> -fullWidth } + fadeIn())
                        .togetherWith(
                            slideOutHorizontally(animationSpec = tween(300)) { fullWidth -> fullWidth / 5 } + fadeOut(),
                        )
                }
            },
            label = "ChatCalendarNavigation",
        ) { currentNavigation ->
            when (currentNavigation.destination) {
                AppDestination.CHAT -> ChatScreen(
                    viewModel = chatViewModel,
                    uiState = rememberChatPageState(uiState),
                    onOpenCalendar = chatViewModel::openCalendar,
                    onOpenSavedCalendarEvent = { eventId ->
                        chatViewModel.clearSnackbar()
                        scope.launch {
                            calendarViewModel.focusSavedEvent(eventId)
                                .onSuccess { chatViewModel.openCalendar() }
                                .onFailure(chatViewModel::showCalendarLinkError)
                        }
                    },
                )

                AppDestination.CALENDAR -> CalendarScreen(
                    viewModel = calendarViewModel,
                    onNavigateBack = chatViewModel::returnToConversation,
                    onOpenChat = { chatViewModel.setChatMode(false) },
                    voiceModeNotice = voiceNotice.takeIf { navigation.destination == AppDestination.CALENDAR },
                    conversationError = uiState.error.takeIf { navigation.destination == AppDestination.CALENDAR },
                    onConversationErrorDismiss = chatViewModel::clearError,
                    inputPanel = { CalendarConversationInput(chatViewModel, uiState) },
                )
            }
        }
    }
    }
    if (uiState.savedTextDrafts.showList) {
        SavedTextDraftSheet(
            state = uiState.savedTextDrafts,
            isWorkingDraftBusy = uiState.isVoiceDraftStorageBusy,
            onDismiss = chatViewModel::closeSavedTextDrafts,
            onRetry = chatViewModel::reloadSavedTextDrafts,
            onOpen = chatViewModel::openSavedTextDraft,
            onDelete = chatViewModel::deleteSavedTextDraft,
        )
    }
    val modelFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(chatViewModel::importModel)
    }
    if (uiState.shouldShowPerformanceBenchmark) {
        PerformanceBenchmarkDialog(
            state = uiState, onStart = chatViewModel::startPerformanceBenchmark,
            onSelect = chatViewModel::selectModel, onDelete = chatViewModel::deleteModel,
            onImport = { modelFilePicker.launch("*/*") }, onDone = chatViewModel::confirmPerformanceBenchmark,
            onClose = chatViewModel::closePerformanceBenchmark, onPlay = chatViewModel::testBackend,
            onStop = chatViewModel::stopPerformanceBenchmark, onChoose = chatViewModel::chooseBenchmarkBackend,
            onCheckCompatibility = chatViewModel::checkBenchmarkCompatibility,
        )
    } else if (uiState.modelAvailability != ModelAvailability.Missing && uiState.benchmarkResolved &&
        !uiState.startupDialogDismissedAfterBenchmark
    ) {
        // Keep dismissal state during the file check on resume. The dialog waits for Available.
        ModelStartupDialog(
            state = uiState, onStart = chatViewModel::startModel, onCancelWait = chatViewModel::cancelModelWait,
            onCancelComputeMode = chatViewModel::cancelComputeModeChange,
            execution = chatViewModel.inferenceExecution.collectAsStateWithLifecycle().value,
            onSelect = chatViewModel::selectModel, onDelete = chatViewModel::deleteModel,
            onImport = { modelFilePicker.launch("*/*") },
        )
    }
    SideEffect(onContentReady)
}

@Composable
private fun rememberChatPageState(state: ChatUiState): ChatUiState {
    var lastChatState by remember { mutableStateOf(state, referentialEqualityPolicy()) }
    if (state.navigationState?.destination == AppDestination.CHAT) {
        SideEffect { lastChatState = state }
        return state
    }
    // AnimatedContent is still drawing the chat that the user just left.
    return lastChatState
}

/** Left to right: calendar conversation, calendar, general conversation. */
private val AppNavigationState.animationPageIndex: Int
    get() = when {
        destination == AppDestination.CALENDAR -> 1
        isCalendarMode -> 0
        else -> 2
    }
