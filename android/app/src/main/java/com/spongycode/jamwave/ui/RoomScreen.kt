package com.spongycode.jamwave.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.spongycode.jamwave.data.DeepLinkParser
import com.spongycode.jamwave.data.Thumbnails
import com.spongycode.jamwave.data.ImportedPlaylist
import com.spongycode.jamwave.data.LyricLine
import com.spongycode.jamwave.data.LyricsRepository
import com.spongycode.jamwave.data.MemberDto
import com.spongycode.jamwave.data.OutgoingAddTracks
import com.spongycode.jamwave.data.PlaylistLinkParser
import com.spongycode.jamwave.data.SearchFilter
import com.spongycode.jamwave.data.TrackDto
import com.spongycode.jamwave.playback.ConnectionState
import com.spongycode.jamwave.playback.JamWaveCoordinator
import com.spongycode.jamwave.playback.JamWaveUiState
import com.spongycode.jamwave.playback.PlaylistImportState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RoomScreen(
    uiState: JamWaveUiState,
    onLeave: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var activeSnackbarJob by remember { mutableStateOf<Job?>(null) }
    var searchExpanded by remember { mutableStateOf(false) }
    // Saved chip of the search overlay; hoisted so Up Next / the empty room can open on it.
    var savedTabSelected by rememberSaveable { mutableStateOf(false) }
    var renameDialogOpen by remember { mutableStateOf(false) }
    var shareDialogOpen by remember { mutableStateOf(false) }
    var saveQueueDialogOpen by remember { mutableStateOf(false) }
    var themeDialogOpen by remember { mutableStateOf(false) }
    var listenersSheetOpen by remember { mutableStateOf(false) }
    var sleepSheetOpen by remember { mutableStateOf(false) }
    var lyricsVisible by remember { mutableStateOf(true) }
    var lyricsFullscreen by remember { mutableStateOf(false) }
    var searchInput by remember { mutableStateOf(uiState.searchQuery) }
    var queuedRecently by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(uiState.roomCode) {
        shareDialogOpen = false
        renameDialogOpen = false
        saveQueueDialogOpen = false
        listenersSheetOpen = false
        sleepSheetOpen = false
        searchExpanded = false
        lyricsFullscreen = false
    }

    val currentTrack = uiState.roomState?.currentTrack
    LaunchedEffect(lyricsVisible, lyricsFullscreen, currentTrack?.queueItemId) {
        if (currentTrack == null) {
            lyricsFullscreen = false
            JamWaveCoordinator.ensureLyricsLoaded(null)
        } else if (lyricsVisible || lyricsFullscreen) {
            JamWaveCoordinator.ensureLyricsLoaded(currentTrack)
        }
    }

    fun showStyledToast(
        message: String,
        actionLabel: String? = null,
        timeoutMs: Long = 2400L,
        onAction: (() -> Unit)? = null,
    ) {
        activeSnackbarJob?.cancel()
        snackbarHostState.currentSnackbarData?.dismiss()
        activeSnackbarJob = coroutineScope.launch {
            val result = withTimeoutOrNull(timeoutMs) {
                snackbarHostState.showSnackbar(
                    message = message,
                    actionLabel = actionLabel,
                    duration = SnackbarDuration.Indefinite,
                )
            }
            if (result == SnackbarResult.ActionPerformed) {
                onAction?.invoke()
            } else {
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        }
    }

    LaunchedEffect(Unit) {
        JamWaveCoordinator.toastEvents.collect { msg ->
            showStyledToast(message = msg)
        }
    }

    LaunchedEffect(Unit) {
        JamWaveCoordinator.undoDeleteEvents.collect { event ->
            showStyledToast(
                message = "Removed ${event.track.title}",
                actionLabel = "UNDO",
                timeoutMs = 4000L,
                onAction = { JamWaveCoordinator.undoRemoveTrack(event) },
            )
        }
    }

    BackHandler(enabled = searchExpanded) {
        focusManager.clearFocus()
        searchExpanded = false
    }

    BackHandler(enabled = lyricsFullscreen && !searchExpanded) {
        lyricsFullscreen = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AtmosphericOledBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoomTopBar(
                uiState = uiState,
                onShareClick = { shareDialogOpen = true },
                onListenersClick = { listenersSheetOpen = true },
                onSleepClick = { sleepSheetOpen = true },
                onThemeClick = { themeDialogOpen = true },
                onLeave = onLeave,
            )

            ListenersStrip(
                members = uiState.roomState?.members.orEmpty(),
                selfClientId = JamWaveCoordinator.clientId,
                roomCode = uiState.roomCode,
                activeQueueItemId = currentTrack?.queueItemId,
                transientErrorOrNotice = resolveTransientNotice(uiState),
                isError = uiState.audioLoadError != null || uiState.connectionError != null,
            )

            PlayerStage(
                uiState = uiState,
                lyricsVisible = lyricsVisible,
                onToggleLyrics = { lyricsVisible = !lyricsVisible },
            )

            AnimatedVisibility(visible = lyricsVisible && currentTrack != null) {
                InlineLyricsCard(
                    uiState = uiState,
                    onSeekToMs = { posMs -> JamWaveCoordinator.commitSeek(posMs) },
                    onSyncToLine = { line ->
                        val offset = JamWaveCoordinator.syncLyricsToLine(line)
                        showStyledToast(message = "Lyrics synced (${formatOffsetLabel(offset)})")
                    },
                    onExpand = { lyricsFullscreen = true },
                    onHide = { lyricsVisible = false },
                )
            }

            // Spacious search pill — tapping expands full-screen search overlay
            SearchLauncherPill(
                query = searchInput,
                onClick = {
                    savedTabSelected = false
                    searchExpanded = true
                },
            )

            UpNextQueueList(
                queue = uiState.roomState?.queue.orEmpty(),
                activeQueueItemId = currentTrack?.queueItemId,
                suggestions = uiState.effectiveSuggestions,
                autoplayEnabled = uiState.effectiveAutoplay,
                isLoadingSuggestions = uiState.isLoadingSuggestions,
                onToggleAutoplay = { enabled -> JamWaveCoordinator.setAutoplay(enabled) },
                onQueueSuggestion = { track -> JamWaveCoordinator.promoteSuggestion(track, playNow = false) },
                onPlayNextSuggestion = { track -> JamWaveCoordinator.playNext(track) },
                onPlaySuggestion = { track -> JamWaveCoordinator.promoteSuggestion(track, playNow = true) },
                onDismissSuggestion = { track -> JamWaveCoordinator.dismissSuggestion(track) },
                onSelect = { JamWaveCoordinator.selectTrack(it.queueItemId) },
                onRemove = { JamWaveCoordinator.removeTrack(it.queueItemId) },
                onMove = { queueItemId, toIndex -> JamWaveCoordinator.moveTrack(queueItemId, toIndex) },
                onSaveQueue = { saveQueueDialogOpen = true },
                hasSavedPlaylists = uiState.savedPlaylists.isNotEmpty() || uiState.likedSongs.isNotEmpty(),
                likedVideoIds = uiState.likedSongs.mapTo(HashSet()) { it.videoId },
                onToggleLike = { track -> JamWaveCoordinator.toggleLike(track) },
                onOpenSavedPlaylists = {
                    savedTabSelected = true
                    searchExpanded = true
                    JamWaveCoordinator.searchSongs(searchInput, immediate = true, offline = true)
                },
                modifier = Modifier.weight(1f),
            )
        }

        AnimatedVisibility(
            visible = lyricsFullscreen && currentTrack != null,
            enter = fadeIn() + slideInVertically { it / 12 },
            exit = fadeOut() + slideOutVertically { it / 12 },
        ) {
            FullScreenLyricsOverlay(
                uiState = uiState,
                onSeekToMs = { posMs -> JamWaveCoordinator.commitSeek(posMs) },
                onSyncToLine = { line ->
                    val offset = JamWaveCoordinator.syncLyricsToLine(line)
                    showStyledToast(message = "Lyrics synced (${formatOffsetLabel(offset)})")
                },
                onAdjustOffset = { deltaMs -> JamWaveCoordinator.adjustLyricsOffset(deltaMs) },
                onResetOffset = { JamWaveCoordinator.resetLyricsOffset() },
                onTogglePlayPause = { JamWaveCoordinator.togglePlayPause() },
                onSeekByDelta = { deltaMs -> JamWaveCoordinator.seekByDelta(deltaMs) },
                onClose = { lyricsFullscreen = false },
            )
        }

        AnimatedVisibility(
            visible = searchExpanded,
            enter = fadeIn() + slideInVertically { it / 12 },
            exit = fadeOut() + slideOutVertically { it / 12 },
        ) {
            FullScreenSearchOverlay(
                query = searchInput,
                uiState = uiState,
                queuedVideoIds = queuedRecently,
                savedTab = savedTabSelected,
                onSelectFilter = { filter ->
                    val wasSaved = savedTabSelected
                    savedTabSelected = false
                    JamWaveCoordinator.setSearchFilter(filter, force = wasSaved)
                },
                onSelectSaved = {
                    savedTabSelected = true
                    JamWaveCoordinator.searchSongs(searchInput, immediate = true, offline = true)
                },
                onQueryChange = { newText ->
                    searchInput = newText
                    JamWaveCoordinator.searchSongs(newText, immediate = false, offline = savedTabSelected)
                },
                onImmediateSearch = {
                    focusManager.clearFocus()
                    JamWaveCoordinator.searchSongs(searchInput, immediate = true, offline = savedTabSelected)
                },
                onClear = {
                    searchInput = ""
                    JamWaveCoordinator.searchSongs("", immediate = true, offline = savedTabSelected)
                },
                onClose = {
                    focusManager.clearFocus()
                    searchExpanded = false
                },
                onQueue = { track ->
                    queuedRecently = queuedRecently + track.videoId
                    JamWaveCoordinator.addTrack(track, playNow = false)
                },
                onPlayNext = { track ->
                    queuedRecently = queuedRecently + track.videoId
                    JamWaveCoordinator.playNext(track)
                },
                onPlayNow = { track ->
                    JamWaveCoordinator.addTrack(track, playNow = true)
                    searchInput = ""
                    JamWaveCoordinator.searchSongs("", immediate = true)
                    focusManager.clearFocus()
                    searchExpanded = false
                },
                onAddPlaylist = { tracks, mode, label ->
                    val ordered = if (mode == PlaylistAddMode.SHUFFLE_IN) tracks.shuffled() else tracks
                    val position = if (mode == PlaylistAddMode.PLAY_NEXT) {
                        OutgoingAddTracks.POSITION_NEXT
                    } else {
                        OutgoingAddTracks.POSITION_END
                    }
                    val sent = JamWaveCoordinator.addTracks(ordered, position = position, label = label)
                    if (sent > 0) {
                        searchInput = ""
                        JamWaveCoordinator.searchSongs("", immediate = true)
                        focusManager.clearFocus()
                        searchExpanded = false
                        val where = if (mode == PlaylistAddMode.PLAY_NEXT) "to play next" else "to the queue"
                        showStyledToast(message = "Added ${trackCountLabel(sent)} $where")
                    } else {
                        showStyledToast(message = "Couldn't add tracks. Check your connection.")
                    }
                },
                onSaveImported = { playlist ->
                    JamWaveCoordinator.saveImportedPlaylist(playlist) {
                        showStyledToast(message = "Saved to My playlists")
                    }
                },
                onToast = { msg -> showStyledToast(message = msg) },
            )
        }

        if (shareDialogOpen) {
            val inviteUrl = DeepLinkParser.buildShareInviteUrl(
                serverUrl = uiState.serverUrl,
                roomCode = uiState.roomCode,
                webBaseUrl = com.spongycode.jamwave.BuildConfig.DEFAULT_WEB_URL,
            )
            ShareRoomDialog(
                roomCode = uiState.roomCode,
                inviteUrl = inviteUrl,
                onDismiss = { shareDialogOpen = false },
                onCopyCode = {
                    copyRoomCode(context, uiState.roomCode)
                    shareDialogOpen = false
                    showStyledToast(message = "Copied room code ${uiState.roomCode}")
                },
                onShareLink = {
                    shareDialogOpen = false
                    shareRoomInvite(context, uiState.roomCode, inviteUrl)
                },
            )
        }

        if (saveQueueDialogOpen) {
            val defaultName = remember(uiState.roomCode) {
                val date = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date())
                "Room ${uiState.roomCode} · $date"
            }
            PlaylistNameDialog(
                title = "Save queue as playlist",
                initialName = defaultName,
                confirmLabel = "Save",
                onDismiss = { saveQueueDialogOpen = false },
                onConfirm = { name ->
                    saveQueueDialogOpen = false
                    JamWaveCoordinator.saveQueueAsPlaylist(name) { saved ->
                        showStyledToast(message = "Saved ${saved.name} (${trackCountLabel(saved.tracks.size)})")
                    }
                },
            )
        }

        if (renameDialogOpen) {
            RenameDialog(
                currentName = uiState.displayName,
                onDismiss = { renameDialogOpen = false },
                onSave = { newName ->
                    val clean = newName.trim().take(32)
                    val changed = clean.isNotEmpty() && clean != uiState.displayName
                    if (changed) {
                        JamWaveCoordinator.renameInRoom(clean)
                    }
                    renameDialogOpen = false
                    if (changed) {
                        showStyledToast(message = "Renamed to $clean")
                    }
                },
            )
        }

        if (listenersSheetOpen) {
            ListenersBottomSheet(
                members = uiState.roomState?.members.orEmpty(),
                selfClientId = JamWaveCoordinator.clientId,
                displayName = uiState.displayName,
                activeQueueItemId = currentTrack?.queueItemId,
                onRenameClick = {
                    listenersSheetOpen = false
                    renameDialogOpen = true
                },
                onDismiss = { listenersSheetOpen = false },
            )
        }

        if (sleepSheetOpen) {
            SleepTimerBottomSheet(
                sleepTimerEndMs = uiState.sleepTimerEndMs,
                sleepAfterTrack = uiState.sleepAfterTrack,
                onSelect = { minutes, afterTrack ->
                    JamWaveCoordinator.setSleepTimer(minutes, afterTrack)
                    sleepSheetOpen = false
                },
                onDismiss = { sleepSheetOpen = false },
            )
        }

        if (themeDialogOpen) {
            ThemePickerDialog(
                themePreference = uiState.themePreference,
                themeStyle = uiState.themeStyle,
                onSelectPreference = { JamWaveCoordinator.setThemePreference(it) },
                onSelectStyle = { JamWaveCoordinator.setThemeStyle(it) },
                onDismiss = { themeDialogOpen = false },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) { data ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CardElevated,
                border = BorderStroke(1.dp, BorderSubtle),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = if (data.visuals.actionLabel != null) 6.dp else 16.dp,
                            top = 12.dp,
                            bottom = 12.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = data.visuals.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    data.visuals.actionLabel?.let { label ->
                        TextButton(onClick = { data.performAction() }) {
                            Text(
                                text = label,
                                color = SyncMint,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchLauncherPill(
    query: String,
    onClick: () -> Unit,
) {
    Surface(
        color = CardDark,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Open search",
                tint = AccentSoft,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = if (query.isBlank()) "Search any song, artist..." else query,
                style = MaterialTheme.typography.bodyMedium,
                color = if (query.isBlank()) TextMuted else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FullScreenSearchOverlay(
    query: String,
    uiState: JamWaveUiState,
    queuedVideoIds: Set<String>,
    savedTab: Boolean,
    onSelectFilter: (SearchFilter) -> Unit,
    onSelectSaved: () -> Unit,
    onQueryChange: (String) -> Unit,
    onImmediateSearch: () -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    onQueue: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onPlayNow: (TrackDto) -> Unit,
    onAddPlaylist: (tracks: List<TrackDto>, mode: PlaylistAddMode, label: String) -> Unit,
    onSaveImported: (ImportedPlaylist) -> Unit,
    onToast: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val isPlaylistLink = remember(query) { PlaylistLinkParser.parse(query) != null }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = CardDark,
                shape = CircleShape,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.clip(CircleShape).clickable(onClick = onClose),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to room",
                    tint = TextPrimary,
                    modifier = Modifier
                        .padding(11.dp)
                        .size(20.dp),
                )
            }

            Surface(
                color = CardDark,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.45f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AccentSoft,
                        modifier = Modifier.size(19.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = when {
                                    savedTab -> "Paste a playlist link"
                                    uiState.searchFilter == SearchFilter.PLAYLISTS -> "Search playlists, or paste a link"
                                    else -> "Search songs, or paste a playlist link"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            cursorBrush = SolidColor(AccentSoft),
                            textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onImmediateSearch() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }

                    // Keep slot dimensions fixed so showing/hiding Clear never shifts bar height.
                    Box(
                        modifier = Modifier.size(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (query.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = TextMuted,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onClear)
                                    .padding(4.dp),
                            )
                        }
                    }
                }
            }
        }

        // Songs · Videos · Playlists · Saved. Scrolls sideways if large font scale overflows 360dp.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SearchFilter.entries.forEach { filter ->
                SearchTabChip(
                    label = filter.label,
                    selected = !savedTab && uiState.searchFilter == filter,
                    onClick = { onSelectFilter(filter) },
                )
            }
            SearchTabChip(
                label = "Saved",
                selected = savedTab,
                onClick = onSelectSaved,
            )
        }

        if (uiState.isSearching && !savedTab) {
            LinearProgressIndicator(
                color = AccentViolet,
                trackColor = CardElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(CircleShape),
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isPlaylistLink -> ImportPlaylistPane(
                    state = uiState.playlistImport,
                    onAdd = onAddPlaylist,
                    onSave = {
                        (uiState.playlistImport as? PlaylistImportState.Loaded)?.let {
                            onSaveImported(it.playlist)
                        }
                    },
                    onRetry = { JamWaveCoordinator.retryPlaylistImport() },
                )
                savedTab -> SavedPlaylistsPane(
                    playlists = uiState.savedPlaylists,
                    likedSongs = uiState.likedSongs,
                    onAdd = onAddPlaylist,
                    onToggleLike = { track -> JamWaveCoordinator.toggleLike(track) },
                    onQueueTrack = { track -> JamWaveCoordinator.addTrack(track, playNow = false) },
                    onPlayNextTrack = { track -> JamWaveCoordinator.playNext(track) },
                    onRename = { id, name -> JamWaveCoordinator.renameSavedPlaylist(id, name) },
                    onDelete = { id ->
                        JamWaveCoordinator.deleteSavedPlaylist(id)
                        onToast("Playlist deleted")
                    },
                )
                uiState.searchFilter == SearchFilter.PLAYLISTS &&
                    uiState.playlistImportFromSearch &&
                    uiState.playlistImport != PlaylistImportState.Idle -> ImportPlaylistPane(
                    state = uiState.playlistImport,
                    onAdd = onAddPlaylist,
                    onSave = {
                        (uiState.playlistImport as? PlaylistImportState.Loaded)?.let {
                            onSaveImported(it.playlist)
                        }
                    },
                    onRetry = { JamWaveCoordinator.retryPlaylistImport() },
                    onBackToResults = { JamWaveCoordinator.clearPlaylistImport() },
                )
                uiState.searchFilter == SearchFilter.PLAYLISTS -> PlaylistSearchResultsPane(
                    query = query,
                    results = uiState.playlistResults,
                    isSearching = uiState.isSearching,
                    error = uiState.searchError,
                    onOpen = { result -> JamWaveCoordinator.openPlaylistSearchResult(result) },
                )
                else -> SearchResultsList(
                    query = query,
                    uiState = uiState,
                    queuedVideoIds = queuedVideoIds,
                    onQueue = onQueue,
                    onPlayNext = onPlayNext,
                    onPlayNow = onPlayNow,
                )
            }
        }

        // Keep a slim mini-player anchored at the bottom while searching
        uiState.roomState?.currentTrack?.let { active ->
            Surface(
                color = CardDark,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClose),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AsyncImage(
                        model = Thumbnails.safeUrl(active.thumbnailUrl, active.videoId),
                        contentDescription = active.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CardElevated),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = active.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = active.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { JamWaveCoordinator.togglePlayPause() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (uiState.roomState.status == "PLAYING") {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = "Play or Pause",
                            tint = TextPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) AccentViolet.copy(alpha = 0.22f) else CardDark,
        shape = CircleShape,
        border = BorderStroke(
            1.dp,
            if (selected) AccentViolet else BorderSubtle,
        ),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) AccentSoft else TextMuted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun RoomTopBar(
    uiState: JamWaveUiState,
    onShareClick: () -> Unit,
    onListenersClick: () -> Unit,
    onSleepClick: () -> Unit,
    onThemeClick: () -> Unit,
    onLeave: () -> Unit,
) {
    val memberCount = (uiState.roomState?.members?.size ?: 0).coerceAtLeast(1)
    val sleepActive = uiState.sleepTimerEndMs != null || uiState.sleepAfterTrack
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                color = CardDark,
                shape = CircleShape,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onShareClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = uiState.roomCode,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                        color = TextPrimary,
                    )
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share room",
                        tint = TextMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            val isPublic = uiState.roomState?.isPublic == true
            if (uiState.isRoomHost || isPublic) {
                Surface(
                    color = if (isPublic) AccentViolet.copy(alpha = 0.18f) else CardDark,
                    shape = CircleShape,
                    modifier = if (uiState.isRoomHost) {
                        Modifier
                            .clip(CircleShape)
                            .clickable { JamWaveCoordinator.toggleRoomPublic() }
                    } else {
                        Modifier
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
                            contentDescription = if (isPublic) "Public room" else "Private room",
                            tint = if (isPublic) AccentSoft else TextMuted,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (isPublic) "Public" else "Private",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPublic) AccentSoft else TextMuted,
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val dotColor = when {
                uiState.connectionState == ConnectionState.CONNECTING -> WarnAmber
                uiState.connectionState == ConnectionState.DISCONNECTED -> DangerRose
                uiState.clockSynced -> SyncMint
                else -> WarnAmber
            }

            Surface(
                color = CardDark,
                shape = CircleShape,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onListenersClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = "Listeners",
                        tint = TextMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = memberCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                }
            }

            IconButton(onClick = onSleepClick) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = "Sleep timer",
                    tint = if (sleepActive) AccentSoft else TextMuted,
                )
            }

            IconButton(onClick = onThemeClick) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = "Appearance and theme",
                    tint = TextMuted,
                )
            }

            IconButton(onClick = onLeave) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                    contentDescription = "Leave room",
                    tint = TextMuted,
                )
            }
        }
    }
}

