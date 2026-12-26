package com.example.aiassistent1.presentation.ui

import android.Manifest
import android.content.pm.PackageManager
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import kotlin.math.abs
import com.example.aiassistent1.domain.model.ChatMessage
import com.example.aiassistent1.domain.model.ScreenOrientation
import com.example.aiassistent1.domain.model.ScreenPreferences
import com.example.aiassistent1.domain.model.ChatScrollPosition
import com.example.aiassistent1.domain.model.ComputeMode
import com.example.aiassistent1.domain.model.GenerationParams
import com.example.aiassistent1.presentation.viewmodel.ModelStartup
import com.example.aiassistent1.domain.model.AutomaticContextPolicy
import com.example.aiassistent1.domain.model.ContextResponseRatio
import com.example.aiassistent1.domain.model.ModelContextLimits
import androidx.compose.material3.FilterChip
import com.example.aiassistent1.domain.model.CpuThreadSettings
import com.example.aiassistent1.domain.model.ModelProfile
import com.example.aiassistent1.domain.model.ModelParameterProfiles
import com.example.aiassistent1.domain.model.FloatingControlPositions
import com.example.aiassistent1.domain.model.MessageRole
import com.example.aiassistent1.domain.model.ModelState
import com.example.aiassistent1.domain.model.SpeechRate
import com.example.aiassistent1.domain.model.StoredModel
import com.example.aiassistent1.presentation.viewmodel.ChatUiState
import com.example.aiassistent1.presentation.viewmodel.ChatViewModel
import com.example.aiassistent1.presentation.viewmodel.CalendarEventDraftUiState
import com.example.aiassistent1.presentation.viewmodel.CalendarEventField
import com.example.aiassistent1.presentation.viewmodel.ModelAvailability
import com.example.aiassistent1.presentation.viewmodel.VoiceDraftState
import com.example.aiassistent1.presentation.playback.SpeechPlaybackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

private val CALENDAR_BUTTON_SIZE = 66.dp
private val FLOATING_CARD_GAP = 5.dp

