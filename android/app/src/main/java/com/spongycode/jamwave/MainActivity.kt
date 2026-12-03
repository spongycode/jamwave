package com.spongycode.jamwave

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spongycode.jamwave.data.DeepLinkInvite
import com.spongycode.jamwave.data.DeepLinkParser
import com.spongycode.jamwave.data.UpdateRepository
import com.spongycode.jamwave.playback.JamWaveCoordinator
import com.spongycode.jamwave.ui.JamWaveTheme
import com.spongycode.jamwave.ui.JoinInviteDialog
import com.spongycode.jamwave.ui.JoinScreen
import com.spongycode.jamwave.ui.RoomScreen
import com.spongycode.jamwave.ui.resolveIsDarkTheme

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Playback works even if notification permission is declined. */ }

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        JamWaveCoordinator.onInstallPermissionResult(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        handleDeepLinkIntent(intent)
        JamWaveCoordinator.checkForAppUpdate(manual = false)

        setContent {
            val uiState by JamWaveCoordinator.uiState.collectAsStateWithLifecycle()
            val isDark = resolveIsDarkTheme(uiState.themePreference)
            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            JamWaveTheme(
                themePreference = uiState.themePreference,
                themeStyle = uiState.themeStyle,
            ) {
                if (!uiState.inRoom) {
                    JoinScreen(
                        savedName = uiState.displayName,
                        initialServerUrl = uiState.serverUrl,
                        themePreference = uiState.themePreference,
                        themeStyle = uiState.themeStyle,
                        pendingInvite = uiState.pendingInvite,
                        isJoiningRoom = uiState.isJoiningRoom,
                        joinError = uiState.joinError,
                        publicRooms = uiState.publicRooms,
                        myRooms = uiState.myRooms,
                        isLoadingRooms = uiState.isLoadingLobbyRooms,
                        updateState = uiState.updateState,
                        onSelectThemePreference = { JamWaveCoordinator.setThemePreference(it) },
                        onSelectThemeStyle = { JamWaveCoordinator.setThemeStyle(it) },
                        onRefreshRooms = { serverUrl -> JamWaveCoordinator.refreshLobbyRooms(serverUrl) },
                        onClearJoinError = { JamWaveCoordinator.clearJoinError() },
                        onClearPendingInvite = { JamWaveCoordinator.setPendingInvite(null) },
                        onCheckForUpdate = {
                            JamWaveCoordinator.checkForAppUpdate(manual = true)
                        },
                        onStartUpdate = { info ->
                            JamWaveCoordinator.startAppUpdate(this, info)
                        },
                        onInstallUpdate = {
                            JamWaveCoordinator.installPendingApk(this)
                        },
                        onOpenInstallSettings = {
                            installPermissionLauncher.launch(
                                UpdateRepository.createManageUnknownSourcesIntent(this),
                            )
                        },
                        onDismissUpdate = {
                            JamWaveCoordinator.dismissAppUpdate(this)
                        },
                        onSaveName = { name ->
                            JamWaveCoordinator.saveDisplayName(name)
                            val invite = JamWaveCoordinator.uiState.value.pendingInvite
                            if (invite != null) {
                                startInviteJoin(invite)
                            }
                        },
                        onCreateRoom = { serverUrl ->
                            requestNotificationsIfNeeded()
                            JamWaveCoordinator.createRoom(this, serverUrl)
                        },
                        onJoinRoom = { code, serverUrl ->
                            requestNotificationsIfNeeded()
                            JamWaveCoordinator.joinRoom(this, code, serverUrl)
                        },
                    )
                } else {
                    RoomScreen(
                        uiState = uiState,
                        onLeave = { JamWaveCoordinator.leaveRoom() },
                    )
                }
                uiState.inviteToConfirm?.let { invite ->
                    JoinInviteDialog(
                        invite = invite,
                        onJoin = {
                            requestNotificationsIfNeeded()
                            JamWaveCoordinator.joinInvite(this, invite)
                        },
                        onCancel = { JamWaveCoordinator.setInviteToConfirm(null) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(incomingIntent: Intent?) {
        if (incomingIntent?.action != Intent.ACTION_VIEW) return
        val invite = DeepLinkParser.parseRoomInviteUri(incomingIntent.dataString) ?: return
        // Consume once so configuration changes do not re-trigger room joins.
        incomingIntent.data = null

        val state = JamWaveCoordinator.uiState.value
        if (state.displayName.isBlank()) {
            JamWaveCoordinator.setPendingInvite(invite)
            return
        }
        if (state.inRoom && state.roomCode == invite.roomCode &&
            !JamWaveCoordinator.inviteNeedsConfirmation(invite)
        ) {
            return
        }
        startInviteJoin(invite)
    }

    /** Joins right away on the current server; a link naming another server asks first. */
    private fun startInviteJoin(invite: DeepLinkInvite) {
        if (JamWaveCoordinator.inviteNeedsConfirmation(invite)) {
            JamWaveCoordinator.setInviteToConfirm(invite)
            return
        }
        requestNotificationsIfNeeded()
        JamWaveCoordinator.joinInvite(this, invite)
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
