package com.spongycode.jamwave.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.spongycode.jamwave.BuildConfig
import com.spongycode.jamwave.R
import com.spongycode.jamwave.data.AppVersionInfo
import com.spongycode.jamwave.data.DeepLinkInvite
import com.spongycode.jamwave.data.RoomSummaryDto
import com.spongycode.jamwave.data.Thumbnails
import com.spongycode.jamwave.playback.AppUpdateUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinScreen(
    savedName: String,
    initialServerUrl: String,
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    themeStyle: ThemeStyle = ThemeStyle.ROSE,
    pendingInvite: DeepLinkInvite? = null,
    isJoiningRoom: Boolean = false,
    joinError: String? = null,
    publicRooms: List<RoomSummaryDto> = emptyList(),
    myRooms: List<RoomSummaryDto> = emptyList(),
    isLoadingRooms: Boolean = false,
    updateState: AppUpdateUiState = AppUpdateUiState.Idle,
    onSelectThemePreference: (ThemePreference) -> Unit = {},
    onSelectThemeStyle: (ThemeStyle) -> Unit = {},
    onRefreshRooms: (serverUrl: String) -> Unit = {},
    onClearJoinError: () -> Unit = {},
    onClearPendingInvite: () -> Unit = {},
    onCheckForUpdate: (serverUrl: String) -> Unit = {},
    onStartUpdate: (AppVersionInfo) -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onOpenInstallSettings: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onSaveName: (String) -> Unit,
    onCreateRoom: (serverUrl: String) -> Unit,
    onJoinRoom: (roomCode: String, serverUrl: String) -> Unit,
) {
    val forceUpdateBlocking = when (updateState) {
        is AppUpdateUiState.Available -> updateState.forced
        is AppUpdateUiState.Downloading -> updateState.forced
        is AppUpdateUiState.ReadyToInstall -> updateState.forced
        is AppUpdateUiState.Error -> updateState.forced
        else -> false
    }
    val showUpdateCard = updateState is AppUpdateUiState.Available ||
        updateState is AppUpdateUiState.Downloading ||
        updateState is AppUpdateUiState.ReadyToInstall ||
        updateState is AppUpdateUiState.Error
    var editingName by rememberSaveable(savedName) { mutableStateOf(savedName.isBlank()) }
    var nameInput by rememberSaveable(savedName) { mutableStateOf(savedName) }
    var roomCode by rememberSaveable(pendingInvite?.roomCode) {
        mutableStateOf(pendingInvite?.roomCode.orEmpty())
    }
    // An invite's server is never prefilled here: joining it goes through the confirm dialog.
    var serverUrl by rememberSaveable(initialServerUrl) {
        mutableStateOf(initialServerUrl)
    }
    var showServerSettings by rememberSaveable { mutableStateOf(false) }
    var showThemePicker by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(editingName, serverUrl) {
        if (!editingName) onRefreshRooms(serverUrl)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AtmosphericOledBackdrop()
        PullToRefreshBox(
            isRefreshing = isLoadingRooms && !editingName,
            onRefresh = { if (!editingName) onRefreshRooms(serverUrl) },
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .align(if (editingName) Alignment.Center else Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Minimal brand header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_background),
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(scaleX = 1.5f, scaleY = 1.5f),
                            )
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "JamWave",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(scaleX = 1.5f, scaleY = 1.5f),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "JamWave",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = if (savedName.isBlank()) "Listen in sync, anywhere" else "Hi, $savedName",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (savedName.isBlank()) TextMuted else SyncMint,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { showThemePicker = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Appearance and theme",
                            tint = TextMuted,
                        )
                    }

                    if (savedName.isNotBlank() && !editingName) {
                        IconButton(onClick = { editingName = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Change name",
                                tint = TextMuted,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showUpdateCard) {
                AppUpdateCard(
                    updateState = updateState,
                    onStartUpdate = onStartUpdate,
                    onInstallUpdate = onInstallUpdate,
                    onOpenInstallSettings = onOpenInstallSettings,
                    onDismiss = onDismissUpdate,
                )
            }

            if (editingName) {
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(24.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (pendingInvite != null) {
                            Surface(
                                color = AccentViolet.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "Joining room ${pendingInvite.roomCode} once saved",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentSoft,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Cancel room invite",
                                        tint = TextMuted,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { onClearPendingInvite() },
                                    )
                                }
                            }
                        }
                        Text(
                            text = "What should friends call you?",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        MinimalInputField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            placeholder = "Enter your name",
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (nameInput.isNotBlank()) {
                                        onSaveName(nameInput)
                                        editingName = false
                                    }
                                },
                            ),
                        )
                        Button(
                            onClick = {
                                onSaveName(nameInput)
                                editingName = false
                            },
                            enabled = nameInput.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentViolet,
                                contentColor = OnAccent,
                            ),
                        ) {
                            Text("Continue", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(24.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "Start a session",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "Create a room or hop in with a code",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                )
                            }
                            Surface(
                                color = AccentViolet.copy(alpha = 0.14f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.35f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = AccentSoft,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = "LIVE SYNC",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp,
                                        ),
                                        color = AccentSoft,
                                    )
                                }
                            }
                        }

                        val createEnabled = !isJoiningRoom && !forceUpdateBlocking
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            AccentViolet.copy(alpha = if (createEnabled) 1f else 0.45f),
                                            AccentSoft.copy(alpha = if (createEnabled) 1f else 0.45f),
                                        ),
                                    ),
                                )
                                .clickable(enabled = createEnabled) { onCreateRoom(serverUrl) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(OnAccent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = OnAccent,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = "Create Room",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OnAccent,
                                    )
                                    Text(
                                        text = "Instant room & shareable link",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OnAccent.copy(alpha = 0.85f),
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = OnAccent.copy(alpha = 0.9f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "OR JOIN WITH CODE",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                ),
                                color = TextMuted,
                                modifier = Modifier.padding(start = 4.dp),
                            )

                            // Unified tonal room-code input + inline join button
                            Surface(
                                color = CardElevated,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "#",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextMuted,
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (roomCode.isEmpty()) {
                                            Text(
                                                text = "JAM42X",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    letterSpacing = 1.2.sp,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = TextMuted.copy(alpha = 0.7f),
                                            )
                                        }
                                        BasicTextField(
                                            value = roomCode,
                                            onValueChange = { input ->
                                                roomCode = input.uppercase().filter { it.isLetterOrDigit() }.take(8)
                                                if (joinError != null) onClearJoinError()
                                            },
                                        singleLine = true,
                                        cursorBrush = SolidColor(AccentSoft),
                                        textStyle = TextStyle(
                                            color = TextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 1.5.sp,
                                        ),
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Characters,
                                            imeAction = ImeAction.Go,
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onGo = {
                                                if (roomCode.isNotBlank() && !isJoiningRoom && !forceUpdateBlocking) {
                                                    onJoinRoom(roomCode, serverUrl)
                                                }
                                            },
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                IconButton(
                                    onClick = { onJoinRoom(roomCode, serverUrl) },
                                    enabled = roomCode.isNotBlank() && !isJoiningRoom && !forceUpdateBlocking,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (roomCode.isNotBlank() && !isJoiningRoom && !forceUpdateBlocking) {
                                                AccentViolet
                                            } else {
                                                BorderSubtle.copy(alpha = 0.4f)
                                            },
                                        ),
                                ) {
                                    if (isJoiningRoom) {
                                        CircularProgressIndicator(
                                            color = OnAccent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Join room",
                                            tint = if (roomCode.isNotBlank()) OnAccent else TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                        }

                        AnimatedVisibility(visible = joinError != null) {
                            Text(
                                text = joinError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = DangerRose,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }

                if (myRooms.isNotEmpty()) {
                    LobbyRoomSection(
                        title = "My Rooms",
                        rooms = myRooms,
                        showVisibilityBadge = true,
                        isJoiningRoom = isJoiningRoom || forceUpdateBlocking,
                        isLoading = isLoadingRooms,
                        onRefresh = { onRefreshRooms(serverUrl) },
                        onJoin = { code -> onJoinRoom(code, serverUrl) },
                    )
                }

                LobbyRoomSection(
                    title = "Public Rooms",
                    rooms = publicRooms,
                    showVisibilityBadge = false,
                    isJoiningRoom = isJoiningRoom || forceUpdateBlocking,
                    isLoading = isLoadingRooms,
                    emptyText = if (isLoadingRooms) "Checking live rooms..." else "No public rooms live right now",
                    onRefresh = if (myRooms.isEmpty()) { { onRefreshRooms(serverUrl) } } else null,
                    onJoin = { code -> onJoinRoom(code, serverUrl) },
                )

                // Minimal server footer
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Choosing a sync server is a developer tool: debug builds only.
                    if (BuildConfig.DEBUG) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showServerSettings = !showServerSettings }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Sync server • ${serverUrl.removePrefix("http://").removePrefix("https://")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }

                        AnimatedVisibility(visible = showServerSettings) {
                            MinimalInputField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                placeholder = BuildConfig.DEFAULT_SERVER_URL,
                            )
                        }
                    }

                    val versionFooterText = when (updateState) {
                        AppUpdateUiState.Checking -> "v${BuildConfig.VERSION_NAME} • Checking updates..."
                        AppUpdateUiState.UpToDate -> "v${BuildConfig.VERSION_NAME} • Up to date"
                        else -> "v${BuildConfig.VERSION_NAME} • Check updates"
                    }
                    Text(
                        text = versionFooterText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (updateState is AppUpdateUiState.UpToDate) SyncMint else TextMuted.copy(alpha = 0.85f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = updateState !is AppUpdateUiState.Checking) {
                                onCheckForUpdate(serverUrl)
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
        }
    }

    if (showThemePicker) {
        ThemePickerDialog(
            themePreference = themePreference,
            themeStyle = themeStyle,
            onSelectPreference = onSelectThemePreference,
            onSelectStyle = onSelectThemeStyle,
            onDismiss = { showThemePicker = false },
        )
    }
}

@Composable
private fun LobbyRoomSection(
    title: String,
    rooms: List<RoomSummaryDto>,
    showVisibilityBadge: Boolean,
    isJoiningRoom: Boolean,
    isLoading: Boolean = false,
    emptyText: String? = null,
    onRefresh: (() -> Unit)? = null,
    onJoin: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted,
            )
            if (onRefresh != null) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !isLoading, onClick = onRefresh)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh public rooms",
                        tint = AccentSoft,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Refresh",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentSoft,
                    )
                }
            }
        }
        if (rooms.isEmpty() && emptyText != null) {
            Surface(
                color = CardDark,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rooms.forEach { room ->
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !isJoiningRoom) { onJoin(room.roomCode) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = if (room.isPlaying) AccentViolet.copy(alpha = 0.14f) else CardElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(44.dp),
                            ) {
                                val thumbUrl = if (!room.videoId.isNullOrBlank() || !room.thumbnailUrl.isNullOrBlank()) {
                                    Thumbnails.safeUrl(room.thumbnailUrl.orEmpty(), room.videoId.orEmpty())
                                } else {
                                    ""
                                }
                                if (thumbUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = thumbUrl,
                                        contentDescription = room.trackTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (room.isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = if (room.isPlaying) AccentSoft else TextMuted,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val songLabel = room.trackTitle?.let { titleText ->
                                    if (!room.trackArtist.isNullOrBlank()) "$titleText · ${room.trackArtist}" else titleText
                                } ?: "Nothing playing"
                                Text(
                                    text = songLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${room.roomCode} · ${room.memberCount} ${if (room.memberCount == 1) "listener" else "listeners"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    letterSpacing = 0.3.sp,
                                )
                            }
                            if (showVisibilityBadge) {
                                Surface(
                                    color = if (room.isPublic) AccentViolet.copy(alpha = 0.16f) else CardElevated,
                                    shape = CircleShape,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (room.isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = if (room.isPublic) AccentSoft else TextMuted,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = if (room.isPublic) "Public" else "Private",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = if (room.isPublic) AccentSoft else TextMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdateCard(
    updateState: AppUpdateUiState,
    onStartUpdate: (AppVersionInfo) -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = CardDark,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (updateState) {
                is AppUpdateUiState.Available -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            tint = AccentSoft,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Update available • v${updateState.info.latestVersionName}",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                    }
                    if (updateState.info.notes.isNotBlank()) {
                        Text(
                            text = updateState.info.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    if (updateState.forced) {
                        Text(
                            text = "Required update for this sync server version.",
                            style = MaterialTheme.typography.labelSmall,
                            color = WarnAmber,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!updateState.forced) {
                            TextButton(onClick = onDismiss) {
                                Text("Later", color = TextMuted)
                            }
                        }
                        Button(
                            onClick = { onStartUpdate(updateState.info) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentViolet,
                                contentColor = OnAccent,
                            ),
                        ) {
                            Text("Update", color = OnAccent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                is AppUpdateUiState.Downloading -> {
                    val pct = (updateState.progress * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "Downloading v${updateState.info.latestVersionName}... $pct%",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    LinearProgressIndicator(
                        progress = { updateState.progress },
                        color = AccentViolet,
                        trackColor = BorderSubtle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    )
                }

                is AppUpdateUiState.ReadyToInstall -> {
                    Text(
                        text = if (updateState.needsInstallPermission) {
                            "Allow JamWave to install updates"
                        } else {
                            "Ready to install v${updateState.info.latestVersionName}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    if (updateState.needsInstallPermission) {
                        Text(
                            text = "Enable \"Allow from this source\" in Settings, then return to continue updating.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!updateState.forced) {
                            TextButton(onClick = onDismiss) {
                                Text("Later", color = TextMuted)
                            }
                        }
                        Button(
                            onClick = if (updateState.needsInstallPermission) {
                                onOpenInstallSettings
                            } else {
                                onInstallUpdate
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentViolet,
                                contentColor = OnAccent,
                            ),
                        ) {
                            Text(
                                text = if (updateState.needsInstallPermission) "Open Settings" else "Install",
                                color = OnAccent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                is AppUpdateUiState.Error -> {
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerRose,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!updateState.forced) {
                            TextButton(onClick = onDismiss) {
                                Text("Dismiss", color = TextMuted)
                            }
                        }
                        val info = updateState.info
                        if (info != null) {
                            Button(
                                onClick = { onStartUpdate(info) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentViolet,
                                    contentColor = OnAccent,
                                ),
                            ) {
                                Text("Retry", color = OnAccent, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun MinimalInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    Surface(
        color = CardElevated,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(AccentSoft),
                textStyle = TextStyle(
                    color = TextPrimary,
                    fontSize = 15.sp,
                ),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Asks before joining an invite link that names a different sync server. */
@Composable
fun JoinInviteDialog(
    invite: DeepLinkInvite,
    onJoin: () -> Unit,
    onCancel: () -> Unit,
) {
    val host = remember(invite.serverUrl) {
        invite.serverUrl
            ?.let { runCatching { java.net.URI(it).authority }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
            ?: invite.serverUrl.orEmpty()
    }
    Dialog(onDismissRequest = onCancel) {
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
                    text = "Join room ${invite.roomCode} on $host?",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "This invite uses a different sync server. Only join if you trust it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = TextMuted)
                    }
                    TextButton(onClick = onJoin) {
                        Text("Join", color = SyncMint, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