@Composable
@OptIn(ExperimentalLayoutApi::class, FlowPreview::class)
fun ChatScreen(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    onOpenCalendar: () -> Unit,
    onOpenSavedCalendarEvent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val assistantName by viewModel.assistantDisplayName.collectAsStateWithLifecycle(
        initialValue = com.example.aiassistent1.domain.model.AssistantDisplayName.DEFAULT)
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val lastMessage = uiState.messages.lastOrNull()
    val requestMicrophoneAction = rememberConversationMicrophoneAction(viewModel)
    var pendingCalendarMicrophone by remember { mutableStateOf<Pair<String, CalendarEventField>?>(null) }
    var pendingCalendarMicrophoneConversation by remember {
        mutableStateOf<com.example.aiassistent1.presentation.viewmodel.ConversationVoiceSession.Ticket?>(null)
    }
    var showConferences by rememberSaveable { mutableStateOf(false) }
    val audioActivity by viewModel.audioActivity.collectAsStateWithLifecycle()
    var messageToDelete by remember { mutableStateOf<ChatMessage?>(null) }
    var showClearChatDialog by remember { mutableStateOf(false) }

    var shouldAutoScroll by rememberSaveable { mutableStateOf(false) }
    var hasRestoredChatScrollPosition by remember { mutableStateOf(false) }
    var restoredLastMessageId by remember { mutableStateOf<String?>(null) }
    val latestMessages = rememberUpdatedState(uiState.messages)

    // --- Автоматическое скрытие футера при прокрутке ---
    var isFooterVisible by rememberSaveable { mutableStateOf(true) }
    var previousIndex by remember { mutableIntStateOf(listState.firstVisibleItemIndex) }
    var previousScrollOffset by remember { mutableIntStateOf(listState.firstVisibleItemScrollOffset) }

    LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, listState.canScrollForward) {
        val currentIndex = listState.firstVisibleItemIndex
        val currentOffset = listState.firstVisibleItemScrollOffset

        if (listState.isScrollInProgress) {
            val isMovingTowardsTop = if (currentIndex != previousIndex) {
                currentIndex < previousIndex
            } else {
                currentOffset < previousScrollOffset
            }

            if (isMovingTowardsTop) {
                // Прокрутка вверх — скрываем поле
                isFooterVisible = false
            } else if (listState.canScrollForward) {
                // Прокрутка вниз, но еще не конец — скрываем
                isFooterVisible = false
            }
        }

        // Если достигли самого конца (или чат короткий, или чат пуст), всегда показываем поле
        if ((uiState.messages.isEmpty() || !listState.canScrollForward) && !uiState.isProcessing) {
            isFooterVisible = true
        }

        previousIndex = currentIndex
        previousScrollOffset = currentOffset
    }

    // Показываем футер при появлении клавиатуры или изменении состояния
    val isImeVisible = WindowInsets.isImeVisible
    LaunchedEffect(isImeVisible, uiState.isProcessing, uiState.messages.size, listState.canScrollForward) {
        if (isImeVisible) {
            isFooterVisible = true
        } else if (uiState.isProcessing) {
            isFooterVisible = false
        } else if (uiState.messages.isEmpty() || !listState.canScrollForward) {
            isFooterVisible = true
        }
    }
    // ------------------------------------------------

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            val isAtBottom = !listState.canScrollForward
            if (!isAtBottom) {
                shouldAutoScroll = false
            }
        }
    }

    LaunchedEffect(listState.canScrollForward, hasRestoredChatScrollPosition) {
        if (hasRestoredChatScrollPosition && !listState.canScrollForward) {
            shouldAutoScroll = true
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { viewModel.importModel(it) }
    }
    val requestCalendarMicrophonePermission = rememberConversationMicrophonePermission(viewModel) { granted ->
        val target = pendingCalendarMicrophone
        val conversation = pendingCalendarMicrophoneConversation
        pendingCalendarMicrophone = null
        pendingCalendarMicrophoneConversation = null
        if (granted && target != null && viewModel.isVoiceInteractionCurrent(conversation)) {
            viewModel.startCalendarDraftVoiceInput(target.first, target.second)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    var isSpeechCardCollapsed by rememberSaveable { mutableStateOf(true) }
    var speechCardOffset by remember { mutableStateOf(Offset.Zero) }
    var collapsedSpeechCardX by rememberSaveable { mutableStateOf(0f) }
    var speechCardSize by remember { mutableStateOf(IntSize.Zero) }
    var calendarButtonOffset by remember { mutableStateOf(Offset.Zero) }
    var hasRestoredFloatingControlPositions by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                latestMessages.value.getOrNull(listState.firstVisibleItemIndex)?.let { message ->
                    viewModel.saveChatScrollPosition(
                        ChatScrollPosition(
                            anchorMessageId = message.id,
                            offset = listState.firstVisibleItemScrollOffset,
                        ),
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { message ->
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Закрыть",
                duration = SnackbarDuration.Indefinite,
            )
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.snackbarMessage, uiState.snackbarEventId) {
        if (uiState.snackbarMessage != null) {
            delay(INFORMATION_NOTICE_DURATION_MILLIS)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(
        uiState.isHistoryLoaded,
        uiState.isChatScrollPositionLoaded,
        uiState.chatScrollPosition,
        uiState.messages,
        hasRestoredChatScrollPosition,
    ) {
        if (!uiState.isHistoryLoaded || !uiState.isChatScrollPositionLoaded ||
            hasRestoredChatScrollPosition
        ) {
            return@LaunchedEffect
        }

        val savedPosition = uiState.chatScrollPosition
        val savedIndex = savedPosition.anchorMessageId?.let { messageId ->
            uiState.messages.indexOfFirst { message -> message.id == messageId }
                .takeIf { it >= 0 }
        }
        if (savedIndex != null) {
            shouldAutoScroll = false
            listState.scrollToItem(savedIndex, savedPosition.offset)
        }
        restoredLastMessageId = uiState.messages.lastOrNull()?.id
        hasRestoredChatScrollPosition = true
    }

    LaunchedEffect(listState, hasRestoredChatScrollPosition) {
        if (!hasRestoredChatScrollPosition) return@LaunchedEffect

        snapshotFlow {
            latestMessages.value.getOrNull(listState.firstVisibleItemIndex)?.let { message ->
                ChatScrollPosition(
                    anchorMessageId = message.id,
                    offset = listState.firstVisibleItemScrollOffset,
                )
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .debounce(CHAT_SCROLL_POSITION_SAVE_DEBOUNCE_MILLIS)
            .collect(viewModel::saveChatScrollPosition)
    }

    LaunchedEffect(
        lastMessage?.id,
        hasRestoredChatScrollPosition,
        restoredLastMessageId,
    ) {
        if (!hasRestoredChatScrollPosition) return@LaunchedEffect

        if (lastMessage?.id != null && lastMessage.id != restoredLastMessageId) {
            shouldAutoScroll = true
        }
        if (
            shouldAutoScrollToNewestMessage(
                hasRestoredPosition = hasRestoredChatScrollPosition,
                isAutoScrollEnabled = shouldAutoScroll,
                restoredLastMessageId = restoredLastMessageId,
                lastMessageId = lastMessage?.id,
            )
        ) {
            listState.scrollToItem(uiState.messages.lastIndex, Int.MAX_VALUE)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            ChatTopBar(
                assistantName = assistantName,
                modelState = uiState.modelState,
                isProcessing = uiState.isProcessing,
                isCheckingRequest = uiState.isCheckingRequest,
                hasMessages = uiState.messages.isNotEmpty(),
                modelAvailability = uiState.modelAvailability,
                selectedModel = uiState.selectedModel,
                availableModels = uiState.availableModels,
                onStop = viewModel::stopGeneration,
                onClearChat = {
                    if (uiState.showClearChatConfirmation) {
                        showClearChatDialog = true
                    } else {
                        viewModel.clearChat()
                    }
                },
                onLoadModel = { filePickerLauncher.launch("*/*") },
                onSelectModel = viewModel::selectModel,
                onDeleteModel = viewModel::deleteModel,
                onOpenSettings = viewModel::openModelSettings,
                onOpenConferences = { viewModel.prepareForConference(); showConferences = true },
                audioStatus = audioActivity.takeUnless { it == com.example.aiassistent1.domain.model.AudioSessionState.Idle }?.label,
                isCalendarMode = uiState.isCalendarMode,
                onModeToggle = { viewModel.setChatMode(it) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
        ) {
            val density = LocalDensity.current
            val isWindowFocused = LocalWindowInfo.current.isWindowFocused
            val containerWidthPx = with(density) { maxWidth.roundToPx() }
            val containerHeightPx = with(density) { maxHeight.roundToPx() }
            LaunchedEffect(
                uiState.floatingControlPositions,
                uiState.isFloatingControlPositionsLoaded,
                density.density,
                containerHeightPx,
                hasRestoredFloatingControlPositions,
                isWindowFocused,
            ) {
                if (!uiState.isFloatingControlPositionsLoaded || hasRestoredFloatingControlPositions ||
                    !isWindowFocused || containerHeightPx <= 0
                ) {
                    return@LaunchedEffect
                }
                // A launch behind the lock screen may still have zero system-bar insets.
                // Wait for a focused frame; changing bounds restart this effect before migration.
                withFrameNanos { }
                val positions = anchorFloatingControlsToHeader(
                    uiState.floatingControlPositions, containerHeightPx, density.density,
                )
                speechCardOffset = Offset(positions.speechCardXdp, positions.speechCardYdp) * density.density
                collapsedSpeechCardX = speechCardOffset.x
                calendarButtonOffset = Offset(positions.calendarButtonXdp, positions.calendarButtonYdp) * density.density
                hasRestoredFloatingControlPositions = true
                if (!uiState.floatingControlPositions.isRelativeToHeader) {
                    viewModel.saveFloatingControlPositions(positions)
                }
            }
            val edgeGapPx = with(density) { FLOATING_CARD_GAP.roundToPx() }
            val collapsedCardSizePx = with(density) { CALENDAR_BUTTON_SIZE.roundToPx() }
            val speechCardWidthPx = speechCardSize.width.takeIf { it > 0 } ?: collapsedCardSizePx
            val speechCardHeightPx = speechCardSize.height.takeIf { it > 0 } ?: collapsedCardSizePx
            val minCollapsedSpeechX = -(
                (containerWidthPx - speechCardWidthPx - (edgeGapPx * 2)).coerceAtLeast(0)
            )
            val minSpeechY = edgeGapPx
            val maxSpeechY = (
                containerHeightPx - edgeGapPx - speechCardHeightPx
            ).coerceAtLeast(minSpeechY)
            fun effectiveSpeechCardX(isCollapsed: Boolean): Int =
                if (isCollapsed) {
                    collapsedSpeechCardX.roundToInt().coerceIn(minCollapsedSpeechX, 0)
                } else {
                    0
                }

            val effectiveSpeechX = effectiveSpeechCardX(isSpeechCardCollapsed)
            val effectiveSpeechY = speechCardOffset.y.roundToInt().coerceIn(minSpeechY, maxSpeechY)
            val minCalendarButtonX = -(
                (containerWidthPx - collapsedCardSizePx - edgeGapPx).coerceAtLeast(edgeGapPx)
            )
            val maxCalendarButtonX = -edgeGapPx
            val minCalendarButtonY = edgeGapPx
            val maxCalendarButtonY = (
                containerHeightPx - edgeGapPx - collapsedCardSizePx
            ).coerceAtLeast(minCalendarButtonY)
            val effectiveCalendarButtonX = calendarButtonOffset.x.roundToInt()
                .coerceIn(minCalendarButtonX, maxCalendarButtonX)
            val effectiveCalendarButtonY = calendarButtonOffset.y.roundToInt()
                .coerceIn(minCalendarButtonY, maxCalendarButtonY)

            fun normalizeSpeechCardOffset(offset: Offset): Offset = Offset(
                x = if (isSpeechCardCollapsed) {
                    offset.x.coerceIn(minCollapsedSpeechX.toFloat(), 0f)
                } else {
                    0f
                },
                y = offset.y.coerceIn(minSpeechY.toFloat(), maxSpeechY.toFloat()),
            )

            fun normalizeCalendarButtonOffset(offset: Offset): Offset = Offset(
                x = offset.x.coerceIn(
                    minCalendarButtonX.toFloat(),
                    maxCalendarButtonX.toFloat(),
                ),
                y = offset.y.coerceIn(
                    minCalendarButtonY.toFloat(),
                    maxCalendarButtonY.toFloat(),
                ),
            )

            fun speechCardBounds(offset: Offset): Rect {
                val normalizedOffset = normalizeSpeechCardOffset(offset)
                val left = containerWidthPx - edgeGapPx - speechCardWidthPx + normalizedOffset.x
                val top = normalizedOffset.y
                return Rect(
                    left = left,
                    top = top,
                    right = left + speechCardWidthPx,
                    bottom = top + speechCardHeightPx,
                )
            }

            fun calendarButtonBounds(offset: Offset): Rect {
                val normalizedOffset = normalizeCalendarButtonOffset(offset)
                val left = containerWidthPx - collapsedCardSizePx + normalizedOffset.x
                val top = normalizedOffset.y
                return Rect(
                    left = left,
                    top = top,
                    right = left + collapsedCardSizePx,
                    bottom = top + collapsedCardSizePx,
                )
            }

            fun violatesFloatingCardGap(first: Rect, second: Rect): Boolean =
                first.left < second.right + edgeGapPx &&
                    first.right > second.left - edgeGapPx &&
                    first.top < second.bottom + edgeGapPx &&
                    first.bottom > second.top - edgeGapPx

            fun isSpeechCardOffsetAllowed(offset: Offset): Boolean =
                !violatesFloatingCardGap(
                    speechCardBounds(offset),
                    calendarButtonBounds(calendarButtonOffset),
                )

            fun isCalendarButtonOffsetAllowed(offset: Offset): Boolean =
                !violatesFloatingCardGap(
                    calendarButtonBounds(offset),
                    speechCardBounds(speechCardOffset),
                )

            fun constrainSpeechCardOffset(proposedOffset: Offset): Offset {
                val normalizedCurrent = normalizeSpeechCardOffset(speechCardOffset)
                val normalizedProposed = normalizeSpeechCardOffset(proposedOffset)
                if (isSpeechCardOffsetAllowed(normalizedProposed)) return normalizedProposed

                val horizontalCandidate = normalizeSpeechCardOffset(
                    Offset(normalizedProposed.x, normalizedCurrent.y),
                )
                val verticalCandidate = normalizeSpeechCardOffset(
                    Offset(normalizedCurrent.x, normalizedProposed.y),
                )
                val canMoveHorizontally = isSpeechCardOffsetAllowed(horizontalCandidate)
                val canMoveVertically = isSpeechCardOffsetAllowed(verticalCandidate)
                return when {
                    canMoveHorizontally && canMoveVertically -> {
                        if (abs(normalizedProposed.x - normalizedCurrent.x) >=
                            abs(normalizedProposed.y - normalizedCurrent.y)
                        ) {
                            horizontalCandidate
                        } else {
                            verticalCandidate
                        }
                    }
                    canMoveHorizontally -> horizontalCandidate
                    canMoveVertically -> verticalCandidate
                    else -> normalizedCurrent
                }
            }

            fun constrainCalendarButtonOffset(proposedOffset: Offset): Offset {
                val normalizedCurrent = normalizeCalendarButtonOffset(calendarButtonOffset)
                val normalizedProposed = normalizeCalendarButtonOffset(proposedOffset)
                if (isCalendarButtonOffsetAllowed(normalizedProposed)) return normalizedProposed

                val horizontalCandidate = normalizeCalendarButtonOffset(
                    Offset(normalizedProposed.x, normalizedCurrent.y),
                )
                val verticalCandidate = normalizeCalendarButtonOffset(
                    Offset(normalizedCurrent.x, normalizedProposed.y),
                )
                val canMoveHorizontally = isCalendarButtonOffsetAllowed(horizontalCandidate)
                val canMoveVertically = isCalendarButtonOffsetAllowed(verticalCandidate)
                return when {
                    canMoveHorizontally && canMoveVertically -> {
                        if (abs(normalizedProposed.x - normalizedCurrent.x) >=
                            abs(normalizedProposed.y - normalizedCurrent.y)
                        ) {
                            horizontalCandidate
                        } else {
                            verticalCandidate
                        }
                    }
                    canMoveHorizontally -> horizontalCandidate
                    canMoveVertically -> verticalCandidate
                    else -> normalizedCurrent
                }
            }

            val persistFloatingControlPositions = { savedSpeechOffset: Offset, savedCalendarOffset: Offset ->
                viewModel.saveFloatingControlPositions(
                    FloatingControlPositions(
                        speechCardXdp = with(density) { collapsedSpeechCardX.toDp().value },
                        speechCardYdp = with(density) { savedSpeechOffset.y.toDp().value },
                        calendarButtonXdp = with(density) { savedCalendarOffset.x.toDp().value },
                        calendarButtonYdp = with(density) { savedCalendarOffset.y.toDp().value },
                    )
                )
            }

            val saveFloatingControlPositions = {
                val savedSpeechOffset = constrainSpeechCardOffset(speechCardOffset)
                val savedCalendarOffset = constrainCalendarButtonOffset(calendarButtonOffset)
                speechCardOffset = savedSpeechOffset
                calendarButtonOffset = savedCalendarOffset
                persistFloatingControlPositions(savedSpeechOffset, savedCalendarOffset)
            }

            fun pushCalendarButton(dragAmount: Offset) {
                calendarButtonOffset = constrainCalendarButtonOffset(
                    Offset(
                        x = calendarButtonOffset.x + dragAmount.x,
                        y = calendarButtonOffset.y + dragAmount.y,
                    ),
                )
            }

            fun pushSpeechCard(dragAmount: Offset) {
                speechCardOffset = constrainSpeechCardOffset(
                    Offset(
                        x = speechCardOffset.x + dragAmount.x,
                        y = speechCardOffset.y + dragAmount.y,
                    ),
                )
                collapsedSpeechCardX = speechCardOffset.x
            }

            fun speechCardModifier(visualIsCollapsed: Boolean): Modifier {
                val isCurrentPresentation = visualIsCollapsed == isSpeechCardCollapsed
                return Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(if (isCurrentPresentation) 1f else 0f)
                    .offset {
                        IntOffset(
                            effectiveSpeechCardX(visualIsCollapsed),
                            effectiveSpeechY,
                        )
                    }
                    .then(
                        if (isCurrentPresentation) {
                            Modifier.pointerInput(
                                visualIsCollapsed,
                                minCollapsedSpeechX,
                                minSpeechY,
                                maxSpeechY,
                            ) {
                                detectDragGestures(
                                    onDragEnd = saveFloatingControlPositions,
                                    onDragCancel = saveFloatingControlPositions,
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val nextY = (speechCardOffset.y + dragAmount.y)
                                            .coerceIn(minSpeechY.toFloat(), maxSpeechY.toFloat())
                                        val proposedOffset = if (isSpeechCardCollapsed) {
                                            Offset(
                                                x = (speechCardOffset.x + dragAmount.x)
                                                    .coerceIn(minCollapsedSpeechX.toFloat(), 0f),
                                                y = nextY,
                                            )
                                        } else {
                                            speechCardOffset.copy(y = nextY)
                                        }
                                        if (isSpeechCardCollapsed && violatesFloatingCardGap(
                                                speechCardBounds(proposedOffset),
                                                calendarButtonBounds(calendarButtonOffset),
                                            )
                                        ) {
                                            pushCalendarButton(dragAmount)
                                        }
                                        speechCardOffset = constrainSpeechCardOffset(proposedOffset)
                                        if (isSpeechCardCollapsed) {
                                            collapsedSpeechCardX = speechCardOffset.x
                                        }
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = FLOATING_CARD_GAP)
                    .onSizeChanged {
                        if (isCurrentPresentation) {
                            speechCardSize = it
                        }
                    }
            }

            LaunchedEffect(
                hasRestoredFloatingControlPositions,
                speechCardSize,
                isSpeechCardCollapsed,
                effectiveSpeechX,
                effectiveSpeechY,
                effectiveCalendarButtonX,
                effectiveCalendarButtonY,
            ) {
                if (!hasRestoredFloatingControlPositions ||
                    speechCardSize == IntSize.Zero ||
                    isSpeechCardOffsetAllowed(speechCardOffset)
                ) {
                    return@LaunchedEffect
                }

                val currentSpeechOffset = normalizeSpeechCardOffset(speechCardOffset)
                val calendarBounds = calendarButtonBounds(calendarButtonOffset)
                val candidates = listOf(
                    normalizeSpeechCardOffset(
                        currentSpeechOffset.copy(
                            y = calendarBounds.top - edgeGapPx - speechCardHeightPx,
                        ),
                    ),
                    normalizeSpeechCardOffset(
                        currentSpeechOffset.copy(
                            y = calendarBounds.bottom + edgeGapPx,
                        ),
                    ),
                ).filter(::isSpeechCardOffsetAllowed)

                val resolvedSpeechOffset = candidates.minByOrNull { candidate ->
                    abs(candidate.x - currentSpeechOffset.x) + abs(candidate.y - currentSpeechOffset.y)
                } ?: return@LaunchedEffect

                speechCardOffset = resolvedSpeechOffset
                persistFloatingControlPositions(resolvedSpeechOffset, normalizeCalendarButtonOffset(calendarButtonOffset))
            }

            // Основной контейнер с навигационными отступами
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // Область сообщений
                Column(
                    modifier = Modifier.fillMaxSize().pageSwipe(
                        onSwipeLeft = if (uiState.isCalendarMode) onOpenCalendar else null,
                        onSwipeRight = if (uiState.isCalendarMode) null else onOpenCalendar,
                    ),
                ) {
                    val pendingDraftCount = uiState.calendarDrafts.drafts.count {
                        it.chatId == uiState.activeChatId && it.savedEventId == null
                    }
                    if (pendingDraftCount > 0) {
                        TextButton(onClick = viewModel::showCalendarDrafts, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Черновики · $pendingDraftCount")
                        }
                    }
                    uiState.calendarDrafts.storageError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
                        TextButton(onClick = viewModel::retryCalendarDraftStorage) { Text("Повторить сохранение черновиков") }
                    }
                    val modelState = uiState.modelState

                    if (modelState is ModelState.Importing) {
                        ImportProgress(progress = modelState.progress)
                    }

                    if (uiState.modelAvailability == ModelAvailability.Missing && uiState.messages.isNotEmpty()) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Файл модели не найден",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    if (uiState.messages.isEmpty()) {
                        EmptyConversation(
                            modelAvailability = uiState.modelAvailability,
                            onLoadModel = { filePickerLauncher.launch("*/*") },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 12.dp,
                                end = 16.dp,
                                bottom = 120.dp, // Увеличено для overlay поля ввода
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(
                                items = uiState.messages,
                                key = { _, message -> message.id },
                            ) { index, message ->
                                val calendarDraft = uiState.calendarDrafts.drafts.firstOrNull { it.requestId == message.id }
                                val isLast = index == uiState.messages.lastIndex
                                val showRetry = isLast && !uiState.isProcessing && !uiState.isStopping
                                val showDelete = showRetry
                                    
                                ChatMessageItem(
                                    message = message,
                                    calendarDraft = calendarDraft,
                                    savedCalendarEvent = calendarDraft?.savedEventId?.let { uiState.savedCalendarCards[it] }
                                        ?: com.example.aiassistent1.presentation.viewmodel.SavedCalendarEventCardState.Loading,
                                    onRetrySavedCalendarEvent = viewModel::retrySavedCalendarCards,
                                    onOpenCalendarDraft = viewModel::openCalendarDraft,
                                    onOpenSavedCalendarEvent = onOpenSavedCalendarEvent,
                                    isStopping = uiState.isStopping,
                                    isStreaming = !uiState.isStopping && uiState.isGenerating &&
                                        isLast && message.role == MessageRole.ASSISTANT,
                                    smoothResponseEnabled = uiState.smoothResponseEnabled,
                                    calendarModelReplyEnabled = uiState.calendarModelReplyEnabled,
                                    onRetry = if (showRetry) viewModel::retry else null,
                                    onDelete = if (showDelete) {
                                        {
                                            if (uiState.showDeleteMessageConfirmation) {
                                                messageToDelete = message
                                            } else {
                                                viewModel.deleteMessage(message.id)
                                            }
                                        }
                                    } else null,
                                    onCopy = { text ->
                                        viewModel.copyToClipboard(text)
                                    },
                                    onSpeak = viewModel::speakMessage,
                                )
                            }
                        }
                    }
                }

                // Голосовой черновик (overlay)
                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.voiceDraft.isVisible && isFooterVisible,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 110.dp),
                    enter = expandVertically(expandFrom = Alignment.Bottom),
                    exit = shrinkVertically(shrinkTowards = Alignment.Bottom),
                ) {
                    VoiceDraftCard(
                        state = uiState.voiceDraft,
                        onDelete = viewModel::deleteVoiceDraft,
                        onSend = viewModel::sendVoiceDraft,
                        onNoiseSuppressionChange = viewModel::setVoiceDraftNoiseSuppression,
                        onOpenDrafts = viewModel::showSavedTextDrafts,
                        onSave = viewModel::saveVoiceDraftAsText,
                        isStorageBusy = uiState.isVoiceDraftStorageBusy || uiState.savedTextDrafts.isBusy,
                        storageError = uiState.voiceDraftStorageError,
                    )
                }

                // Панель ввода (overlay), больше не выталкивает чат
                androidx.compose.animation.AnimatedVisibility(
                    visible = isFooterVisible,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it })
                ) {
                    ConversationInputPanel(
                        viewModel = viewModel,
                        state = uiState,
                        onMicrophoneAction = requestMicrophoneAction,
                    )
                }
            }

            if (hasRestoredFloatingControlPositions) {
                val onSpeechCardCollapsedChange: (Boolean) -> Unit = { collapsed ->
                    isSpeechCardCollapsed = collapsed
                    if (!collapsed) {
                        collapsedSpeechCardX = speechCardOffset.x
                    } else {
                        speechCardOffset = speechCardOffset.copy(x = collapsedSpeechCardX)
                    }
                }

                val expandedSpeechCardAlpha by animateFloatAsState(
                    targetValue = if (isSpeechCardCollapsed) 0f else 1f,
                    animationSpec = tween(durationMillis = 160),
                    label = "expandedSpeechCardAlpha",
                )
                val collapsedSpeechCardAlpha by animateFloatAsState(
                    targetValue = if (isSpeechCardCollapsed) 1f else 0f,
                    animationSpec = tween(durationMillis = 160),
                    label = "collapsedSpeechCardAlpha",
                )

                SpeechPlaybackStatusCard(
                    state = uiState.speechPlaybackState,
                    autoPlaybackEnabled = uiState.autoPlaybackEnabled,
                    onStop = viewModel::stopSpeechPlayback,
                    isCollapsed = false,
                    onCollapsedChange = onSpeechCardCollapsedChange,
                    interactionEnabled = !isSpeechCardCollapsed,
                    modifier = speechCardModifier(visualIsCollapsed = false)
                        .graphicsLayer { alpha = expandedSpeechCardAlpha },
                )

                SpeechPlaybackStatusCard(
                    state = uiState.speechPlaybackState,
                    autoPlaybackEnabled = uiState.autoPlaybackEnabled,
                    onStop = viewModel::stopSpeechPlayback,
                    isCollapsed = true,
                    onCollapsedChange = onSpeechCardCollapsedChange,
                    interactionEnabled = isSpeechCardCollapsed,
                    modifier = speechCardModifier(visualIsCollapsed = true)
                        .graphicsLayer { alpha = collapsedSpeechCardAlpha },
                )

                Card(
                    onClick = onOpenCalendar,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset {
                            IntOffset(
                                effectiveCalendarButtonX,
                                effectiveCalendarButtonY,
                            )
                        }
                        .pointerInput(
                            minCalendarButtonX,
                            maxCalendarButtonX,
                            minCalendarButtonY,
                            maxCalendarButtonY,
                            isSpeechCardCollapsed,
                            speechCardWidthPx,
                            speechCardHeightPx,
                        ) {
                            detectDragGestures(
                                onDragEnd = saveFloatingControlPositions,
                                onDragCancel = saveFloatingControlPositions,
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val proposedOffset = Offset(
                                        x = (calendarButtonOffset.x + dragAmount.x).coerceIn(
                                            minCalendarButtonX.toFloat(),
                                            maxCalendarButtonX.toFloat(),
                                        ),
                                        y = (calendarButtonOffset.y + dragAmount.y).coerceIn(
                                            minCalendarButtonY.toFloat(),
                                            maxCalendarButtonY.toFloat(),
                                        ),
                                    )
                                    if (isSpeechCardCollapsed && violatesFloatingCardGap(
                                            calendarButtonBounds(proposedOffset),
                                            speechCardBounds(speechCardOffset),
                                        )
                                    ) {
                                        pushSpeechCard(dragAmount)
                                    }
                                    calendarButtonOffset = constrainCalendarButtonOffset(proposedOffset)
                                }
                            )
                        }
                        .size(CALENDAR_BUTTON_SIZE)
                        .semantics { contentDescription = "Открыть календарь" },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                }

            }

            // Stack notices below the header without covering the saved-event action.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val savedEventId = uiState.snackbarEventId
                TopInformationNotice(
                    visible = uiState.snackbarMessage != null,
                    text = uiState.snackbarMessage.orEmpty(),
                    actionLabel = if (savedEventId != null) "Перейти" else null,
                    onAction = if (savedEventId != null) {
                        {
                            viewModel.clearSnackbar()
                            onOpenSavedCalendarEvent(savedEventId)
                        }
                    } else null,
                )
                VoiceModeNoticeCard(uiState.voiceModeNotice.takeIf {
                    uiState.navigationState?.destination == com.example.aiassistent1.domain.model.AppDestination.CHAT
                })
            }
        }
    }

    if (showConferences) ConferenceScreen(viewModel, onClose = { showConferences = false })

    if (uiState.showModelSettings) {
        val settingsModel = uiState.selectedModel
        key(settingsModel) {
            ModelSettingsDialog(
                profiles = uiState.modelProfiles,
                initialProfile = uiState.modelProfile,
                paramsLoaded = uiState.areModelParamsLoaded,
                hideCurrentMonth = uiState.hideCurrentMonth,
                onHideCurrentMonthChange = viewModel::setHideCurrentMonth,
                hideCurrentYear = uiState.hideCurrentYear,
                onHideCurrentYearChange = viewModel::setHideCurrentYear,
                screenPreferences = uiState.screenPreferences,
                onOrientationLockedChange = viewModel::setOrientationLocked,
                onScreenOrientationChange = viewModel::setScreenOrientation,
                onProximityScreenOffChange = viewModel::setProximityScreenOffEnabled,
                smoothResponseEnabled = uiState.smoothResponseEnabled,
                calendarModelReplyEnabled = uiState.calendarModelReplyEnabled,
                onCalendarModelReplyChange = viewModel::setCalendarModelReplyEnabled,
                dialogueModeEnabled = uiState.dialogueModeEnabled,
                autoPlaybackEnabled = uiState.autoPlaybackEnabled,
                speechRate = uiState.speechRate,
                onDismiss = viewModel::closeModelSettings,
                onParamsChange = { profile, params -> viewModel.updateModelParams(settingsModel, profile, params) },
                onComputeModeChange = viewModel::setComputeMode,
                settingsComputeMode = uiState.settingsComputeMode,
                computeModeEnabled = uiState.modelStartup !is ModelStartup.Loading,
                onSmoothResponseChange = viewModel::setSmoothResponseEnabled,
                onDialogueModeChange = viewModel::setDialogueModeEnabled,
                onAutoPlaybackChange = viewModel::setAutoPlaybackEnabled,
                onSpeechRateChange = viewModel::setSpeechRate,
                onRefreshMemory = viewModel::refreshModelMemory,
                automaticGeneration = viewModel.automaticGeneration.collectAsStateWithLifecycle().value,
                inferenceExecution = viewModel.inferenceExecution.collectAsStateWithLifecycle().value,
                onOpenPerformanceBenchmark = viewModel::openPerformanceBenchmark,
                benchmarkEnabled = uiState.canOpenPerformanceBenchmark,
                chatHistoryPolicy = uiState.chatHistoryPolicy,
                onChatHistoryPolicyChange = viewModel::setChatHistoryPolicy,
                keywordControls = viewModel.personalKeywordControls,
            )
        }
    }

    uiState.calendarEventDraft?.let { draft ->
        key(draft.requestId) {
            CalendarDraftEditorSheet(
                draft = draft,
                onValueChange = { field, value -> viewModel.updateCalendarDraftField(draft.requestId, field, value) },
                onNotesChange = { viewModel.updateCalendarDraftNotes(draft.requestId, it) },
                onFormat = { viewModel.formatCalendarDraftField(draft.requestId, it) },
                onVoiceInput = { field ->
                    viewModel.interruptPlaybackForMicrophone()
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        viewModel.startCalendarDraftVoiceInput(draft.requestId, field)
                    } else {
                        pendingCalendarMicrophone = draft.requestId to field
                        pendingCalendarMicrophoneConversation = viewModel.voiceInteractionTicket()
                        requestCalendarMicrophonePermission()
                    }
                },
                onCreate = { viewModel.createCalendarDraftEvent(draft.requestId) },
                onDelete = { viewModel.discardCalendarDraft(draft.requestId) },
                onDismiss = viewModel::closeCalendarDraftEditor,
                storageError = uiState.calendarDrafts.storageError,
                onTimeZoneConfirm = { keepMoment -> viewModel.confirmCalendarDraftTimeZone(draft.requestId, keepMoment) },
                onScheduleChange = { viewModel.updateCalendarDraftSchedule(draft.requestId, it) },
            )
        }
    }
    uiState.chatContextPressure?.takeIf { !uiState.isCalendarMode }?.let { pressure ->
        ChatContextDialog(pressure, viewModel::resolveChatContext)
    }
    if (uiState.calendarDrafts.showList) {
        CalendarDraftListSheet(
            drafts = uiState.calendarDrafts.drafts.filter { it.chatId == uiState.activeChatId && it.savedEventId == null },
            onOpen = viewModel::openCalendarDraft,
            onOpenSavedEvent = onOpenSavedCalendarEvent,
            onDismiss = viewModel::closeCalendarDraftEditor,
            onDelete = viewModel::discardCalendarDraft,
        )
    }

    if (uiState.calendarChatPrompt != null) {
        CalendarChatPromptDialog(
            onConfirm = viewModel::confirmCalendarChatPrompt,
            onDismiss = viewModel::dismissCalendarChatPrompt,
        )
    }

    if (showClearChatDialog) {
        var dontAskAgain by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showClearChatDialog = false },
            title = { Text("Очистить чат?") },
            text = {
                Column {
                    Text("Все сообщения будут удалены навсегда. Это действие нельзя отменить.")
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { dontAskAgain = !dontAskAgain }
                    ) {
                        Checkbox(
                            checked = dontAskAgain,
                            onCheckedChange = { dontAskAgain = it }
                        )
                        Text(
                            text = "Больше не спрашивать",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (dontAskAgain) viewModel.setShowClearChatConfirmation(false)
                        viewModel.clearChat()
                        showClearChatDialog = false
                    }
                ) {
                    Text("Очистить", color = Color(0xFFF44336))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (messageToDelete != null) {
        var dontAskAgain by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { messageToDelete = null },
            title = { Text("Удалить сообщение?") },
            text = {
                Column {
                    Text("Это действие нельзя будет отменить. Контекст диалога может измениться.")
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { dontAskAgain = !dontAskAgain }
                    ) {
                        Checkbox(
                            checked = dontAskAgain,
                            onCheckedChange = { dontAskAgain = it }
                        )
                        Text(
                            text = "Больше не спрашивать",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (dontAskAgain) viewModel.setShowDeleteMessageConfirmation(false)
                        messageToDelete?.let { viewModel.deleteMessage(it.id) }
                        messageToDelete = null
                    }
                ) {
                    Text("Удалить", color = Color(0xFFF44336))
                }
            },
            dismissButton = {
                TextButton(onClick = { messageToDelete = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun CalendarChatPromptDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Спросить об этом в чате?") },
        text = { Text("Похоже, это не команда календаря. Перейти в обычный чат и задать этот вопрос там?") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Да") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Нет") }
        },
    )
}

@Composable
private fun ImportProgress(progress: Float) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Копирование модели: ${(progress * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth(),
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ChatTopBar(
    assistantName: String,
    modelState: ModelState,
    isProcessing: Boolean,
    hasMessages: Boolean,
    modelAvailability: ModelAvailability,
    selectedModel: String,
    availableModels: List<StoredModel>,
    onStop: () -> Unit,
    onClearChat: () -> Unit,
    onLoadModel: () -> Unit,
    onSelectModel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConferences: () -> Unit,
    audioStatus: String?,
    isCalendarMode: Boolean,
    onModeToggle: (Boolean) -> Unit,
    isCheckingRequest: Boolean = false,
    onDeleteModel: (String) -> Unit = {},
) {
    var showMenu by remember { mutableStateOf(false) }

    TopAppBar(
        title = {
            Column(
                modifier = Modifier.clickable { showMenu = true }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = assistantName.replaceFirstChar { it.titlecase() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (modelAvailability == ModelAvailability.Available) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (!isCalendarMode) "Чат" else "Календарь",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .testTag("chat_profile")
                                .background(
                                    color = if (!isCalendarMode) MaterialTheme.colorScheme.primary.copy(
                                        alpha = 0.8f
                                    ) else Color.Transparent,
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (!isCalendarMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .clickable { onModeToggle(!isCalendarMode) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            color = if (!isCalendarMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = audioStatus ?: when (modelAvailability) {
                            ModelAvailability.Checking -> "Проверка модели"
                            ModelAvailability.Missing -> "Модель не найдена"
                            ModelAvailability.Available -> modelState.label()
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                }

                ModelPickerMenu(
                    expanded = showMenu, onDismiss = { showMenu = false }, modelState = modelState,
                    selectedModel = selectedModel, availableModels = availableModels,
                    onSelectModel = onSelectModel, onDeleteModel = onDeleteModel, onLoadModel = onLoadModel,
                )
            }
        },
        actions = {
            CalendarTimeZoneAction()
            ChatActionIconButton(
                imageVector = Icons.Rounded.Groups,
                contentDescription = "Конференции и записи",
                onClick = onOpenConferences,
            )
            if (modelAvailability == ModelAvailability.Missing && modelState !is ModelState.Importing) {
                IconButton(onClick = onLoadModel) {
                    Icon(Icons.Default.CloudUpload, contentDescription = "Загрузить модель")
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Настройки модели")
            }
            if (isCheckingRequest) {
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, contentDescription = "Отменить запрос")
                }
            } else if (isProcessing) {
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "Остановить генерацию")
                }
            } else if (hasMessages) {
                IconButton(onClick = onClearChat) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Удалить чат",
                        tint = Color(0xFF2196F3)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

@Composable
internal fun ModelPickerMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    modelState: ModelState,
    selectedModel: String,
    availableModels: List<StoredModel>,
    onSelectModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onLoadModel: () -> Unit,
) {
    var modelToDelete by remember { mutableStateOf<StoredModel?>(null) }
    var showModelLimit by remember { mutableStateOf(false) }
    val menuWidth = minOf(360.dp, (LocalConfiguration.current.screenWidthDp - 48).coerceAtLeast(1).dp)
    val context = LocalContext.current

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        availableModels.forEach { model ->
            val selected = model.fileName == selectedModel
            DropdownMenuItem(
                modifier = Modifier.width(menuWidth).semantics {
                    stateDescription = if (selected) "Выбрана" else "Не выбрана"
                },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = model.displayName,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = Formatter.formatShortFileSize(context, model.sizeBytes),
                            modifier = Modifier.width(76.dp),
                            maxLines = 1,
                            textAlign = TextAlign.End,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                onClick = {
                    onSelectModel(model.fileName)
                    onDismiss()
                },
                trailingIcon = {
                    IconButton(onClick = {
                        onDismiss()
                        modelToDelete = model
                    }) {
                        Icon(Icons.Default.DeleteOutline,
                            contentDescription = "Удалить модель ${model.displayName}")
                    }
                },
            )
        }
        DropdownMenuItem(
            modifier = Modifier.width(menuWidth),
            text = { Text("Загрузить модель .gguf") },
            onClick = {
                onDismiss()
                if (availableModels.size >= StoredModel.MAX_COUNT) showModelLimit = true
                else onLoadModel()
            },
            leadingIcon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
            trailingIcon = { Text("${availableModels.size}/${StoredModel.MAX_COUNT}") },
            enabled = modelState !is ModelState.Importing,
        )
    }

    modelToDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            title = { Text("Удалить модель?") },
            text = { Text("Файл «${model.fileName}» будет удалён из папки моделей приложения.") },
            confirmButton = {
                TextButton(onClick = {
                    modelToDelete = null
                    onDeleteModel(model.fileName)
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) { Text("Отмена") }
            },
        )
    }
    if (showModelLimit) {
        AlertDialog(
            onDismissRequest = { showModelLimit = false },
            title = { Text("Достигнут предел моделей") },
            text = { Text("Можно хранить до ${StoredModel.MAX_COUNT} моделей. Удалите одну, чтобы загрузить другую.") },
            confirmButton = {
                TextButton(onClick = { showModelLimit = false }) { Text("Понятно") }
            },
        )
    }
}

@Composable
private fun EmptyConversation(
    modelAvailability: ModelAvailability,
    onLoadModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when (modelAvailability) {
                    ModelAvailability.Checking -> "Проверка модели"
                    ModelAvailability.Missing -> "Модель не найдена"
                    ModelAvailability.Available -> "Напишите сообщение, чтобы начать разговор"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
            if (modelAvailability == ModelAvailability.Missing) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Выберите файл модели .gguf для импорта",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onLoadModel) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Выбрать файл .gguf")
                }
            }
        }
    }
}

@Composable
internal fun ChatMessageItem(
    message: ChatMessage,
    calendarDraft: CalendarEventDraftUiState? = null,
    onOpenCalendarDraft: (String) -> Unit,
    onOpenSavedCalendarEvent: (String) -> Unit,
    isStopping: Boolean = false,
    isStreaming: Boolean = false,
    smoothResponseEnabled: Boolean,
    onRetry: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onCopy: (String) -> Unit,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier,
    savedCalendarEvent: com.example.aiassistent1.presentation.viewmodel.SavedCalendarEventCardState =
        com.example.aiassistent1.presentation.viewmodel.SavedCalendarEventCardState.Loading,
    onRetrySavedCalendarEvent: () -> Unit = {},
    calendarModelReplyEnabled: Boolean = true,
) {
    val linkedDraft = calendarDraft?.takeIf {
        message.chatId == "calendar" && message.role == MessageRole.ASSISTANT &&
            it.chatId == message.chatId && it.requestId == message.id
    }
    if (message.chatId == "calendar" && message.role == MessageRole.ASSISTANT) {
        // Keep one history item and a stable draft card when only reply visibility changes.
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                visible = linkedDraft == null || calendarModelReplyEnabled,
                enter = fadeIn(tween(240)) + expandVertically(tween(240, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(240, easing = FastOutSlowInEasing)),
                label = "Calendar model reply",
            ) {
                ChatMessageBubble(
                    message = message,
                    isStopping = isStopping,
                    isStreaming = isStreaming,
                    smoothResponseEnabled = smoothResponseEnabled,
                    // Disable destructive actions as soon as the draft exists, including the fade-out.
                    onRetry = onRetry.takeIf { linkedDraft == null },
                    onDelete = onDelete.takeIf { linkedDraft == null },
                    onCopy = onCopy,
                    onSpeak = onSpeak,
                )
            }
            AnimatedVisibility(
                visible = linkedDraft != null,
                enter = fadeIn(tween(240)) + expandVertically(tween(240, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(240, easing = FastOutSlowInEasing)),
                label = "Calendar draft card",
            ) {
                linkedDraft?.let { draft ->
                    CalendarDraftCard(
                        draft = draft,
                        onOpen = { onOpenCalendarDraft(draft.requestId) },
                        onOpenSavedEvent = onOpenSavedCalendarEvent,
                        savedEventState = savedCalendarEvent,
                        onRetrySavedEvent = onRetrySavedCalendarEvent,
                    )
                }
            }
        }
    } else {
        ChatMessageBubble(
            message, isStopping, isStreaming, smoothResponseEnabled,
            onRetry, onDelete, onCopy, onSpeak, modifier,
        )
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    isStopping: Boolean,
    isStreaming: Boolean,
    smoothResponseEnabled: Boolean,
    onRetry: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onCopy: (String) -> Unit,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isUser = message.role == MessageRole.USER
    val dateTimeFormatter = LocalUserDateTimeFormatter.current
    val displayContent = remember(message.content, message.role, message.chatId, dateTimeFormatter) {
        dateTimeFormatter.messageText(message)
    }
    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    val bubbleShape = RoundedCornerShape(12.dp)
    val containerColor = if (isUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val haptic = LocalHapticFeedback.current

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = alignment) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .graphicsLayer {
                    shape = bubbleShape
                    clip = true
                }
                .pointerInput(message.content, displayContent) {
                    detectTapGestures(
                        onDoubleTap = {
                            onSpeak(message.content)
                        },
                        onLongPress = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCopy(displayContent)
                        }
                    )
                }
                .animateContentSize(animationSpec = tween(durationMillis = 120)),
            shape = bubbleShape,
            colors = CardDefaults.cardColors(containerColor = containerColor),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = if (isUser) "Вы" else "Ассистент",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val messageText = if (message.content.isBlank()) {
                        if (isStopping) "Остановка..." else "Думаю..."
                    } else {
                        displayContent
                    }
                    if (smoothResponseEnabled) {
                        StreamingMessageText(
                            text = displayContent,
                            isStreaming = isStreaming,
                            showPartialWord = message.chatId != "calendar",
                            placeholderText = when {
                                isStreaming -> "Думаю..."
                                message.content.isBlank() -> messageText
                                else -> null
                            },
                        )
                    } else {
                        Text(
                            text = messageText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (message.isInterrupted) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Генерация остановлена",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }

                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Удалить сообщение",
                            tint = Color(0xFF2196F3),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (onRetry != null) {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Повторить генерацию",
                            tint = Color(0xFF2196F3),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingMessageText(
    text: String,
    isStreaming: Boolean,
    placeholderText: String?,
    showPartialWord: Boolean = false,
) {
    val enteringAlpha = remember { Animatable(1f) }
    var settledText by remember { mutableStateOf("") }
    var enteringText by remember { mutableStateOf("") }
    val latestText by rememberUpdatedState(text)
    val visibleText = settledText + enteringText
    val scrollState = rememberScrollState()
    val textColor = MaterialTheme.colorScheme.onSurface

    LaunchedEffect(isStreaming, if (isStreaming) null else text) {
        if (!isStreaming) {
            settledText = latestText
            enteringText = ""
            enteringAlpha.snapTo(1f)
            return@LaunchedEffect
        }

        while (isStreaming) {
            val currentVisible = settledText + enteringText
            when {
                !latestText.startsWith(currentVisible) -> {
                    settledText = latestText
                    enteringText = ""
                    enteringAlpha.snapTo(1f)
                }
                enteringText.isNotEmpty() -> {
                    enteringAlpha.animateTo(1f, tween(WORD_REVEAL_DURATION_MILLIS, easing = FastOutSlowInEasing))
                    settledText += enteringText
                    enteringText = ""
                }
                else -> {
                    val remaining = latestText.drop(currentVisible.length)
                    val nextSegment = remaining.nextCompleteWordOrNull()
                        ?: remaining.takeIf { showPartialWord && it.isNotEmpty() }
                    if (nextSegment == null) {
                        delay(STREAM_POLL_INTERVAL_MILLIS)
                    } else {
                        enteringText = nextSegment
                        enteringAlpha.snapTo(0f)
                    }
                }
            }
        }
    }

    LaunchedEffect(visibleText, isStreaming) {
        if (isStreaming) scrollState.animateScrollTo(scrollState.maxValue, tween(STREAM_SCROLL_DURATION_MILLIS))
    }

    val annotatedText = buildAnnotatedString {
        append(settledText)
        if (enteringText.isNotEmpty()) {
            pushStyle(
                SpanStyle(
                    color = textColor.copy(alpha = enteringAlpha.value),
                    baselineShift = BaselineShift(-0.12f * (1f - enteringAlpha.value)),
                ),
            )
            append(enteringText)
            pop()
        }
    }

    val textModifier = if (isStreaming) {
        Modifier
            .fillMaxWidth()
            .height(STREAMING_TEXT_VIEWPORT_HEIGHT)
            .verticalScroll(scrollState)
    } else {
        Modifier.fillMaxWidth()
    }
    val showPlaceholder = visibleText.isBlank() && placeholderText != null
    Box(modifier = textModifier) {
        AnimatedVisibility(
            visible = showPlaceholder,
            enter = fadeIn(animationSpec = tween(THINKING_INDICATOR_DURATION_MILLIS)),
            exit = fadeOut(animationSpec = tween(THINKING_INDICATOR_DURATION_MILLIS)),
        ) {
            Text(
                text = placeholderText.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = textColor,
            )
        }
        AnimatedVisibility(
            visible = !showPlaceholder,
            enter = fadeIn(animationSpec = tween(THINKING_INDICATOR_DURATION_MILLIS)),
            exit = fadeOut(animationSpec = tween(THINKING_INDICATOR_DURATION_MILLIS)),
        ) {
            Text(
                text = annotatedText,
                style = MaterialTheme.typography.bodyLarge,
                color = textColor,
            )
        }
    }
}

private fun String.nextCompleteWordOrNull(): String? {
    val boundary = indexOfFirst(Char::isWhitespace)
    return if (boundary < 0) null else substring(0, boundary + 1)
}

private const val WORD_REVEAL_DURATION_MILLIS = 140
private const val STREAM_POLL_INTERVAL_MILLIS = 32L
private const val STREAM_SCROLL_DURATION_MILLIS = 180
private const val THINKING_INDICATOR_DURATION_MILLIS = 160
private const val CHAT_SCROLL_POSITION_SAVE_DEBOUNCE_MILLIS = 500L
private val STREAMING_TEXT_VIEWPORT_HEIGHT = 144.dp

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun InputPanel(
    textInputEnabled: Boolean,
    microphoneEnabled: Boolean,
    isProcessing: Boolean,
    isVoiceMode: Boolean,
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceTap: () -> Unit,
    onVoiceDraft: () -> Unit,
    maximumMessageLength: Int = com.example.aiassistent1.domain.model.MessageInputLimits.CHAT_CHARACTERS,
    isCheckingRequest: Boolean = false,
    isVoiceDraftActive: Boolean = false,
    isVoiceDraftFull: Boolean = false,
    draftStorageError: String? = null,
    onRetryDraftStorage: () -> Unit = {},
    maxInputLinesWhenKeyboardVisible: Int = Int.MAX_VALUE,
) {
    val canSend = textInputEnabled && text.trim().isNotEmpty() && text.trim().length <= maximumMessageLength
    val isTextTooLong = text.trim().length > maximumMessageLength
    val isKeyboardVisible = WindowInsets.isImeVisible
    val inputTextStyle = MaterialTheme.typography.bodyLarge
    val inputLineHeight = rememberTextMeasurer().measure(
        text = "M",
        style = inputTextStyle,
        maxLines = 1,
    ).size.height
    val inputPadding = OutlinedTextFieldDefaults.contentPadding()
    val singleLineFieldHeight = maxOf(
        OutlinedTextFieldDefaults.MinHeight,
        with(LocalDensity.current) { inputLineHeight.toDp() } +
            inputPadding.calculateTopPadding() + inputPadding.calculateBottomPadding(),
    )
    val actionsWidth = if (isKeyboardVisible) 48.dp else 96.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
            .imePadding()
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 20.dp),
    ) {
        if (draftStorageError != null) {
            Text(draftStorageError, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRetryDraftStorage) { Text("Повторить") }
        }
        // Keep a wrapping error above the editor so the bottom controls never move with its height.
        if (isTextTooLong) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Не более $maximumMessageLength символов. Текст сохранён в поле.",
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    color = if (textInputEnabled) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                Spacer(modifier = Modifier.width(actionsWidth + 8.dp))
            }
        }
        // Supporting rows are measured first; the editor gets the remaining height below the header.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f).standardTextEditing(),
                enabled = textInputEnabled,
                isError = isTextTooLong,
                textStyle = inputTextStyle,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surface,
                ),
                placeholder = { Text("Сообщение") },
                shape = RoundedCornerShape(12.dp),
                maxLines = if (isKeyboardVisible) maxInputLinesWhenKeyboardVisible else 1,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            )

            Spacer(modifier = Modifier.width(8.dp))
            // Keep the actions at the centre of the bottom one-line portion as the editor grows up.
            Row(
                modifier = Modifier
                    .width(actionsWidth)
                    .height(singleLineFieldHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isKeyboardVisible) {
                    VoiceMicrophoneButton(
                        enabled = microphoneEnabled,
                        isVoiceMode = isVoiceMode,
                        onTap = onVoiceTap,
                    )
                }
                when {
                    isCheckingRequest -> {
                        IconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Отменить запрос")
                        }
                    }
                    isProcessing -> {
                        IconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Stop, contentDescription = "Остановить генерацию")
                        }
                    }
                    isKeyboardVisible -> {
                        IconButton(
                            enabled = canSend,
                            onClick = onSend,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить сообщение")
                        }
                    }
                    else -> {
                        ChatActionIconButton(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = when {
                                isVoiceDraftActive -> "Свернуть голосовой черновик"
                                isVoiceDraftFull -> "Открыть голосовой черновик"
                                else -> "Начать голосовой черновик"
                            },
                            enabled = isVoiceDraftActive || isVoiceDraftFull || microphoneEnabled,
                            onClick = onVoiceDraft,
                            active = isVoiceDraftActive,
                        )
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${text.length}/$maximumMessageLength",
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                maxLines = 1,
                color = when {
                    !textInputEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    isTextTooLong -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(modifier = Modifier.width(actionsWidth + 8.dp))
        }
    }
}

@Composable
internal fun VoiceDraftCard(
    state: VoiceDraftState,
    onDelete: () -> Unit,
    onSend: () -> Unit,
    onNoiseSuppressionChange: (Boolean) -> Unit,
    onOpenDrafts: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    isStorageBusy: Boolean = false,
    storageError: String? = null,
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(state.text) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Шумоподавление: " + if (state.noiseSuppressionEnabled) "вкл" else "выкл",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = state.noiseSuppressionEnabled,
                    onCheckedChange = onNoiseSuppressionChange,
                    enabled = !isStorageBusy,
                    modifier = Modifier.semantics {
                        contentDescription = "Шумоподавление голосового черновика"
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isRecording) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (state.isRecording) "Запись" else "Голосовой черновик",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDelete, enabled = !isStorageBusy) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Удалить голосовой черновик",
                    )
                }
            }
            Text(
                text = state.text.ifBlank { "Говорите..." },
                style = MaterialTheme.typography.bodyLarge,
                color = if (state.text.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp, max = 144.dp)
                    .verticalScroll(scrollState)
                    .padding(top = 8.dp),
            )
            Text(
                text = "${state.characterCount} / ${VoiceDraftState.MAX_CHARACTERS}",
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                maxLines = 1,
                color = if (state.isLimitReached) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (storageError != null) {
                Text(storageError, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpenDrafts, enabled = !isStorageBusy,
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Дневники", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onSave, enabled = !isStorageBusy && state.text.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Сохранить", style = MaterialTheme.typography.labelMedium)
                }
                IconButton(
                    enabled = !isStorageBusy && state.text.isNotBlank(),
                    onClick = onSend,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Отправить голосовой черновик",
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceMicrophoneButton(
    enabled: Boolean,
    isVoiceMode: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentDescription = if (isVoiceMode) {
        "Выключить голосовой режим"
    } else {
        "Включить голосовой режим"
    }

    ChatActionIconButton(
        imageVector = VoiceWaveIcon,
        contentDescription = contentDescription,
        onClick = onTap,
        enabled = enabled,
        active = isVoiceMode,
        modifier = modifier,
    )
}

@Composable
fun ModelSettingsDialog(
    profiles: ModelParameterProfiles,
    initialProfile: ModelProfile,
    paramsLoaded: Boolean,
    hideCurrentMonth: Boolean,
    onHideCurrentMonthChange: (Boolean) -> Unit,
    hideCurrentYear: Boolean,
    onHideCurrentYearChange: (Boolean) -> Unit,
    smoothResponseEnabled: Boolean,
    dialogueModeEnabled: Boolean,
    autoPlaybackEnabled: Boolean,
    speechRate: Float,
    onDismiss: () -> Unit,
    onParamsChange: (ModelProfile, GenerationParams) -> Unit,
    onSmoothResponseChange: (Boolean) -> Unit,
    onDialogueModeChange: (Boolean) -> Unit,
    onAutoPlaybackChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    keywordControls: com.example.aiassistent1.domain.interfaces.PersonalKeywordControls? = null,
    onRefreshMemory: () -> Unit = {},
    automaticGeneration: com.example.aiassistent1.domain.model.AutomaticGenerationState? = null,
    inferenceExecution: com.example.aiassistent1.domain.model.InferenceExecution = com.example.aiassistent1.domain.model.InferenceExecution(),
    onOpenPerformanceBenchmark: () -> Unit = {},
    benchmarkEnabled: Boolean = true,
    chatHistoryPolicy: com.example.aiassistent1.domain.model.ChatHistoryPolicy = com.example.aiassistent1.domain.model.ChatHistoryPolicy.ASK,
    onChatHistoryPolicyChange: (com.example.aiassistent1.domain.model.ChatHistoryPolicy) -> Unit = {},
    screenPreferences: ScreenPreferences? = null,
    onOrientationLockedChange: (Boolean) -> Unit = {},
    onScreenOrientationChange: (ScreenOrientation) -> Unit = {},
    onProximityScreenOffChange: (Boolean) -> Unit = {},
    calendarModelReplyEnabled: Boolean = true,
    onCalendarModelReplyChange: (Boolean) -> Unit = {},
    onComputeModeChange: (ComputeMode) -> Unit = {},
    settingsComputeMode: ComputeMode = profiles.calendar.computeMode,
    computeModeEnabled: Boolean = true,
) {
    val calendarSettings = remember { ModelSettingsState(profiles.calendar) }
    val chatSettings = remember { ModelSettingsState(profiles.chat) }
    var selectedProfile by rememberSaveable { mutableStateOf(initialProfile) }
    // Capture the profile by value: cancellation of an old timer must save to its original profile.
    val editingProfile = selectedProfile
    val modelSettings = if (editingProfile == ModelProfile.CALENDAR) calendarSettings else chatSettings
    val modelParams = modelSettings.params
    val defaults = editingProfile.defaults.copy(trainedContextLength = modelParams.trainedContextLength,
        deviceContextLimit = modelParams.deviceContextLimit,
        contextResponseRatio = modelParams.contextResponseRatio).normalizedForAutomaticSettings()
    var modelExpanded by rememberSaveable { mutableStateOf(false) }
    val settingsScroll = rememberScrollState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val saveModelParams by rememberUpdatedState(onParamsChange)
    val refreshMemory by rememberUpdatedState(onRefreshMemory)
    var smoothResponse by remember { mutableStateOf(smoothResponseEnabled) }
    var dialogueMode by remember { mutableStateOf(dialogueModeEnabled) }
    var autoPlayback by remember { mutableStateOf(autoPlaybackEnabled) }
    var selectedSpeechRate by remember { mutableStateOf(speechRate) }

    LaunchedEffect(profiles) {
        calendarSettings.acceptPersisted(profiles.calendar)
        chatSettings.acceptPersisted(profiles.chat)
    }
    LaunchedEffect(modelExpanded, editingProfile, lifecycleOwner, paramsLoaded) {
        if (modelExpanded && paramsLoaded) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    while (isActive) {
                        refreshMemory()
                        delay(5_000L)
                    }
                }
                modelSettings.saveWhileActive { saveModelParams(editingProfile, it) }
            }
        }
    }
    DisposableEffect(calendarSettings, chatSettings) {
        onDispose {
            calendarSettings.flush { saveModelParams(ModelProfile.CALENDAR, it) }
            chatSettings.flush { saveModelParams(ModelProfile.CHAT, it) }
        }
    }

    ModelSettingsWindow(onDismiss) {
        val settingsColors = CardDefaults.cardColors()
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            colors = settingsColors.copy(
                containerColor = lerp(settingsColors.containerColor, Color.Black, 0.08f),
            ),
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(settingsScroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Настройки",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                SettingsSection(title = "Вычисления") {
                    InferenceSettingsControls(
                        mode = settingsComputeMode,
                        onModeChange = onComputeModeChange,
                        enabled = paramsLoaded && computeModeEnabled,
                        execution = inferenceExecution,
                        onOpenBenchmark = onOpenPerformanceBenchmark,
                        benchmarkEnabled = benchmarkEnabled,
                    )
                }
                SettingsSection(
                    title = "Модель",
                    expanded = modelExpanded,
                    onExpandedChange = { expanded ->
                        if (!expanded) modelSettings.flush { saveModelParams(editingProfile, it) }
                        modelExpanded = expanded
                    },
                ) {
                    Text("Профили модели:", style = MaterialTheme.typography.titleSmall)
                    PrimaryTabRow(
                        selectedTabIndex = editingProfile.ordinal,
                        containerColor = Color.Transparent,
                        indicator = {
                            TabRowDefaults.PrimaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(editingProfile.ordinal, matchContentSize = true),
                                width = Dp.Unspecified,
                                color = Color(0xFF2196F3),
                            )
                        },
                        divider = {},
                    ) {
                        ModelProfile.entries.forEach { profile ->
                            val selected = editingProfile == profile
                            Tab(
                                selected = selected,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh),
                                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                onClick = {
                                    if (editingProfile != profile) {
                                        modelSettings.flush { saveModelParams(editingProfile, it) }
                                        selectedProfile = profile
                                    }
                                },
                                text = { Text(if (profile == ModelProfile.CALENDAR) "Календарь" else "Чат") },
                            )
                        }
                    }
                    if (!paramsLoaded) {
                        Text("Загрузка настроек модели…", style = MaterialTheme.typography.bodySmall)
                    } else {
                        val lastRequest = automaticGeneration?.takeIf { actual ->
                            (editingProfile == ModelProfile.CALENDAR && actual.task ==
                                com.example.aiassistent1.domain.model.GenerationTask.CALENDAR) ||
                                (editingProfile == ModelProfile.CHAT && actual.task !=
                                    com.example.aiassistent1.domain.model.GenerationTask.CALENDAR)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    editingProfile == ModelProfile.CALENDAR -> "Автоматический подбор контекста"
                                    modelParams.automaticMemory -> "Автоматический подбор контекста и пакета"
                                    else -> "Ручной подбор контекста и пакета"
                                },
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            if (editingProfile == ModelProfile.CHAT) {
                                Switch(
                                    checked = modelParams.automaticMemory,
                                    onCheckedChange = { enabled ->
                                        modelSettings.update { it.withAutomaticMemory(enabled, defaults.batchSize) }
                                    },
                                    modifier = Modifier.semantics {
                                        contentDescription = "Подбирать контекст и пакет автоматически"
                                    },
                                )
                            }
                        }
                        LastModelRequestBlock(lastRequest)
                        if (editingProfile == ModelProfile.CALENDAR || modelParams.automaticMemory) {
                            val description = if (editingProfile == ModelProfile.CALENDAR) {
                                "Приложение измеряет полный запрос и подбирает контекст с учётом предела модели и доступной памяти. " +
                                    "Размер пакета для календаря составляет ${AutomaticContextPolicy.MINIMUM_BATCH} токена."
                            } else {
                                "Приложение измеряет полный запрос и подбирает контекст и размер пакета " +
                                    "с учётом предела модели и доступной памяти."
                            }
                            Text(
                                if (editingProfile == ModelProfile.CHAT)
                                    "$description Если ответ заполняет контекст, приложение пробует увеличить его автоматически."
                                else
                                    "$description Если ответ заполняет контекст, приложение пробует увеличить его автоматически.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val manualLimits = ModelContextLimits(modelParams.trainedContextLength,
                                contextMultiple = modelParams.contextResponseRatio.divisor)
                            Text("Ручные значения сохраняются для этой модели и не меняются от запроса к запросу.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Доля контекста для ответа", style = MaterialTheme.typography.titleSmall)
                            val responseRatios = ContextResponseRatio.entries.reversed()
                            val selectedRatioIndex = responseRatios.indexOf(modelParams.contextResponseRatio)
                            PrimaryTabRow(
                                selectedTabIndex = selectedRatioIndex,
                                containerColor = Color.Transparent,
                                indicator = {
                                    TabRowDefaults.PrimaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(selectedRatioIndex, matchContentSize = true),
                                        width = Dp.Unspecified,
                                        color = Color(0xFF2196F3),
                                    )
                                },
                                divider = {},
                            ) {
                                responseRatios.forEach { ratio ->
                                    val selected = modelParams.contextResponseRatio == ratio
                                    Tab(
                                        selected = selected,
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerHigh),
                                        selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = { modelSettings.update { it.withContextResponseRatio(ratio) } },
                                        text = { Text(if (ratio == ContextResponseRatio.FOUR_TO_ONE) "1/4" else "1/2") },
                                    )
                                }
                            }
                            Text(
                                text = when (modelParams.contextResponseRatio) {
                                    ContextResponseRatio.FOUR_TO_ONE ->
                                        "Формула расчёта: под ответ выделяется четвёртая часть контекста."
                                    ContextResponseRatio.TWO_TO_ONE ->
                                        "Формула расчёта: под ответ выделяется половина контекста"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SettingSlider(
                                label = "Контекст: ${modelParams.contextSize} токенов",
                                value = modelParams.contextSize.toFloat(),
                                onValueChange = { value -> modelSettings.update { it.withContextSize(value.roundToInt()) } },
                                valueRange = manualLimits.minimum.toFloat()..manualLimits.maximum.toFloat(),
                                steps = manualLimits.sliderSteps,
                                enabled = manualLimits.adjustable,
                                defaultValue = modelParams.defaultManualContextSize.toFloat(),
                                resetContentDescription = "Сбросить контекст по умолчанию",
                            )
                            Text("Контекст вмещает инструкцию, полный запрос, историю и ответ.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SettingSlider(
                                label = "Размер ответа (входит в контекст): ${modelParams.maxTokens} токенов",
                                value = modelParams.maxTokens.toFloat(),
                                onValueChange = { value -> modelSettings.update { it.withMaxTokens(value.roundToInt()) } },
                                valueRange = modelParams.contextResponseRatio.maximumFor(manualLimits.minimum).toFloat()..
                                    modelParams.contextResponseRatio.maximumFor(manualLimits.maximum).toFloat(),
                                steps = manualLimits.sliderSteps,
                                enabled = manualLimits.adjustable,
                                defaultValue = modelParams.defaultManualAnswerTokens.toFloat(),
                            )
                            Text("Шкалы связаны: изменение одной пересчитывает другую. При достижении лимита " +
                                "ответ отмечается как незавершённый.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Сейчас для полного запроса, включая историю и системные инструкции, остаётся до " +
                                "${(modelParams.contextSize - modelParams.maxTokens - AutomaticContextPolicy.TECHNICAL_RESERVE).coerceAtLeast(0)} токенов.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val batchOptions = modelParams.batchSizeOptions
                            val manualBatch = modelParams.copy(batchSizeAuto = false).effectiveBatchSize
                            SettingSlider(
                                label = "Размер пакета: $manualBatch токенов",
                                value = batchOptions.indexOf(manualBatch).coerceAtLeast(0).toFloat(),
                                onValueChange = { value ->
                                    modelSettings.update { it.copy(batchSize = batchOptions[value.roundToInt()], batchSizeAuto = false) }
                                },
                                valueRange = 0f..batchOptions.lastIndex.coerceAtLeast(0).toFloat(),
                                steps = (batchOptions.size - 2).coerceAtLeast(0),
                                enabled = batchOptions.size > 1,
                                defaultValue = batchOptions.indexOf(defaults.batchSize).coerceAtLeast(0).toFloat(),
                                defaultValueText = "${defaults.batchSize} токенов",
                            )
                            Text("Пакет — часть входного текста, обрабатываемая за один шаг. " +
                                "Он не увеличивает контекст и лимит ответа.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ModelSettingBlock(remember(settingsScroll) { preservePositionBelowMemory(settingsScroll) }) {
                            Text(
                                text = modelParams.trainedContextLength?.let { "Предел контекста модели: $it токенов" }
                                    ?: "Предел контекста модели не определён. Потолок приложения: ${ModelContextLimits.FALLBACK_CONTEXT_SIZE} токенов.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            modelParams.deviceContextLimit?.let { memory ->
                                val context = LocalContext.current
                                if (memory.totalBytes > 0) {
                                    Text(
                                        text = "Доступно оперативной памяти: " +
                                            android.text.format.Formatter.formatShortFileSize(context, memory.availableBytes) +
                                            " из " + android.text.format.Formatter.formatShortFileSize(context, memory.totalBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "Свободная память меняется в реальном времени вместе с нагрузкой вашего устройства.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!memory.canLoad) {
                                    Text(memory.explanation, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                }
                                if (!modelParams.automaticMemory && memory.canLoad &&
                                    memory.maximumContext < modelParams.contextSize) {
                                    Text("Выбранный контекст превышает текущую оценку памяти: ${memory.maximumContext} токенов.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (editingProfile == ModelProfile.CHAT) {
                            ChatHistorySettings(chatHistoryPolicy, onChatHistoryPolicyChange,
                                automaticMemory = modelParams.automaticMemory)
                        }
                        ModelSettingBlock {
                            SettingSlider(
                                label = "Temperature: ${String.format("%.2f", modelParams.temperature)}",
                                value = modelParams.temperature,
                                onValueChange = { value -> modelSettings.update { it.copy(temperature = value) } },
                                valueRange = 0f..2f,
                                defaultValue = defaults.temperature,
                                defaultValueDecimals = 2,
                                resetContentDescription = "Сбросить Temperature по умолчанию",
                            )
                            Text("Фантазия. Чем больше значение, тем креативнее ответ. Чем меньше значение, ответ более точен.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ModelSettingBlock {
                            SettingSlider(
                                label = "Top P: ${String.format("%.2f", modelParams.topP)}",
                                value = modelParams.topP,
                                onValueChange = { value -> modelSettings.update { it.copy(topP = value) } },
                                valueRange = 0f..1f,
                                defaultValue = defaults.topP,
                                defaultValueDecimals = 2,
                                resetContentDescription = "Сбросить Top P по умолчанию",
                            )
                            Text("Выбор вариантов. Чем больше значение, тем шире выбор вариантов продолжения ответа. Чем меньше значение, тем меньше наиболее вероятных вариантов.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        ModelSettingBlock {
                            SettingSlider(
                                label = "Top K: ${modelParams.topK}",
                                value = modelParams.topK.toFloat(),
                                onValueChange = { value -> modelSettings.update { it.copy(topK = value.roundToInt()) } },
                                valueRange = GenerationParams.MIN_TOP_K.toFloat()..GenerationParams.MAX_TOP_K.toFloat(),
                                steps = GenerationParams.MAX_TOP_K - GenerationParams.MIN_TOP_K - 1,
                                defaultValue = defaults.topK.toFloat(),
                                resetContentDescription = "Сбросить Top K по умолчанию",
                            )
                            Text("Лимит вариантов. Задаёт максимальное количество наиболее вероятных вариантов продолжения ответа. Чем больше значение, тем шире выбор. При значении 1 модель выбирает только самый вероятный вариант.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        ModelSettingBlock {
                            SettingSlider(
                                label = "Repeat Penalty: ${String.format("%.2f", modelParams.repeatPenalty)}",
                                value = modelParams.repeatPenalty,
                                onValueChange = { value -> modelSettings.update { it.copy(repeatPenalty = value) } },
                                valueRange = 1f..2f,
                                defaultValue = defaults.repeatPenalty,
                                defaultValueDecimals = 2,
                                resetContentDescription = "Сбросить Repeat Penalty по умолчанию",
                            )
                            Text("Повторы слов. Значение 1 отключает штраф за повторы. Значения выше 1 уменьшают вероятность повторения уже использованных слов. Чем больше значение, тем сильнее штраф.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        ModelSettingBlock {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Потоки CPU")
                                    Text(
                                        if (modelParams.cpuThreadsAuto) "Режим: Авто" else "Режим: Вручную",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Switch(
                                    checked = modelParams.cpuThreadsAuto,
                                    onCheckedChange = { enabled -> modelSettings.update { it.copy(cpuThreadsAuto = enabled) } },
                                    modifier = Modifier.semantics { contentDescription = "Подбирать число потоков CPU автоматически" },
                                )
                            }
                            val availableCpuProcessors = CpuThreadSettings.availableProcessors
                            val automaticCpuThreads = CpuThreadSettings.automaticThreadCount()
                            SettingSlider(
                                label = "Число потоков: ${modelParams.effectiveCpuThreads()}",
                                value = modelParams.effectiveCpuThreads().toFloat(),
                                onValueChange = { value -> modelSettings.update { it.copy(cpuThreads = value.roundToInt()) } },
                                valueRange = 1f..availableCpuProcessors.toFloat(),
                                steps = (availableCpuProcessors - 2).coerceAtLeast(0),
                                enabled = !modelParams.cpuThreadsAuto && availableCpuProcessors > 1,
                                defaultValue = automaticCpuThreads.toFloat(),
                                defaultValueText = "$automaticCpuThreads (Авто)",
                            )
                            Text(
                                "Доступно процессоров: $availableCpuProcessors. Число вычислительных потоков CPU " +
                                    "при генерации ответа. Новое значение применяется перед следующим запросом.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                SettingsSection(title = "Экран") {
                    ScreenSettingsControls(
                        preferences = screenPreferences,
                        onOrientationLockedChange = onOrientationLockedChange,
                        onOrientationChange = onScreenOrientationChange,
                        onProximityScreenOffChange = onProximityScreenOffChange,
                    )
                }

                SettingsSection(title = "Даты и время") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Скрывать текущий месяц")
                            Text(
                                "Скрывать месяц в датах текущего месяца и года.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hideCurrentMonth,
                            onCheckedChange = onHideCurrentMonthChange,
                            modifier = Modifier.semantics { contentDescription = "Скрывать текущий месяц" },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Скрывать текущий год")
                            Text(
                                "Скрывать текущий год в датах.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hideCurrentYear,
                            onCheckedChange = onHideCurrentYearChange,
                            modifier = Modifier.semantics { contentDescription = "Скрывать текущий год" },
                        )
                    }
                }

                SettingsSection(title = "Часовые пояса") {
                    CalendarTimeModeSettings()
                }

                SettingsSection(title = "Чат") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Мягкое появление ответа")
                            Text(
                                "Показывать ответ словами с плавной анимацией",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = smoothResponse,
                            onCheckedChange = {
                                smoothResponse = it
                                onSmoothResponseChange(it)
                            },
                        )
                    }
                }

                SettingsSection(title = "Чат календаря") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Включить реплику модели при ответе")
                            Text(
                                "Показывать реплику отдельной карточкой перед черновиком события",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = calendarModelReplyEnabled,
                            onCheckedChange = onCalendarModelReplyChange,
                            modifier = Modifier.semantics {
                                contentDescription = "Включить реплику модели при ответе"
                            },
                        )
                    }
                }

                SettingsSection(title = "Голос") {
                    BackgroundPowerSettings()
                    AudioSettingsSection(keywordControls)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Режим диалога")
                            Text(
                                "После озвучивания автоматически включать микрофон для следующей реплики",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = dialogueMode,
                            onCheckedChange = {
                                dialogueMode = it
                                onDialogueModeChange(it)
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Автовоспроизведение")
                            Text(
                                "Автоматически озвучивать каждый ответ ассистента",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = autoPlayback,
                            onCheckedChange = {
                                autoPlayback = it
                                onAutoPlaybackChange(it)
                            },
                        )
                    }

                    SettingSlider(
                        label = "Скорость речи: ${String.format("%.2f", selectedSpeechRate)}",
                        value = selectedSpeechRate,
                        onValueChange = {
                            selectedSpeechRate = SpeechRate.normalize(it)
                            onSpeechRateChange(selectedSpeechRate)
                        },
                        valueRange = SpeechRate.MINIMUM..SpeechRate.MAXIMUM,
                        steps = 9,
                    )
                }

                SettingsSection(title = "Конференции") {
                    ConferenceAudioSettings()
                }

            }
        }
    }
}

@Composable
private fun ModelSettingsWindow(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // Keep expanded sections with the parent screen when the dialog window is recreated.
    val sections = rememberSaveableStateHolder()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        sections.SaveableStateProvider("settings", content)
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SettingsSection(title, expanded, { expanded = it }, content)
}

@Composable
private fun SettingsSection(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "Свернуть" else "Развернуть",
                ) { onExpandedChange(!expanded) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Раздел раскрыт" else "Раздел свёрнут",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    // Preserve the original dialog background inside expanded sections.
                    .background(CardDefaults.cardColors().containerColor, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun LastModelRequestBlock(lastRequest: com.example.aiassistent1.domain.model.AutomaticGenerationState?) {
    ModelSettingBlock {
        lastRequest?.takeIf { it.stopReason != null || it.requestRejected }?.let { actual ->
            val taskName = when (actual.task) {
                com.example.aiassistent1.domain.model.GenerationTask.CALENDAR -> "Календарь"
                com.example.aiassistent1.domain.model.GenerationTask.CHAT -> "Чат"
                com.example.aiassistent1.domain.model.GenerationTask.SUMMARY -> "Выжимка"
            }
            Text(
                "Последний запрос · $taskName · ${if (actual.automaticMemory) "авто" else "вручную"}\n" +
                    "Контекст: ${actual.contextSize} · вход: ${actual.promptTokens} · пакет: ${actual.batchSize} токенов\n" +
                    "Доступно под ответ: ${actual.availableAnswerTokens} · создано: ${actual.generatedTokens} токенов" +
                    (if (actual.automaticMemory) "" else "\nВыбранный лимит ответа: ${actual.initialAnswerReserve} токенов") +
                    (if (actual.requestRejected) "\nЗапрос не поместился в выбранный контекст." else ""),
                style = MaterialTheme.typography.bodySmall,
            )
        } ?: Text("Данные последнего запроса появятся здесь после его завершения",
            style = MaterialTheme.typography.bodySmall)
    }
}

// RAM warnings can appear or disappear on resume. Only compensate when the whole block
// was already above the viewport. The scroll range may already have clamped the old offset.
private fun preservePositionBelowMemory(scroll: ScrollState): Modifier {
    var heightAbove = 0
    var previousOffset = 0
    return Modifier.onGloballyPositioned { block ->
        val height = block.size.height
        if (heightAbove > 0 && height != heightAbove && !scroll.isScrollInProgress) {
            val target = previousOffset + height - heightAbove
            scroll.dispatchRawDelta((target - scroll.value).toFloat())
        }
        heightAbove = if (block.positionInRoot().y < 0 && block.boundsInRoot().isEmpty) height else 0
        previousOffset = scroll.value
    }
}

@Composable
private fun ModelSettingBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SettingSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    defaultValue: Float? = null,
    defaultValueDecimals: Int = 0,
    defaultValueText: String? = null,
    enabled: Boolean = true,
    resetContentDescription: String? = null,
) {
    val markerColor = MaterialTheme.colorScheme.onSurface
    val markerOutline = MaterialTheme.colorScheme.surface
    Column {
        Text(text = label, style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = if (defaultValue != null) Modifier.semantics {
                contentDescription = label
            } else Modifier,
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    enabled = enabled,
                    modifier = if (defaultValue == null) Modifier else Modifier.drawWithContent {
                        drawContent()
                        val range = valueRange.endInclusive - valueRange.start
                        // A device with one available CPU has a single, disabled slider position.
                        val fraction = if (range > 0f) (defaultValue - valueRange.start) / range else 0f
                        // Only interior discrete ticks are inset by the rounded corners.
                        val corner = if (steps > 0 && fraction > 0f && fraction < 1f) size.height / 2f else 0f
                        val position = corner + (size.width - 2f * corner) * fraction
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - position else position
                        val start = Offset(x, -2.dp.toPx())
                        val end = Offset(x, size.height + 2.dp.toPx())
                        drawLine(markerOutline, start, end, strokeWidth = 4.dp.toPx())
                        drawLine(markerColor, start, end, strokeWidth = 2.dp.toPx())
                    },
                )
            },
        )
        if (defaultValue != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "По умолчанию: ${defaultValueText ?: String.format(java.util.Locale.ROOT, "%.${defaultValueDecimals}f", defaultValue)}",
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (resetContentDescription != null) {
                    IconButton(
                        onClick = { onValueChange(defaultValue) },
                        enabled = enabled,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = resetContentDescription,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                                .padding(6.dp)
                                .size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun ModelState.label(): String = when (this) {
    ModelState.Unloaded -> "Модель загружена"
    ModelState.Loading -> "Загрузка модели"
    ModelState.Ready -> "Модель готова"
    is ModelState.Error -> "Ошибка: ${this.message}"
    is ModelState.Importing -> "Импорт..."
}