@Composable
private fun ListenersStrip(
    members: List<MemberDto>,
    selfClientId: String,
    roomCode: String,
    activeQueueItemId: String?,
    transientErrorOrNotice: String?,
    isError: Boolean,
) {
    val otherCount = remember(members, selfClientId) {
        members.count { it.clientId != selfClientId }
    }
    val message = when {
        transientErrorOrNotice != null -> transientErrorOrNotice
        otherCount == 0 -> "Only you here • tap $roomCode to invite"
        else -> null
    }
    if (message != null) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = if (transientErrorOrNotice != null && isError) DangerRose else TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun PlayerStage(
    uiState: JamWaveUiState,
    lyricsVisible: Boolean,
    onToggleLyrics: () -> Unit,
) {
    val room = uiState.roomState
    val track = room?.currentTrack
    val durationMs = (uiState.localPlayerDurationMs.takeIf { it > 0L } ?: track?.durationMs ?: 0L)
        .coerceAtLeast(1L)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val displayedPosMs = if (isDragging) {
        (dragFraction * durationMs).toLong()
    } else {
        uiState.localPlayerPositionMs.coerceIn(0L, durationMs)
    }
    val progress = if (isDragging) {
        dragFraction
    } else {
        (displayedPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    Surface(
        color = CardDark,
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (track != null) {
                AsyncImage(
                    model = Thumbnails.safeUrl(track.thumbnailUrl, track.videoId),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            alpha = 0.36f
                            scaleX = 1.15f
                            scaleY = 1.15f
                        }
                        .blur(44.dp),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(CardDark.copy(alpha = 0.72f)),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    color = CardElevated,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(64.dp),
                ) {
                    if (track != null) {
                        AsyncImage(
                            model = Thumbnails.safeUrl(track.thumbnailUrl, track.videoId),
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track?.title ?: "Nothing playing",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "Search a song below to start",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (room?.status == "BUFFERING" || uiState.isBufferingAudio) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = WarnAmber,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Buffering & syncing...",
                                style = MaterialTheme.typography.labelSmall,
                                color = WarnAmber,
                            )
                        }
                    }
                }

                if (track != null) {
                    val isLiked = uiState.likedSongs.any { it.videoId == track.videoId }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = if (isLiked) DangerRose.copy(alpha = 0.16f) else CardElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = if (isLiked) "Remove from Liked Songs" else "Save to Liked Songs"
                                }
                                .clickable { JamWaveCoordinator.toggleLike(track) },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = null,
                                    tint = if (isLiked) DangerRose else TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Surface(
                            color = if (lyricsVisible) AccentViolet.copy(alpha = 0.2f) else CardElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = if (lyricsVisible) "Hide lyrics" else "Show lyrics"
                                }
                                .clickable(onClick = onToggleLyrics),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                SpotifyLyricsIcon(
                                    active = lyricsVisible,
                                    tint = if (lyricsVisible) AccentSoft else TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MinimalScrubber(
                    progress = progress,
                    enabled = track != null,
                    isPlaying = uiState.roomState?.status == "PLAYING",
                    isDragging = isDragging,
                    onScrubStart = { fraction ->
                        isDragging = true
                        dragFraction = fraction
                        JamWaveCoordinator.notifySeeking(true)
                    },
                    onScrubMove = { fraction ->
                        dragFraction = fraction
                    },
                    onScrubEnd = { fraction ->
                        isDragging = false
                        JamWaveCoordinator.commitSeek((fraction * durationMs).toLong())
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDuration(displayedPosMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (isDragging) AccentSoft else TextMuted,
                    )
                    Text(
                        text = formatDuration(track?.durationMs ?: 0L),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = TextMuted,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Surface(
                    color = CardElevated,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(enabled = track != null) {
                            JamWaveCoordinator.seekByDelta(-10_000L)
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "-10s",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (track != null) TextPrimary else TextMuted.copy(alpha = 0.4f),
                        )
                    }
                }

                IconButton(
                    onClick = { JamWaveCoordinator.prevTrack() },
                    enabled = track != null,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = if (track != null) TextPrimary else TextMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(25.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (track != null) TextPrimary else CardElevated)
                        .clickable(enabled = track != null) { JamWaveCoordinator.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (room?.status == "BUFFERING" && track != null) {
                        CircularProgressIndicator(
                            color = BgDark,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (room?.status == "PLAYING") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or Pause",
                            tint = if (track != null) BgDark else TextMuted,
                            modifier = Modifier.size(25.dp),
                        )
                    }
                }

                val canGoNext = room != null && (
                    room.trackIndex + 1 < room.queue.size ||
                        (uiState.effectiveAutoplay && uiState.effectiveSuggestions.isNotEmpty())
                    )
                IconButton(
                    onClick = { JamWaveCoordinator.nextTrack() },
                    enabled = canGoNext,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (canGoNext) TextPrimary else TextMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(25.dp),
                    )
                }

                Surface(
                    color = CardElevated,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(enabled = track != null) {
                            JamWaveCoordinator.seekByDelta(15_000L)
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "+15s",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (track != null) TextPrimary else TextMuted.copy(alpha = 0.4f),
                        )
                    }
                }
            }

            val reactionEmojis = uiState.roomState?.reactionEmojis.orEmpty()
            if (reactionEmojis.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    reactionEmojis.forEach { emoji ->
                        Surface(
                            color = CardElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { JamWaveCoordinator.sendReaction(emoji) },
                        ) {
                            Text(
                                text = emoji,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
            if (uiState.reactions.isNotEmpty()) {
                FloatingReactionsLayer(
                    reactions = uiState.reactions,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

@Composable
private fun FloatingReactionsLayer(
    reactions: List<com.spongycode.jamwave.playback.FloatingReaction>,
    modifier: Modifier = Modifier,
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .onSizeChanged { boxSize = it },
    ) {
        reactions.forEach { item ->
            key(item.id) {
                val progress = remember { Animatable(0f) }
                LaunchedEffect(item.id) {
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 2000, easing = LinearEasing),
                    )
                }
                val p = progress.value
                val alpha = when {
                    p < 0.15f -> p / 0.15f
                    p > 0.75f -> ((1f - p) / 0.25f).coerceIn(0f, 1f)
                    else -> 1f
                }
                val xPx = (boxSize.width * item.xFraction).roundToInt()
                val swayAmplitudePx = with(density) { item.swayAmplitudeDp.dp.toPx() }
                val swayPx = (kotlin.math.sin(p * Math.PI * 2.0 * item.swayCycles) * swayAmplitudePx * item.swayDirection).roundToInt()
                val startY = (boxSize.height * 0.72f)
                val yPx = (startY - p * boxSize.height * 0.62f).roundToInt()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset { IntOffset(x = (xPx + swayPx - 28).coerceAtLeast(0), y = yPx) }
                        .graphicsLayer { this.alpha = alpha },
                ) {
                    Text(text = item.emoji, fontSize = 26.sp)
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = CircleShape,
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalScrubber(
    progress: Float,
    enabled: Boolean,
    isPlaying: Boolean,
    isDragging: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    var activeDragFraction by remember { mutableFloatStateOf(progress) }
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubMove by rememberUpdatedState(onScrubMove)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val trackHeight by animateDpAsState(targetValue = if (isDragging) 6.dp else 3.dp, label = "trackHeight")
    val thumbRadius by animateDpAsState(targetValue = if (isDragging) 7.dp else 4.5.dp, label = "thumbRadius")
    val waveAmplitude by animateDpAsState(
        targetValue = if (isPlaying && !isDragging) 2.5.dp else 0.dp,
        label = "waveAmplitude",
    )
    val infiniteTransition = rememberInfiniteTransition(label = "scrubberWave")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                    currentOnScrubEnd(fraction)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val fraction = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        activeDragFraction = fraction
                        currentOnScrubStart(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        activeDragFraction = fraction
                        currentOnScrubMove(fraction)
                    },
                    onDragEnd = { currentOnScrubEnd(activeDragFraction) },
                    onDragCancel = { currentOnScrubEnd(activeDragFraction) },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val trackColor = BorderSubtle
        val accentStart = AccentViolet
        val accentEnd = AccentSoft
        val thumbColor = TextPrimary
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val h = trackHeight.toPx()
            val y = (size.height - h) / 2f
            val corner = CornerRadius(h / 2f, h / 2f)

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, y),
                size = Size(size.width, h),
                cornerRadius = corner,
            )

            val clamped = progress.coerceIn(0f, 1f)
            val fillWidth = (size.width * clamped).coerceAtLeast(0f)
            if (fillWidth > 0f) {
                val ampPx = waveAmplitude.toPx()
                val brush = Brush.horizontalGradient(listOf(accentStart, accentEnd))
                if (ampPx > 0.25f) {
                    val centerY = size.height / 2f
                    val wavelengthPx = 22.dp.toPx().coerceAtLeast(1f)
                    val stepPx = 3.dp.toPx().coerceAtLeast(1.5f)
                    val path = Path()
                    var x = 0f
                    while (x < fillWidth) {
                        val angle = (x / wavelengthPx) * (2f * Math.PI).toFloat() - wavePhase
                        val wy = centerY + kotlin.math.sin(angle) * ampPx
                        if (x == 0f) path.moveTo(x, wy) else path.lineTo(x, wy)
                        x += stepPx
                    }
                    val endAngle = (fillWidth / wavelengthPx) * (2f * Math.PI).toFloat() - wavePhase
                    path.lineTo(fillWidth, centerY + kotlin.math.sin(endAngle) * ampPx)
                    drawPath(
                        path = path,
                        brush = brush,
                        style = Stroke(width = h, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                } else {
                    drawRoundRect(
                        brush = brush,
                        topLeft = Offset(0f, y),
                        size = Size(fillWidth, h),
                        cornerRadius = corner,
                    )
                }
            }

            if (enabled) {
                val radiusPx = thumbRadius.toPx()
                val cx = fillWidth.coerceIn(radiusPx, (size.width - radiusPx).coerceAtLeast(radiusPx))
                drawCircle(
                    color = thumbColor,
                    radius = radiusPx,
                    center = Offset(cx, size.height / 2f),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextQueueList(
    queue: List<TrackDto>,
    activeQueueItemId: String?,
    suggestions: List<TrackDto>,
    autoplayEnabled: Boolean,
    isLoadingSuggestions: Boolean,
    onToggleAutoplay: (Boolean) -> Unit,
    onQueueSuggestion: (TrackDto) -> Unit,
    onPlayNextSuggestion: (TrackDto) -> Unit,
    onPlaySuggestion: (TrackDto) -> Unit,
    onDismissSuggestion: (TrackDto) -> Unit,
    onSelect: (TrackDto) -> Unit,
    onRemove: (TrackDto) -> Unit,
    onMove: (queueItemId: String, toIndex: Int) -> Unit,
    onSaveQueue: () -> Unit,
    hasSavedPlaylists: Boolean,
    likedVideoIds: Set<String>,
    onToggleLike: (TrackDto) -> Unit,
    onOpenSavedPlaylists: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var displayQueue by remember { mutableStateOf(queue) }
    var draggingItemId by remember { mutableStateOf<String?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
    var dragInitialIndex by remember { mutableIntStateOf(-1) }
    var dragCurrentIndex by remember { mutableIntStateOf(-1) }
    var autoScrollVelocity by remember { mutableFloatStateOf(0f) }

    val latestOnMove by rememberUpdatedState(onMove)
    val latestHaptic by rememberUpdatedState(haptic)

    fun trySwapDraggedItem() {
        val activeId = draggingItemId ?: return
        val visible = listState.layoutInfo.visibleItemsInfo
        val currentInfo = visible.firstOrNull { it.key == activeId } ?: return
        val currentCenter = currentInfo.offset + draggingOffsetY + currentInfo.size / 2f

        val nextKey = displayQueue.getOrNull(dragCurrentIndex + 1)?.queueItemId
        val prevKey = displayQueue.getOrNull(dragCurrentIndex - 1)?.queueItemId
        val nextInfo = if (nextKey != null) visible.firstOrNull { it.key == nextKey } else null
        val prevInfo = if (prevKey != null) visible.firstOrNull { it.key == prevKey } else null

        if (nextInfo != null && currentCenter > nextInfo.offset + nextInfo.size / 2f) {
            val mutable = displayQueue.toMutableList()
            val item = mutable.removeAt(dragCurrentIndex)
            mutable.add(dragCurrentIndex + 1, item)
            displayQueue = mutable
            draggingOffsetY -= (nextInfo.offset - currentInfo.offset)
            dragCurrentIndex++
            latestHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else if (prevInfo != null && currentCenter < prevInfo.offset + prevInfo.size / 2f) {
            val mutable = displayQueue.toMutableList()
            val item = mutable.removeAt(dragCurrentIndex)
            mutable.add(dragCurrentIndex - 1, item)
            displayQueue = mutable
            draggingOffsetY += (currentInfo.offset - prevInfo.offset)
            dragCurrentIndex--
            latestHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    LaunchedEffect(queue, draggingItemId) {
        if (draggingItemId == null) {
            displayQueue = queue
        }
    }

    LaunchedEffect(draggingItemId) {
        if (draggingItemId == null) return@LaunchedEffect
        var lastFrameNs = 0L
        while (draggingItemId != null) {
            val delta = withFrameNanos { frameNs ->
                if (lastFrameNs == 0L) lastFrameNs = frameNs
                val dt = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastFrameNs = frameNs
                autoScrollVelocity * dt
            }
            if (delta != 0f) {
                if (delta > 0f) {
                    val layout = listState.layoutInfo
                    val lastQueueKey = displayQueue.lastOrNull()?.queueItemId
                    val lastQueueInfo = if (lastQueueKey != null) {
                        layout.visibleItemsInfo.firstOrNull { it.key == lastQueueKey }
                    } else {
                        null
                    }
                    val atQueueEnd = lastQueueInfo != null &&
                        (lastQueueInfo.offset + lastQueueInfo.size) <= layout.viewportEndOffset
                    if (atQueueEnd) {
                        autoScrollVelocity = 0f
                        continue
                    }
                }
                val consumed = listState.scrollBy(delta)
                if (consumed != 0f) {
                    draggingOffsetY += consumed
                    trySwapDraggedItem()
                }
            }
        }
    }

    @Composable
    fun UpNextHeaderRow(modifier: Modifier = Modifier) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Up Next",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = upNextCountLabel(queue.size, compact = hasSavedPlaylists),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasSavedPlaylists) {
                    Text(
                        text = "My playlists",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentSoft,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenSavedPlaylists)
                            .semantics { contentDescription = "Open saved playlists" }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (queue.isNotEmpty()) {
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentSoft,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onSaveQueue)
                            .semantics { contentDescription = "Save queue as playlist" }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (displayQueue.isEmpty() && suggestions.isEmpty()) {
            UpNextHeaderRow()
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Tap Search above to add your first song",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    if (hasSavedPlaylists) {
                        TextButton(onClick = onOpenSavedPlaylists) {
                            Text(
                                text = "Load a saved playlist",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentSoft,
                            )
                        }
                    }
                }
            }
            return
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { startOffset ->
                            if (displayQueue.size <= 1) return@detectDragGesturesAfterLongPress
                            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                startOffset.y >= it.offset && startOffset.y <= it.offset + it.size
                            } ?: return@detectDragGesturesAfterLongPress
                            val hitId = hit.key as? String ?: return@detectDragGesturesAfterLongPress
                            val queueIdx = displayQueue.indexOfFirst { it.queueItemId == hitId }
                            if (queueIdx == -1) return@detectDragGesturesAfterLongPress
                            draggingItemId = hitId
                            dragInitialIndex = queueIdx
                            dragCurrentIndex = queueIdx
                            draggingOffsetY = 0f
                            latestHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDrag = { change, dragAmount ->
                            val activeId = draggingItemId ?: return@detectDragGesturesAfterLongPress
                            change.consume()
                            val layout = listState.layoutInfo
                            val visible = layout.visibleItemsInfo
                            val currentInfo = visible.firstOrNull { it.key == activeId }
                                ?: return@detectDragGesturesAfterLongPress
                            val halfSize = currentInfo.size / 2f
                            val minCenter = (layout.viewportStartOffset + halfSize * 0.5f)
                            val maxCenter = (layout.viewportEndOffset - halfSize * 0.5f)
                            val rawCenter = currentInfo.offset + draggingOffsetY + dragAmount.y + halfSize
                            val clampedCenter = rawCenter.coerceIn(minCenter, maxCenter.coerceAtLeast(minCenter))
                            draggingOffsetY = clampedCenter - currentInfo.offset - halfSize

                            val edgePx = with(density) { 56.dp.toPx() }
                            val maxSpeedPxPerSec = with(density) { 720.dp.toPx() }
                            val topDist = clampedCenter - layout.viewportStartOffset
                            val bottomDist = layout.viewportEndOffset - clampedCenter
                            val lastQueueKey = displayQueue.lastOrNull()?.queueItemId
                            val lastQueueInfo = if (lastQueueKey != null) {
                                visible.firstOrNull { it.key == lastQueueKey }
                            } else {
                                null
                            }
                            val canScrollQueueDown = listState.canScrollForward && (
                                lastQueueInfo == null ||
                                    (lastQueueInfo.offset + lastQueueInfo.size) > layout.viewportEndOffset
                                )
                            autoScrollVelocity = when {
                                topDist < edgePx && listState.canScrollBackward ->
                                    -((edgePx - topDist) / edgePx).coerceIn(0f, 1f) * maxSpeedPxPerSec
                                bottomDist < edgePx && canScrollQueueDown ->
                                    ((edgePx - bottomDist) / edgePx).coerceIn(0f, 1f) * maxSpeedPxPerSec
                                else -> 0f
                            }
                            trySwapDraggedItem()
                        },
                        onDragEnd = {
                            val id = draggingItemId
                            val fromIdx = dragInitialIndex
                            val toIdx = dragCurrentIndex
                            autoScrollVelocity = 0f
                            draggingItemId = null
                            draggingOffsetY = 0f
                            dragInitialIndex = -1
                            dragCurrentIndex = -1
                            if (id != null && toIdx >= 0 && toIdx != fromIdx) {
                                latestOnMove(id, toIdx)
                            }
                        },
                        onDragCancel = {
                            autoScrollVelocity = 0f
                            draggingItemId = null
                            draggingOffsetY = 0f
                            dragInitialIndex = -1
                            dragCurrentIndex = -1
                            displayQueue = queue
                        },
                    )
                },
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            stickyHeader(key = "up_next_header") {
                UpNextHeaderRow(
                    modifier = Modifier
                        .background(BgDark)
                        .padding(bottom = 4.dp),
                )
            }
            itemsIndexed(displayQueue, key = { _, item -> item.queueItemId }) { _, track ->
                val isCurrent = track.queueItemId == activeQueueItemId
                val isDraggingThis = track.queueItemId == draggingItemId
                val latestTrack by rememberUpdatedState(track)
                val latestOnRemove by rememberUpdatedState(onRemove)

                val itemModifier = if (isDraggingThis) {
                    Modifier
                        .fillMaxWidth()
                        .zIndex(1f)
                        .graphicsLayer {
                            translationY = draggingOffsetY
                            scaleX = 1.02f
                            scaleY = 1.02f
                        }
                } else {
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                }

                SwipeLeftDeleteBox(
                    itemKey = track.queueItemId,
                    gesturesEnabled = draggingItemId == null,
                    onDelete = { latestOnRemove(latestTrack) },
                    modifier = itemModifier,
                ) {
                    Surface(
                        color = if (isCurrent || isDraggingThis) CardElevated else CardDark,
                        shape = RoundedCornerShape(16.dp),
                        border = when {
                            isDraggingThis -> BorderStroke(1.dp, AccentViolet)
                            isCurrent -> BorderStroke(1.dp, AccentViolet.copy(alpha = 0.45f))
                            else -> null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = draggingItemId == null) { onSelect(track) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AsyncImage(
                                model = Thumbnails.safeUrl(track.thumbnailUrl, track.videoId),
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(BgDark),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCurrent) AccentSoft else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${track.artist} • ${track.addedBy}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val isLiked = track.videoId in likedVideoIds
                            Surface(
                                color = Color.Transparent,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onToggleLike(track) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (isLiked) "Remove from Liked Songs" else "Save to Liked Songs",
                                        tint = if (isLiked) DangerRose else TextMuted.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Text(
                                text = formatDuration(track.durationMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = TextMuted,
                            )
                            if (displayQueue.size > 1) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = "Hold and drag to reorder",
                                    tint = if (isDraggingThis) AccentSoft else TextMuted.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (displayQueue.isNotEmpty() &&
                (suggestions.isNotEmpty() || isLoadingSuggestions || autoplayEnabled)
            ) {
                stickyHeader(key = "suggestions_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BgDark)
                            .padding(top = 10.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Suggested",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = if (autoplayEnabled) {
                                    "Plays after queue • swipe left to remove"
                                } else {
                                    "Autoplay off • swipe left to remove"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Surface(
                            color = if (autoplayEnabled) AccentViolet.copy(alpha = 0.22f) else CardDark,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (autoplayEnabled) AccentViolet else BorderSubtle,
                            ),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onToggleAutoplay(!autoplayEnabled) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AllInclusive,
                                    contentDescription = if (autoplayEnabled) "Turn off autoplay" else "Turn on autoplay",
                                    tint = if (autoplayEnabled) AccentSoft else TextMuted,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (autoplayEnabled) "Autoplay ON" else "Autoplay OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (autoplayEnabled) AccentSoft else TextMuted,
                                )
                            }
                        }
                    }
                }

                if (isLoadingSuggestions && suggestions.isEmpty()) {
                    item(key = "suggestions_loading") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = AccentViolet,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Finding similar songs...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                    }
                }

                items(suggestions, key = { "sug_${it.videoId}" }) { track ->
                    val latestTrack by rememberUpdatedState(track)
                    val latestOnDismiss by rememberUpdatedState(onDismissSuggestion)
                    SwipeLeftDeleteBox(
                        itemKey = "sug_${track.videoId}",
                        gesturesEnabled = draggingItemId == null,
                        onDelete = { latestOnDismiss(latestTrack) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                    ) {
                        SuggestedTrackRow(
                            track = track,
                            onQueue = { onQueueSuggestion(track) },
                            onPlayNext = { onPlayNextSuggestion(track) },
                            onPlay = { onPlaySuggestion(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeLeftDeleteBox(
    itemKey: Any,
    gesturesEnabled: Boolean,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val latestOnDelete by rememberUpdatedState(onDelete)
    var deletedDispatched by remember(itemKey) { mutableStateOf(false) }

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            value == SwipeToDismissBoxValue.EndToStart
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.36f },
    )

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart && !deletedDispatched) {
            deletedDispatched = true
            latestOnDelete()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        gesturesEnabled = gesturesEnabled,
        backgroundContent = {
            val swipingLeft =
                dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart ||
                    dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
            if (swipingLeft) {
                val intensity = (0.28f + 0.62f * dismissState.progress).coerceIn(0.28f, 0.9f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFF280D14),
                                    DangerRose.copy(alpha = intensity),
                                ),
                            ),
                        )
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Remove",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize())
            }
        },
    ) {
        content()
    }
}

@Composable
private fun SuggestedTrackRow(
    track: TrackDto,
    onQueue: () -> Unit,
    onPlayNext: () -> Unit,
    onPlay: () -> Unit,
) {
    Surface(
        color = CardDark.copy(alpha = 0.72f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(
                model = Thumbnails.safeUrl(track.thumbnailUrl, track.videoId),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgDark),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track.durationMs > 0L) {
                Text(
                    text = formatDuration(track.durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextMuted,
                )
            }
            Surface(
                color = CardElevated,
                shape = CircleShape,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPlayNext),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = "Play next",
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Surface(
                color = CardElevated,
                shape = CircleShape,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onQueue),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add suggested song",
                        tint = AccentSoft,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultsList(
    query: String,
    uiState: JamWaveUiState,
    queuedVideoIds: Set<String>,
    onQueue: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onPlayNow: (TrackDto) -> Unit,
) {
    val trimmed = query.trim()
    when {
        trimmed.length < 2 -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Type at least 2 characters to search",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
        uiState.searchError != null -> {
            Text(
                text = uiState.searchError,
                color = DangerRose,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        uiState.searchResults.isEmpty() && uiState.isSearching -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentViolet, strokeWidth = 2.5.dp)
            }
        }
        uiState.searchResults.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Searching or no matches yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(uiState.searchResults, key = { it.videoId }) { item ->
                    val wasQueued = queuedVideoIds.contains(item.videoId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPlayNow(item) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AsyncImage(
                            model = Thumbnails.safeUrl(item.thumbnailUrl, item.videoId),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardDark),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.artist} • ${formatDuration(item.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(
                            color = CardDark,
                            shape = CircleShape,
                            modifier = Modifier.clip(CircleShape).clickable { onPlayNext(item) },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = "Play next",
                                tint = TextMuted,
                                modifier = Modifier
                                    .padding(9.dp)
                                    .size(16.dp),
                            )
                        }
                        Surface(
                            color = CardDark,
                            shape = CircleShape,
                            modifier = Modifier.clip(CircleShape).clickable { onQueue(item) },
                        ) {
                            Icon(
                                imageVector = if (wasQueued) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = "Add to queue",
                                tint = if (wasQueued) SyncMint else TextPrimary,
                                modifier = Modifier
                                    .padding(9.dp)
                                    .size(16.dp),
                            )
                        }
                        Surface(
                            color = AccentViolet,
                            shape = CircleShape,
                            modifier = Modifier.clip(CircleShape).clickable { onPlayNow(item) },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play now",
                                tint = OnAccent,
                                modifier = Modifier
                                    .padding(9.dp)
                                    .size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var nameInput by remember { mutableStateOf(currentName) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = CardDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Change your name",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Surface(
                    color = CardElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                    ) {
                        if (nameInput.isEmpty()) {
                            Text(
                                text = "Enter your name",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted,
                            )
                        }
                        BasicTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it.take(32) },
                            singleLine = true,
                            cursorBrush = SolidColor(AccentSoft),
                            textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = { if (nameInput.isNotBlank()) onSave(nameInput) },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted)
                    }
                    TextButton(
                        onClick = { if (nameInput.isNotBlank()) onSave(nameInput) },
                        enabled = nameInput.isNotBlank(),
                    ) {
                        Text("Save", color = SyncMint, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineLyricsCard(
    uiState: JamWaveUiState,
    onSeekToMs: (Long) -> Unit,
    onSyncToLine: (LyricLine) -> Unit,
    onExpand: () -> Unit,
    onHide: () -> Unit,
) {
    Surface(
        color = CardDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, BorderSubtle.copy(alpha = 0.85f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(156.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            SyncedLyricsList(
                uiState = uiState,
                compact = true,
                onSeekToMs = onSeekToMs,
                onSyncToLine = onSyncToLine,
                modifier = Modifier.fillMaxSize(),
            )

            // Top/bottom fades keep the active line and immediate neighbors in focus.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(CardDark, Color.Transparent))),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, CardDark))),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactActionIconChip(
                    icon = Icons.Rounded.OpenInFull,
                    contentDescription = "Expand lyrics",
                    onClick = onExpand,
                )
                CompactActionIconChip(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Collapse lyrics",
                    onClick = onHide,
                )
            }
        }
    }
}

@Composable
private fun FullScreenLyricsOverlay(
    uiState: JamWaveUiState,
    onSeekToMs: (Long) -> Unit,
    onSyncToLine: (LyricLine) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekByDelta: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val lyricsData = uiState.lyricsData
    val room = uiState.roomState
    val track = room?.currentTrack
    val durationMs = uiState.localPlayerDurationMs.takeIf { it > 0L } ?: track?.durationMs ?: 0L

    Surface(
        color = BgDark,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track?.title ?: "Lyrics",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artist = track?.artist
                    if (!artist.isNullOrBlank()) {
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                CompactActionIconChip(
                    icon = Icons.Rounded.CloseFullscreen,
                    contentDescription = "Minimize lyrics",
                    sizeDp = 34,
                    iconSizeDp = 17,
                    onClick = onClose,
                )
            }

            if (lyricsData?.isSynced == true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (lyricsData.hasDurationMismatch && uiState.lyricsOffsetMs == 0L) {
                            "Video intro? Hold line when sung to align"
                        } else {
                            "Tap line to seek • Hold line to sync"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (lyricsData.hasDurationMismatch && uiState.lyricsOffsetMs == 0L) {
                            WarnAmber
                        } else {
                            TextMuted
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        OffsetMiniChip(text = "-0.5s", onClick = { onAdjustOffset(-500L) })
                        OffsetMiniChip(
                            text = formatOffsetLabel(uiState.lyricsOffsetMs),
                            highlighted = uiState.lyricsOffsetMs != 0L,
                            onClick = onResetOffset,
                        )
                        OffsetMiniChip(text = "+0.5s", onClick = { onAdjustOffset(500L) })
                    }
                }
            }

            Surface(
                color = CardDark,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, BorderSubtle.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                SyncedLyricsList(
                    uiState = uiState,
                    compact = false,
                    onSeekToMs = onSeekToMs,
                    onSyncToLine = onSyncToLine,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Surface(
                color = CardDark,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${formatDuration(uiState.localPlayerPositionMs)} / ${formatDuration(durationMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = TextMuted,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OffsetMiniChip(
                            text = "-10s",
                            onClick = { onSeekByDelta(-10_000L) },
                        )
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (track != null) TextPrimary else CardElevated)
                                .clickable(enabled = track != null, onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (track != null && room.status == "PLAYING") {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = "Play or Pause",
                                tint = if (track != null) BgDark else TextMuted,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        OffsetMiniChip(
                            text = "+15s",
                            onClick = { onSeekByDelta(15_000L) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncedLyricsList(
    uiState: JamWaveUiState,
    compact: Boolean,
    onSeekToMs: (Long) -> Unit,
    onSyncToLine: (LyricLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lyricsData = uiState.lyricsData
    val trackId = uiState.roomState?.currentTrack?.queueItemId
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()

    val effectivePosMs = LyricsRepository.computeEffectivePositionMs(
        playerPositionMs = uiState.localPlayerPositionMs,
        lyricsOffsetMs = uiState.lyricsOffsetMs,
    )
    val activeIndex = if (lyricsData != null && lyricsData.isSynced) {
        LyricsRepository.findActiveLineIndex(lyricsData.lines, effectivePosMs)
    } else {
        -1
    }

    LaunchedEffect(activeIndex, trackId, compact) {
        if (lyricsData?.isSynced == true && activeIndex >= 0) {
            val leadLines = if (compact) 1 else 3
            listState.animateScrollToItem((activeIndex - leadLines).coerceAtLeast(0))
        }
    }

    when {
        uiState.isLoadingLyrics -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = AccentViolet,
                    strokeWidth = if (compact) 2.dp else 2.5.dp,
                    modifier = Modifier.size(if (compact) 22.dp else 32.dp),
                )
            }
        }
        lyricsData == null -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                Text(
                    text = "No lyrics found for this track",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
        lyricsData.isSynced -> {
            LazyColumn(
                state = listState,
                modifier = modifier,
                contentPadding = if (compact) {
                    PaddingValues(start = 12.dp, end = 70.dp, top = 14.dp, bottom = 14.dp)
                } else {
                    PaddingValues(horizontal = 16.dp, vertical = 18.dp)
                },
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            ) {
                itemsIndexed(lyricsData.lines) { index, line ->
                    val isActive = index == activeIndex
                    val isPast = index < activeIndex
                    val displayLine = line.text.ifBlank { "♪" }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(if (compact) 10.dp else 12.dp))
                            .background(
                                if (isActive && line.text.isNotBlank()) {
                                    AccentViolet.copy(alpha = 0.16f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .combinedClickable(
                                enabled = line.text.isNotBlank(),
                                onClick = {
                                    onSeekToMs(
                                        LyricsRepository.computeLineSeekPositionMs(
                                            lineTimeMs = line.timeMs,
                                            lyricsOffsetMs = uiState.lyricsOffsetMs,
                                        ),
                                    )
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSyncToLine(line)
                                },
                            )
                            .padding(
                                horizontal = if (compact) 10.dp else 12.dp,
                                vertical = if (compact) 5.dp else 8.dp,
                            ),
                    ) {
                        Text(
                            text = displayLine,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = when {
                                    compact && isActive && line.text.isNotBlank() -> 17.sp
                                    compact -> 14.sp
                                    isActive && line.text.isNotBlank() -> 19.sp
                                    else -> 15.5.sp
                                },
                                lineHeight = when {
                                    compact && isActive && line.text.isNotBlank() -> 22.sp
                                    compact -> 19.sp
                                    isActive && line.text.isNotBlank() -> 26.sp
                                    else -> 22.sp
                                },
                            ),
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isActive && line.text.isNotBlank() -> TextPrimary
                                isActive -> AccentSoft
                                isPast -> TextMuted.copy(alpha = 0.48f)
                                else -> TextPrimary.copy(alpha = 0.74f)
                            },
                        )
                    }
                }
            }
        }
        else -> {
            Column(
                modifier = modifier
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = 14.dp,
                        end = if (compact) 70.dp else 16.dp,
                        top = if (compact) 14.dp else 16.dp,
                        bottom = if (compact) 14.dp else 16.dp,
                    ),
            ) {
                Text(
                    text = lyricsData.plainText.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = if (compact) 14.5.sp else 15.5.sp,
                        lineHeight = if (compact) 21.sp else 24.sp,
                    ),
                    color = TextPrimary.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun SpotifyLyricsIcon(
    active: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    // Stylized tilted stage microphone icon (Spotify-style Lyrics toggle without text label).
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val strokePx = 1.6.dp.toPx()
        rotate(degrees = 42f) {
            drawCircle(
                color = tint,
                radius = s * 0.205f,
                center = Offset(s * 0.5f, s * 0.27f),
                style = if (active) Fill else Stroke(width = strokePx),
            )
            val handlePath = Path().apply {
                moveTo(s * 0.35f, s * 0.52f)
                lineTo(s * 0.65f, s * 0.52f)
                lineTo(s * 0.55f, s * 0.86f)
                lineTo(s * 0.45f, s * 0.86f)
                close()
            }
            drawPath(
                path = handlePath,
                color = tint,
                style = if (active) {
                    Fill
                } else {
                    Stroke(width = strokePx * 0.9f, join = StrokeJoin.Round)
                },
            )
        }
    }
}

@Composable
private fun CompactActionIconChip(
    icon: ImageVector,
    contentDescription: String,
    sizeDp: Int = 26,
    iconSizeDp: Int = 14,
    onClick: () -> Unit,
) {
    Surface(
        color = CardElevated.copy(alpha = 0.92f),
        shape = CircleShape,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(iconSizeDp.dp),
            )
        }
    }
}

@Composable
private fun OffsetMiniChip(
    text: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        color = if (highlighted) AccentViolet.copy(alpha = 0.22f) else CardDark,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (highlighted) AccentViolet else BorderSubtle),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontFeatureSettings = "tnum",
            ),
            color = if (highlighted) AccentSoft else TextMuted,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

private fun formatOffsetLabel(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.0s"
    val sec = offsetMs / 1000.0
    return String.format(Locale.US, "%+.1fs", sec)
}

@Composable
private fun VinylArtworkDisc(
    track: TrackDto?,
    isSpinning: Boolean,
) {
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(track?.queueItemId) {
        rotation.snapTo(0f)
    }

    LaunchedEffect(isSpinning, track?.queueItemId) {
        if (!isSpinning) return@LaunchedEffect
        while (isActive) {
            val start = rotation.value % 360f
            rotation.snapTo(start)
            rotation.animateTo(
                targetValue = start + 360f,
                animationSpec = tween(durationMillis = 12_000, easing = LinearEasing),
            )
        }
    }

    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(CardElevated)
            .border(
                width = 1.5.dp,
                color = if (isSpinning) AccentViolet.copy(alpha = 0.45f) else BorderSubtle,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (track != null) {
            AsyncImage(
                model = Thumbnails.safeUrl(track.thumbnailUrl, track.videoId),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .graphicsLayer { rotationZ = rotation.value },
            )
            // Center spindle hole giving the circular art a subtle vinyl disc feel.
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(CardDark)
                    .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(TextMuted.copy(alpha = 0.7f)),
                )
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

private fun resolveTransientNotice(uiState: JamWaveUiState): String? {
    return uiState.audioLoadError
        ?: uiState.connectionError
        ?: uiState.seekingNotice
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerBottomSheet(
    sleepTimerEndMs: Long?,
    sleepAfterTrack: Boolean,
    onSelect: (minutes: Int?, afterTrack: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val remainingMin = sleepTimerEndMs?.let {
        ((it - System.currentTimeMillis() + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardDark,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Sleep timer",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            if (remainingMin != null) {
                Text(
                    text = "Leaving room in ~$remainingMin min",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentSoft,
                )
            } else if (sleepAfterTrack) {
                Text(
                    text = "Leaving after current track finishes",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentSoft,
                )
            }
            val options = listOf(
                Triple("Off", null, false),
                Triple("15 minutes", 15, false),
                Triple("30 minutes", 30, false),
                Triple("60 minutes", 60, false),
                Triple("After current track", null, true),
            )
            options.forEach { (label, mins, afterTrack) ->
                val active = (mins == null && !afterTrack && remainingMin == null && !sleepAfterTrack) ||
                    (afterTrack && sleepAfterTrack)
                Surface(
                    color = if (active) AccentViolet.copy(alpha = 0.16f) else CardElevated,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(mins, afterTrack) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) AccentSoft else TextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListenersBottomSheet(
    members: List<MemberDto>,
    selfClientId: String,
    displayName: String,
    activeQueueItemId: String?,
    onRenameClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val others = remember(members, selfClientId) { members.filter { it.clientId != selfClientId } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardDark,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Listeners (${members.size.coerceAtLeast(1)})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )

            Surface(
                color = CardElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SyncMint),
                        )
                        Column {
                            Text(
                                text = displayName.ifBlank { "You" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                            )
                            Text(
                                text = "You",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                    }
                    TextButton(onClick = onRenameClick) {
                        Text("Rename", color = AccentSoft)
                    }
                }
            }

            if (others.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    others.forEach { member ->
                        val ready = activeQueueItemId == null || member.readyForItemId == activeQueueItemId
                        Surface(
                            color = CardElevated.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (ready) SyncMint else WarnAmber),
                                    )
                                    Text(
                                        text = member.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                    )
                                }
                                Text(
                                    text = if (ready) "In sync" else "Buffering",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ready) SyncMint else WarnAmber,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareRoomDialog(
    roomCode: String,
    inviteUrl: String,
    onDismiss: () -> Unit,
    onCopyCode: () -> Unit,
    onShareLink: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardDark,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Invite friends",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )

            Surface(
                color = CardElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = roomCode,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.5.sp,
                        color = AccentSoft,
                    )
                    Text(
                        text = inviteUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Button(
                onClick = onShareLink,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentViolet,
                    contentColor = OnAccent,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = OnAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Share link",
                        color = OnAccent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Surface(
                color = CardElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onCopyCode),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Copy code",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

private fun copyRoomCode(context: Context, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("JamWave Room Code", code))
}

private fun shareRoomInvite(context: Context, code: String, inviteUrl: String) {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Join JamWave room $code")
        putExtra(Intent.EXTRA_TEXT, "Join my JamWave room ($code):\n$inviteUrl")
    }
    context.startActivity(Intent.createChooser(shareIntent, "Invite to room $code"))
}
