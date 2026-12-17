package com.spongycode.jamwave.playback

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.spongycode.jamwave.BuildConfig
import com.spongycode.jamwave.data.AppVersionInfo
import com.spongycode.jamwave.data.DeepLinkInvite
import com.spongycode.jamwave.data.DeepLinkParser
import com.spongycode.jamwave.data.PlaylistLimitException
import com.spongycode.jamwave.data.LyricLine
import com.spongycode.jamwave.data.LyricsData
import com.spongycode.jamwave.data.LyricsRepository
import com.spongycode.jamwave.data.OkHttpDownloader
import com.spongycode.jamwave.data.OutgoingAddTrack
import com.spongycode.jamwave.data.OutgoingAddTracks
import com.spongycode.jamwave.data.FilePlaylistStorage
import com.spongycode.jamwave.data.ImportedPlaylist
import com.spongycode.jamwave.data.LikedSongsStore
import com.spongycode.jamwave.data.PlaylistLink
import com.spongycode.jamwave.data.PlaylistLinkParser
import com.spongycode.jamwave.data.PlaylistSearchResult
import com.spongycode.jamwave.data.RemoteConfigRepository
import com.spongycode.jamwave.data.SavedPlaylist
import com.spongycode.jamwave.data.SavedPlaylistStore
import com.spongycode.jamwave.data.toOutgoingItem
import com.spongycode.jamwave.data.OutgoingDismissSuggestion
import com.spongycode.jamwave.data.OutgoingMoveTrack
import com.spongycode.jamwave.data.OutgoingPause
import com.spongycode.jamwave.data.OutgoingReact
import com.spongycode.jamwave.data.OutgoingReady
import com.spongycode.jamwave.data.OutgoingRename
import com.spongycode.jamwave.data.OutgoingSeek
import com.spongycode.jamwave.data.OutgoingSeeking
import com.spongycode.jamwave.data.MyRoomsRequestDto
import com.spongycode.jamwave.data.ReactionDto
import com.spongycode.jamwave.data.OutgoingSetAutoplay
import com.spongycode.jamwave.data.OutgoingSetPublic
import com.spongycode.jamwave.data.OutgoingSetSuggestions
import com.spongycode.jamwave.data.OutgoingSimpleCmd
import com.spongycode.jamwave.data.OutgoingTrackCmd
import com.spongycode.jamwave.data.RoomListResponseDto
import com.spongycode.jamwave.data.RoomStateDto
import com.spongycode.jamwave.data.RoomSummaryDto
import com.spongycode.jamwave.data.protocolJson
import com.spongycode.jamwave.data.SearchFilter
import com.spongycode.jamwave.data.SeekingStatusDto
import com.spongycode.jamwave.data.TrackDto
import com.spongycode.jamwave.data.UpdateRepository
import com.spongycode.jamwave.data.UserPreferences
import com.spongycode.jamwave.data.YouTubeAudioRepository
import com.spongycode.jamwave.ui.ThemePreference
import com.spongycode.jamwave.ui.ThemeStyle
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

data class UndoDeleteEvent(
    val track: TrackDto,
    val originalIndex: Int,
    val wasActiveTrack: Boolean,
)

data class FloatingReaction(
    val id: Long,
    val emoji: String,
    val name: String,
    val xFraction: Float,
    val swayDirection: Float = 1f,
    val swayAmplitudeDp: Float = 16f,
    val swayCycles: Float = 1.5f,
)

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data object UpToDate : AppUpdateUiState
    data class Available(
        val info: AppVersionInfo,
        val forced: Boolean,
    ) : AppUpdateUiState
    data class Downloading(
        val info: AppVersionInfo,
        val progress: Float,
        val forced: Boolean,
    ) : AppUpdateUiState
    data class ReadyToInstall(
        val info: AppVersionInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean,
        val forced: Boolean,
    ) : AppUpdateUiState
    data class Error(
        val info: AppVersionInfo?,
        val message: String,
        val forced: Boolean,
    ) : AppUpdateUiState
}

sealed interface PlaylistImportState {
    data object Idle : PlaylistImportState
    data class Loading(val link: PlaylistLink) : PlaylistImportState
    data class Loaded(val link: PlaylistLink, val playlist: ImportedPlaylist) : PlaylistImportState
    data class Error(val link: PlaylistLink, val message: String) : PlaylistImportState
}

data class JamWaveUiState(
    val inRoom: Boolean = false,
    val displayName: String = "",
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val themeStyle: ThemeStyle = ThemeStyle.ROSE,
    val roomCode: String = "",
    val serverUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val connectionError: String? = null,
    val roomState: RoomStateDto? = null,
    val searchQuery: String = "",
    val searchFilter: SearchFilter = SearchFilter.SONGS,
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val searchResults: List<TrackDto> = emptyList(),
    /** Results for the Playlists chip; [isSearching] / [searchError] cover this search too. */
    val playlistResults: List<PlaylistSearchResult> = emptyList(),
    val lyricsQueueItemId: String? = null,
    val lyricsData: LyricsData? = null,
    val isLoadingLyrics: Boolean = false,
    val lyricsOffsetMs: Long = 0L,
    val localPlayerPositionMs: Long = 0L,
    val localPlayerDurationMs: Long = 0L,
    val isBufferingAudio: Boolean = false,
    val audioLoadError: String? = null,
    val bestRttMs: Long = 0L,
    val clockSynced: Boolean = false,
    val lastDriftMs: Long = 0L,
    val activePlaybackSpeed: Float = 1.0f,
    val localOutputOffsetMs: Long = 0L,
    val seekingNotice: String? = null,
    val pendingInvite: DeepLinkInvite? = null,
    /** An invite naming a different sync server; joined only after the user confirms. */
    val inviteToConfirm: DeepLinkInvite? = null,
    val isJoiningRoom: Boolean = false,
    val joinError: String? = null,
    val isLoadingSuggestions: Boolean = false,
    val localSuggestions: List<TrackDto> = emptyList(),
    val localSuggestionsSeedVideoId: String? = null,
    val localAutoplay: Boolean = true,
    val dismissedSuggestionVideoIds: Set<String> = emptySet(),
    val updateState: AppUpdateUiState = AppUpdateUiState.Idle,
    val playlistImport: PlaylistImportState = PlaylistImportState.Idle,
    /** True when [playlistImport] was opened from a playlist search result, not a pasted link. */
    val playlistImportFromSearch: Boolean = false,
    val savedPlaylists: List<SavedPlaylist> = emptyList(),
    val likedSongs: List<TrackDto> = emptyList(),
    val isRoomHost: Boolean = false,
    val publicRooms: List<RoomSummaryDto> = emptyList(),
    val myRooms: List<RoomSummaryDto> = emptyList(),
    val isLoadingLobbyRooms: Boolean = false,
    val reactions: List<FloatingReaction> = emptyList(),
    val sleepTimerEndMs: Long? = null,
    val sleepAfterTrack: Boolean = false,
) {
    val effectiveAutoplay: Boolean
        get() = if (roomState?.suggestionsSupported == true) roomState.autoplay else localAutoplay

    val effectiveSuggestions: List<TrackDto>
        get() {
            val room = roomState ?: return emptyList()
            val queuedIds = room.queue.map { it.videoId }.toHashSet()
            val raw = if (room.suggestionsSupported) room.suggestions else localSuggestions
            return raw.filterNot { it.videoId in queuedIds || it.videoId in dismissedSuggestionVideoIds }
        }
}

private sealed interface RoomCheckResult {
    data object Exists : RoomCheckResult
    data object NotFound : RoomCheckResult
    data class Error(val message: String) : RoomCheckResult
}

/**
 * Process-wide state hub bridging Jetpack Compose UI, WebSocket room sync, and Media3 service.
 */
object JamWaveCoordinator : RoomSocketListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var prefs: UserPreferences? = null

    var clientId: String = UUID.randomUUID().toString()
        private set
    val clockSync = ClockSyncTracker()
    private val wsClient = RoomWebSocketClient(clockSync, this)

    private val _uiState = MutableStateFlow(JamWaveUiState())
    val uiState: StateFlow<JamWaveUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _undoDeleteEvents = MutableSharedFlow<UndoDeleteEvent>(extraBufferCapacity = 8)
    val undoDeleteEvents: SharedFlow<UndoDeleteEvent> = _undoDeleteEvents.asSharedFlow()

    private var lastNotifiedStateVersion: Int = -1

    private var searchJob: Job? = null
    private var lastSearchedQuery: String? = null
    private var lastSearchedFilter: SearchFilter = SearchFilter.SONGS
    private var lyricsJob: Job? = null
    private var playlistJob: Job? = null
    private var sleepJob: Job? = null
    private var sleepAfterTrackItemId: String? = null
    private var reactionSeq: Long = 0L

    @Volatile
    private var playlistStore: SavedPlaylistStore? = null

    @Volatile
    private var likedStore: LikedSongsStore? = null

    /** Saved-playlist file I/O: off the main thread, one operation at a time. */
    private val playlistIo = Dispatchers.IO.limitedParallelism(1)
    private var suggestionsJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var seekingNoticeJob: Job? = null
    private var mediaController: MediaController? = null
    private var hasAutoCheckedUpdate = false
    private var suggestionsFetchingSeedId: String? = null
    private var lastAttemptedSuggestionSeedId: String? = null
    private var lastAutoplayTriggeredItemId: String? = null
    private val localRecentVideoIds = linkedSetOf<String>()

    @Volatile
    private var lastOptimisticSeekElapsedMs: Long = 0L

    @Volatile
    private var lastRoomStateElapsedMs: Long = 0L

    fun init(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val userPrefs = UserPreferences(appCtx)
        prefs = userPrefs
        clientId = userPrefs.getOrCreateClientId()
        _uiState.update {
            it.copy(
                displayName = userPrefs.getDisplayName(),
                themePreference = userPrefs.getThemePreference(),
                themeStyle = userPrefs.getThemeStyle(),
                serverUrl = userPrefs.getServerUrl(BuildConfig.DEFAULT_SERVER_URL),
            )
        }
        scope.launch(Dispatchers.IO) {
            UpdateRepository.cleanupStaleUpdateApks(appCtx.cacheDir)
        }
        val store = SavedPlaylistStore(FilePlaylistStorage(appCtx))
        playlistStore = store
        val lStore = LikedSongsStore(FilePlaylistStorage(appCtx, "liked_songs.json"))
        likedStore = lStore
        scope.launch(playlistIo) {
            val saved = store.getAll()
            val liked = lStore.getAll()
            _uiState.update { it.copy(savedPlaylists = saved, likedSongs = liked) }
        }
        refreshRemoteServerUrl(userPrefs)
    }

    /**
     * Asks the project website which sync server to use (once per process, from [init]) and caches
     * a valid answer. The current server only changes when no room is active or being joined;
     * otherwise the new value applies from the next room.
     */
    private fun refreshRemoteServerUrl(userPrefs: UserPreferences) {
        scope.launch {
            val remote = RemoteConfigRepository.fetchSyncServerUrl() ?: return@launch
            userPrefs.saveRemoteServerUrl(remote)
            val preferred = userPrefs.getServerUrl(BuildConfig.DEFAULT_SERVER_URL)
            _uiState.update {
                if (it.inRoom || it.isJoiningRoom || it.serverUrl == preferred) it
                else it.copy(serverUrl = preferred)
            }
        }
    }

    /** Checks `version.json` on the project website (never the sync server). */
    fun checkForAppUpdate(manual: Boolean = false) {
        val current = _uiState.value.updateState
        if (current is AppUpdateUiState.Downloading || current is AppUpdateUiState.ReadyToInstall) {
            return
        }
        if (!manual && hasAutoCheckedUpdate) return
        hasAutoCheckedUpdate = true

        if (manual) {
            _uiState.update { it.copy(updateState = AppUpdateUiState.Checking) }
        }
        updateCheckJob?.cancel()
        updateCheckJob = scope.launch {
            val result = UpdateRepository.checkForUpdate()
            result.fold(
                onSuccess = { info ->
                    val currentCode = BuildConfig.VERSION_CODE
                    if (UpdateRepository.isUpdateAvailable(info, currentCode)) {
                        val forced = UpdateRepository.isForceUpdateRequired(info, currentCode)
                        _uiState.update {
                            it.copy(updateState = AppUpdateUiState.Available(info, forced))
                        }
                    } else if (manual) {
                        _uiState.update { it.copy(updateState = AppUpdateUiState.UpToDate) }
                    } else {
                        _uiState.update { it.copy(updateState = AppUpdateUiState.Idle) }
                    }
                },
                onFailure = { err ->
                    if (manual) {
                        _uiState.update {
                            it.copy(
                                updateState = AppUpdateUiState.Error(
                                    info = null,
                                    message = err.message ?: "Could not check for updates",
                                    forced = false,
                                ),
                            )
                        }
                    }
                },
            )
        }
    }

    fun startAppUpdate(context: Context, info: AppVersionInfo) {
        if (updateDownloadJob?.isActive == true) return
        val appCtx = context.applicationContext
        val forced = UpdateRepository.isForceUpdateRequired(info, BuildConfig.VERSION_CODE)
        _uiState.update {
            it.copy(updateState = AppUpdateUiState.Downloading(info, 0f, forced))
        }

        var lastReportedPct = -1
        updateDownloadJob = scope.launch {
            val result = UpdateRepository.downloadApk(
                context = appCtx,
                info = info,
                onProgress = { progress ->
                    val pct = (progress * 100f).toInt()
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        _uiState.update { state ->
                            if (state.updateState is AppUpdateUiState.Downloading) {
                                state.copy(updateState = AppUpdateUiState.Downloading(info, progress, forced))
                            } else {
                                state
                            }
                        }
                    }
                },
            )
            result.fold(
                onSuccess = { apkFile ->
                    val allowed = UpdateRepository.canInstallPackages(appCtx)
                    _uiState.update {
                        it.copy(
                            updateState = AppUpdateUiState.ReadyToInstall(
                                info = info,
                                apkFile = apkFile,
                                needsInstallPermission = !allowed,
                                forced = forced,
                            ),
                        )
                    }
                    if (allowed) {
                        installPendingApk(appCtx)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            updateState = AppUpdateUiState.Error(
                                info = info,
                                message = err.message ?: "Download failed",
                                forced = forced,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun installPendingApk(context: Context) {
        val ready = _uiState.value.updateState as? AppUpdateUiState.ReadyToInstall ?: return
        val appCtx = context.applicationContext
        if (!ready.apkFile.exists()) {
            _uiState.update {
                it.copy(
                    updateState = AppUpdateUiState.Available(ready.info, ready.forced),
                )
            }
            return
        }
        if (!UpdateRepository.canInstallPackages(appCtx)) {
            _uiState.update {
                it.copy(updateState = ready.copy(needsInstallPermission = true))
            }
            return
        }
        _uiState.update {
            it.copy(updateState = ready.copy(needsInstallPermission = false))
        }
        runCatching {
            context.startActivity(UpdateRepository.createInstallApkIntent(appCtx, ready.apkFile))
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    updateState = AppUpdateUiState.Error(
                        info = ready.info,
                        message = err.message ?: "Could not launch installer",
                        forced = ready.forced,
                    ),
                )
            }
        }
    }

    fun onInstallPermissionResult(context: Context) {
        val ready = _uiState.value.updateState as? AppUpdateUiState.ReadyToInstall ?: return
        if (UpdateRepository.canInstallPackages(context.applicationContext)) {
            installPendingApk(context)
        }
    }

    fun dismissAppUpdate(context: Context) {
        val cur = _uiState.value.updateState
        val isForced = when (cur) {
            is AppUpdateUiState.Available -> cur.forced
            is AppUpdateUiState.Downloading -> cur.forced
            is AppUpdateUiState.ReadyToInstall -> cur.forced
            is AppUpdateUiState.Error -> cur.forced
            else -> false
        }
        if (isForced) return
        val appCtx = context.applicationContext
        updateDownloadJob?.cancel()
        _uiState.update { it.copy(updateState = AppUpdateUiState.Idle) }
        scope.launch(Dispatchers.IO) {
            UpdateRepository.cleanupStaleUpdateApks(appCtx.cacheDir)
        }
    }

    fun saveDisplayName(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        prefs?.saveDisplayName(cleanName)
        _uiState.update { it.copy(displayName = cleanName) }
    }

    fun setThemePreference(pref: ThemePreference) {
        prefs?.saveThemePreference(pref)
        _uiState.update { it.copy(themePreference = pref) }
    }

    fun setThemeStyle(style: ThemeStyle) {
        prefs?.saveThemeStyle(style)
        _uiState.update { it.copy(themeStyle = style) }
    }

    fun renameInRoom(newName: String) {
        val cleanName = newName.trim().take(32)
        if (cleanName.isEmpty()) return
        saveDisplayName(cleanName)
        wsClient.updateDisplayName(cleanName)
        if (_uiState.value.inRoom) {
            wsClient.send(OutgoingRename(name = cleanName))
        }
    }

    fun ensurePlaybackServiceBound(context: Context) {
        if (mediaController?.isConnected == true) return
        mediaController = null
        val appCtx = context.applicationContext
        val token = SessionToken(appCtx, ComponentName(appCtx, JamWavePlaybackService::class.java))
        val future = MediaController.Builder(appCtx, token)
            .setListener(
                object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        if (mediaController === controller) {
                            mediaController = null
                        }
                    }
                },
            )
            .buildAsync()
        future.addListener(
            {
                try {
                    mediaController = future.get()
                } catch (_: Exception) {
                }
            },
            appCtx.mainExecutor,
        )
    }

    fun createRoom(context: Context, serverUrl: String) {
        enterRoom(
            context = context,
            roomCode = generateRoomCode(),
            serverUrl = serverUrl,
            create = true,
        )
    }

    fun setPendingInvite(invite: DeepLinkInvite?) {
        _uiState.update { it.copy(pendingInvite = invite) }
    }

    /** True when [invite] names a sync server other than the current one, so the user must confirm. */
    fun inviteNeedsConfirmation(invite: DeepLinkInvite): Boolean {
        val linkServer = invite.serverUrl ?: return false
        return !isSameServer(linkServer, _uiState.value.serverUrl)
    }

    fun setInviteToConfirm(invite: DeepLinkInvite?) {
        _uiState.update { it.copy(inviteToConfirm = invite, pendingInvite = null) }
    }

    /**
     * Joins an invite link's room. A link-supplied server is used for this session only and is
     * never saved as the default.
     */
    fun joinInvite(context: Context, invite: DeepLinkInvite) {
        _uiState.update { it.copy(inviteToConfirm = null) }
        joinRoom(
            context = context,
            roomCode = invite.roomCode,
            serverUrl = invite.serverUrl ?: _uiState.value.serverUrl,
            persistServer = false,
        )
    }

    private fun isSameServer(a: String, b: String): Boolean =
        DeepLinkParser.normalizeHttpBaseUrl(a).trimEnd('/')
            .equals(DeepLinkParser.normalizeHttpBaseUrl(b).trimEnd('/'), ignoreCase = true)

    /** The default server from [UserPreferences.getServerUrl] (an invite's server is never saved). */
    private fun savedServerUrl(): String =
        prefs?.getServerUrl(BuildConfig.DEFAULT_SERVER_URL) ?: BuildConfig.DEFAULT_SERVER_URL

    fun clearJoinError() {
        _uiState.update { it.copy(joinError = null) }
    }

    /** [persistServer] false keeps [serverUrl] for this session only (invite links). */
    fun joinRoom(context: Context, roomCode: String, serverUrl: String, persistServer: Boolean = true) {
        val cleanCode = roomCode.trim().uppercase().filter { it.isLetterOrDigit() }.take(8)
        if (cleanCode.length < 3) {
            if (_uiState.value.inRoom) {
                _toastEvents.tryEmit("Invalid room code")
            } else {
                _uiState.update { it.copy(joinError = "Enter a valid room code", pendingInvite = null) }
            }
            return
        }
        if (_uiState.value.isJoiningRoom) return

        val appContext = context.applicationContext
        val cleanUrl = serverUrl.trim().ifEmpty { BuildConfig.DEFAULT_SERVER_URL }
        _uiState.update { it.copy(isJoiningRoom = true, joinError = null) }

        scope.launch {
            val check = withContext(Dispatchers.IO) { checkRoomExists(cleanUrl, cleanCode) }
            _uiState.update { it.copy(isJoiningRoom = false) }
            when (check) {
                RoomCheckResult.Exists -> enterRoom(
                    context = appContext,
                    roomCode = cleanCode,
                    serverUrl = cleanUrl,
                    create = false,
                    persistServer = persistServer,
                )
                RoomCheckResult.NotFound -> {
                    val msg = "Room $cleanCode doesn't exist or has expired"
                    _uiState.update { it.copy(pendingInvite = null) }
                    if (_uiState.value.inRoom) {
                        _toastEvents.tryEmit(msg)
                    } else {
                        _uiState.update { it.copy(joinError = msg) }
                    }
                }
                is RoomCheckResult.Error -> {
                    _uiState.update { it.copy(pendingInvite = null) }
                    if (_uiState.value.inRoom) {
                        _toastEvents.tryEmit(check.message)
                    } else {
                        _uiState.update { it.copy(joinError = check.message) }
                    }
                }
            }
        }
    }

    private fun enterRoom(
        context: Context,
        roomCode: String,
        serverUrl: String,
        create: Boolean,
        persistServer: Boolean = true,
    ) {
        val cleanName = _uiState.value.displayName.trim().ifEmpty { "Listener" }
        val cleanCode = roomCode.trim().uppercase().ifEmpty { generateRoomCode() }
        val cleanUrl = serverUrl.trim().ifEmpty { BuildConfig.DEFAULT_SERVER_URL }
        if (persistServer) {
            prefs?.saveServerUrl(cleanUrl)
        }

        ensurePlaybackServiceBound(context)
        lyricsJob?.cancel()
        suggestionsJob?.cancel()
        suggestionsFetchingSeedId = null
        lastAttemptedSuggestionSeedId = null
        lastAutoplayTriggeredItemId = null
        localRecentVideoIds.clear()
        lastNotifiedStateVersion = -1
        prefs?.recordRoomCode(cleanCode)
        val hasHostToken = prefs?.getHostToken(cleanCode) != null
        _uiState.update {
            it.copy(
                inRoom = true,
                displayName = cleanName,
                roomCode = cleanCode,
                serverUrl = cleanUrl,
                isRoomHost = hasHostToken,
                connectionError = null,
                roomState = null,
                audioLoadError = null,
                lyricsQueueItemId = null,
                lyricsData = null,
                isLoadingLyrics = false,
                lyricsOffsetMs = 0L,
                lastDriftMs = 0L,
                bestRttMs = 0L,
                clockSynced = false,
                pendingInvite = null,
                isJoiningRoom = false,
                joinError = null,
                isLoadingSuggestions = false,
                localSuggestions = emptyList(),
                localSuggestionsSeedVideoId = null,
                localAutoplay = true,
                dismissedSuggestionVideoIds = emptySet(),
            )
        }
        wsClient.connect(cleanUrl, cleanCode, clientId, cleanName, createRoom = create)
    }

    private fun checkRoomExists(serverUrl: String, roomCode: String): RoomCheckResult {
        val httpBase = DeepLinkParser.normalizeHttpBaseUrl(serverUrl)
        val request = Request.Builder()
            .url("$httpBase/rooms/$roomCode")
            .get()
            .build()
        return try {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> RoomCheckResult.Exists
                    response.code == 404 -> RoomCheckResult.NotFound
                    else -> RoomCheckResult.Error("Server returned HTTP ${response.code}")
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            RoomCheckResult.Error("Could not reach sync server")
        }
    }

    fun leaveRoom() {
        sleepJob?.cancel()
        sleepJob = null
        sleepAfterTrackItemId = null
        lyricsJob?.cancel()
        suggestionsJob?.cancel()
        suggestionsFetchingSeedId = null
        lastAttemptedSuggestionSeedId = null
        lastAutoplayTriggeredItemId = null
        localRecentVideoIds.clear()
        wsClient.disconnect()
        lastNotifiedStateVersion = -1
        _uiState.update {
            JamWaveUiState(
                displayName = it.displayName,
                themePreference = it.themePreference,
                themeStyle = it.themeStyle,
                // Back to the saved default: an invite's server was for that session only.
                serverUrl = savedServerUrl(),
                localOutputOffsetMs = it.localOutputOffsetMs,
                searchFilter = it.searchFilter,
                updateState = it.updateState,
                // Saved playlists live on the device, not in the room: keep them across rooms.
                savedPlaylists = it.savedPlaylists,
            )
        }
    }

    /**
     * Switches the search chip. [force] re-runs the search even when [filter] is already active
     * (coming back from the Saved tab, which does no network).
     */
    fun setSearchFilter(filter: SearchFilter, force: Boolean = false) {
        if (_uiState.value.searchFilter == filter && !force) return
        _uiState.update { it.copy(searchFilter = filter, searchError = null) }
        if (_uiState.value.playlistImportFromSearch) clearPlaylistImport()
        val query = _uiState.value.searchQuery
        if (query.trim().length >= 2) {
            searchSongs(query, immediate = true, filter = filter)
        }
    }

    /**
     * Runs the search for the active chip: songs / videos, or YouTube playlists for
     * [SearchFilter.PLAYLISTS]. A pasted playlist link opens the import preview instead.
     * [offline] (the Saved tab) only records the query and handles pasted links: no search.
     */
    fun searchSongs(
        query: String,
        immediate: Boolean = false,
        filter: SearchFilter = _uiState.value.searchFilter,
        offline: Boolean = false,
    ) {
        val trimmed = query.trim()
        _uiState.update { it.copy(searchQuery = query, searchFilter = filter, searchError = null) }

        val playlistLink = PlaylistLinkParser.parse(trimmed)
        if (playlistLink != null) {
            searchJob?.cancel()
            lastSearchedQuery = null
            _uiState.update {
                it.copy(searchResults = emptyList(), playlistResults = emptyList(), isSearching = false)
            }
            loadPlaylist(playlistLink, fromSearch = false)
            return
        }
        if (_uiState.value.playlistImport != PlaylistImportState.Idle) {
            clearPlaylistImport()
        }

        if (offline) {
            searchJob?.cancel()
            _uiState.update { it.copy(isSearching = false) }
            return
        }

        if (trimmed.length < 2) {
            searchJob?.cancel()
            lastSearchedQuery = null
            _uiState.update {
                it.copy(searchResults = emptyList(), playlistResults = emptyList(), isSearching = false)
            }
            return
        }

        if (filter == SearchFilter.PLAYLISTS) {
            searchPlaylists(trimmed, immediate)
            return
        }

        YouTubeAudioRepository.getCachedSearch(trimmed, filter)?.let { cached ->
            searchJob?.cancel()
            lastSearchedQuery = trimmed
            lastSearchedFilter = filter
            _uiState.update { it.copy(searchResults = cached, isSearching = false, searchError = null) }
            return
        }

        if (!immediate &&
            filter == lastSearchedFilter &&
            trimmed.equals(lastSearchedQuery, ignoreCase = true) &&
            _uiState.value.searchResults.isNotEmpty()
        ) {
            return
        }

        searchJob?.cancel()
        searchJob = scope.launch {
            if (!immediate) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            _uiState.update { it.copy(isSearching = true, searchError = null) }
            try {
                val results = YouTubeAudioRepository.searchTracks(trimmed, filter)
                lastSearchedQuery = trimmed
                lastSearchedFilter = filter
                _uiState.update { it.copy(searchResults = results, isSearching = false) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchError = e.message ?: "YouTube search failed",
                    )
                }
            }
        }
    }

    private fun searchPlaylists(trimmed: String, immediate: Boolean) {
        YouTubeAudioRepository.getCachedPlaylistSearch(trimmed)?.let { cached ->
            searchJob?.cancel()
            lastSearchedQuery = trimmed
            lastSearchedFilter = SearchFilter.PLAYLISTS
            _uiState.update { it.copy(playlistResults = cached, isSearching = false, searchError = null) }
            return
        }

        if (!immediate &&
            lastSearchedFilter == SearchFilter.PLAYLISTS &&
            trimmed.equals(lastSearchedQuery, ignoreCase = true) &&
            _uiState.value.playlistResults.isNotEmpty()
        ) {
            return
        }

        searchJob?.cancel()
        searchJob = scope.launch {
            if (!immediate) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            _uiState.update { it.copy(isSearching = true, searchError = null) }
            try {
                val results = YouTubeAudioRepository.searchPlaylists(trimmed)
                lastSearchedQuery = trimmed
                lastSearchedFilter = SearchFilter.PLAYLISTS
                _uiState.update { it.copy(playlistResults = results, isSearching = false) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchError = e.message ?: "YouTube playlist search failed",
                    )
                }
            }
        }
    }

    /** Opens the import preview for a playlist search result; its results stay in [JamWaveUiState.playlistResults]. */
    fun openPlaylistSearchResult(result: PlaylistSearchResult) {
        val link = PlaylistLinkParser.parse(result.url) ?: PlaylistLinkParser.parse(result.playlistId) ?: return
        loadPlaylist(link, fromSearch = true)
    }

    private fun loadPlaylist(link: PlaylistLink, fromSearch: Boolean) {
        _uiState.update { it.copy(playlistImportFromSearch = fromSearch) }
        when (val current = _uiState.value.playlistImport) {
            is PlaylistImportState.Loading -> if (current.link == link) return
            is PlaylistImportState.Loaded -> if (current.link == link) return
            else -> Unit
        }
        playlistJob?.cancel()
        YouTubeAudioRepository.getCachedPlaylist(link)?.let { cached ->
            _uiState.update { it.copy(playlistImport = PlaylistImportState.Loaded(link, cached)) }
            return
        }
        _uiState.update { it.copy(playlistImport = PlaylistImportState.Loading(link)) }
        playlistJob = scope.launch {
            val next = try {
                val playlist = YouTubeAudioRepository.fetchPlaylist(link)
                if (playlist.tracks.isEmpty()) {
                    PlaylistImportState.Error(link, PLAYLIST_ERROR_MESSAGE)
                } else {
                    PlaylistImportState.Loaded(link, playlist)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                PlaylistImportState.Error(link, PLAYLIST_ERROR_MESSAGE)
            }
            _uiState.update { it.copy(playlistImport = next) }
        }
    }

    fun retryPlaylistImport() {
        val link = (_uiState.value.playlistImport as? PlaylistImportState.Error)?.link ?: return
        _uiState.update { it.copy(playlistImport = PlaylistImportState.Idle) }
        loadPlaylist(link, fromSearch = _uiState.value.playlistImportFromSearch)
    }

    /** Closes the import preview (e.g. "Back to results"); search results are kept. */
    fun clearPlaylistImport() {
        playlistJob?.cancel()
        _uiState.update { it.copy(playlistImport = PlaylistImportState.Idle, playlistImportFromSearch = false) }
    }

    fun ensureLyricsLoaded(track: TrackDto?) {
        if (track == null) {
            lyricsJob?.cancel()
            _uiState.update {
                it.copy(
                    lyricsQueueItemId = null,
                    lyricsData = null,
                    isLoadingLyrics = false,
                    lyricsOffsetMs = 0L,
                )
            }
            return
        }
        val state = _uiState.value
        if (state.lyricsQueueItemId == track.queueItemId &&
            (state.isLoadingLyrics || state.lyricsData != null)
        ) {
            return
        }

        lyricsJob?.cancel()
        LyricsRepository.getCached(track.videoId)?.let { cached ->
            _uiState.update {
                it.copy(
                    lyricsQueueItemId = track.queueItemId,
                    lyricsData = cached,
                    isLoadingLyrics = false,
                    lyricsOffsetMs = 0L,
                )
            }
            return
        }

        val targetItemId = track.queueItemId
        _uiState.update {
            it.copy(
                lyricsQueueItemId = targetItemId,
                lyricsData = null,
                isLoadingLyrics = true,
                lyricsOffsetMs = 0L,
            )
        }
        lyricsJob = scope.launch {
            val fetched = try {
                LyricsRepository.fetchLyrics(
                    track = track,
                    subtitleUrlProvider = { YouTubeAudioRepository.getCachedSubtitleUrl(track.videoId) },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
            _uiState.update { current ->
                if (current.lyricsQueueItemId != targetItemId) {
                    current
                } else {
                    current.copy(lyricsData = fetched, isLoadingLyrics = false)
                }
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        _uiState.update {
            it.copy(lyricsOffsetMs = (it.lyricsOffsetMs + deltaMs).coerceIn(-90_000L, 90_000L))
        }
    }

    fun resetLyricsOffset() {
        _uiState.update { it.copy(lyricsOffsetMs = 0L) }
    }

    fun syncLyricsToLine(line: LyricLine): Long {
        val pos = _uiState.value.localPlayerPositionMs
        val newOffset = (pos - line.timeMs).coerceIn(-90_000L, 90_000L)
        _uiState.update { it.copy(lyricsOffsetMs = newOffset) }
        return newOffset
    }

    fun addTrack(track: TrackDto, playNow: Boolean) {
        val room = _uiState.value.roomState
        val version = room?.stateVersion ?: 0
        if (playNow && track.addedBy != "Autoplay") {
            lastAttemptedSuggestionSeedId = null
        }
        _uiState.update { cur ->
            val cleanedDismissed = cur.dismissedSuggestionVideoIds - track.videoId
            if (room?.suggestionsSupported != true) {
                val remaining = if (playNow && track.addedBy != "Autoplay") {
                    emptyList()
                } else {
                    cur.localSuggestions.filterNot { it.videoId == track.videoId }
                }
                cur.copy(
                    dismissedSuggestionVideoIds = cleanedDismissed,
                    localSuggestions = remaining,
                    localSuggestionsSeedVideoId = if (playNow && track.addedBy != "Autoplay") {
                        null
                    } else {
                        cur.localSuggestionsSeedVideoId
                    },
                )
            } else {
                cur.copy(dismissedSuggestionVideoIds = cleanedDismissed)
            }
        }
        wsClient.send(OutgoingAddTrack(baseStateVersion = version, playNow = playNow, track = track))
    }

    fun playNext(track: TrackDto) {
        val room = _uiState.value.roomState
        val version = room?.stateVersion ?: 0
        val insertIndex = room?.trackIndex?.takeIf { it >= 0 }?.plus(1)
        val labelled = track.copy(addedBy = _uiState.value.displayName.ifBlank { track.addedBy })
        _uiState.update { cur ->
            cur.copy(
                dismissedSuggestionVideoIds = cur.dismissedSuggestionVideoIds - track.videoId,
                localSuggestions = cur.localSuggestions.filterNot { it.videoId == track.videoId },
            )
        }
        wsClient.send(
            OutgoingAddTrack(
                baseStateVersion = version,
                playNow = false,
                track = labelled,
                insertIndex = insertIndex,
            ),
        )
        _toastEvents.tryEmit("Playing next: ${track.title}")
    }

    fun sendReaction(emoji: String) {
        val name = _uiState.value.displayName.ifBlank { "You" }
        pushFloatingReaction(emoji, name)
        wsClient.send(OutgoingReact(emoji = emoji))
    }

    fun setSleepTimer(minutes: Int?, afterTrack: Boolean) {
        sleepJob?.cancel()
        sleepJob = null
        sleepAfterTrackItemId = null
        if (afterTrack) {
            val activeId = _uiState.value.roomState?.currentTrack?.queueItemId
            if (activeId == null) {
                _uiState.update { it.copy(sleepTimerEndMs = null, sleepAfterTrack = false) }
                _toastEvents.tryEmit("No track playing right now")
                return
            }
            sleepAfterTrackItemId = activeId
            _uiState.update { it.copy(sleepTimerEndMs = null, sleepAfterTrack = true) }
            _toastEvents.tryEmit("Sleep timer: after current track")
            return
        }
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerEndMs = null, sleepAfterTrack = false) }
            _toastEvents.tryEmit("Sleep timer off")
            return
        }
        val durationMs = minutes * 60_000L
        val endMs = System.currentTimeMillis() + durationMs
        _uiState.update { it.copy(sleepTimerEndMs = endMs, sleepAfterTrack = false) }
        _toastEvents.tryEmit("Sleep timer: $minutes min")
        sleepJob = scope.launch {
            delay(durationMs)
            _toastEvents.tryEmit("Sleep timer ended")
            leaveRoom()
        }
    }

    private fun pushFloatingReaction(emoji: String, name: String) {
        val id = ++reactionSeq
        val rng = kotlin.random.Random
        val xFraction = 0.14f + rng.nextFloat() * 0.72f
        val swayDirection = if (rng.nextBoolean()) 1f else -1f
        val swayAmplitudeDp = 4f + rng.nextFloat() * 6f
        val swayCycles = 0.6f + rng.nextFloat() * 0.5f
        _uiState.update { cur ->
            cur.copy(
                reactions = (cur.reactions.takeLast(14) + FloatingReaction(
                    id = id,
                    emoji = emoji,
                    name = name,
                    xFraction = xFraction,
                    swayDirection = swayDirection,
                    swayAmplitudeDp = swayAmplitudeDp,
                    swayCycles = swayCycles,
                )),
            )
        }
        scope.launch {
            delay(2200L)
            _uiState.update { cur ->
                cur.copy(reactions = cur.reactions.filterNot { it.id == id })
            }
        }
    }

    /**
     * Adds many tracks as one room action (playlist import / saved playlist).
     * [position] is [OutgoingAddTracks.POSITION_END] or [OutgoingAddTracks.POSITION_NEXT].
     * Returns the number of tracks sent (capped at [OutgoingAddTracks.MAX_TRACKS]).
     */
    fun addTracks(tracks: List<TrackDto>, position: String, label: String): Int {
        val items = tracks
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() }
            .take(OutgoingAddTracks.MAX_TRACKS)
            .map { it.toOutgoingItem() }
        if (items.isEmpty()) return 0
        val cleanPosition = if (position == OutgoingAddTracks.POSITION_NEXT) {
            OutgoingAddTracks.POSITION_NEXT
        } else {
            OutgoingAddTracks.POSITION_END
        }
        val addedIds = items.map { it.videoId }.toHashSet()
        _uiState.update { cur ->
            cur.copy(
                dismissedSuggestionVideoIds = cur.dismissedSuggestionVideoIds - addedIds,
                localSuggestions = cur.localSuggestions.filterNot { it.videoId in addedIds },
            )
        }
        val sent = wsClient.send(
            OutgoingAddTracks(
                tracks = items,
                position = cleanPosition,
                label = label.trim().take(80),
            ),
        )
        return if (sent) items.size else 0
    }

    /**
     * Saves (or updates, by source URL) an imported playlist off the main thread.
     * [onSaved] runs on the main thread once it is stored; a full store shows a toast instead.
     */
    fun saveImportedPlaylist(playlist: ImportedPlaylist, onSaved: (SavedPlaylist) -> Unit = {}) {
        val store = playlistStore ?: return
        scope.launch {
            val saved = updateSavedPlaylists {
                val existing = store.findBySourceUrl(playlist.sourceUrl)
                store.save(
                    name = existing?.name ?: playlist.title,
                    tracks = playlist.tracks,
                    sourceUrl = playlist.sourceUrl,
                )
            }
            if (saved != null) onSaved(saved)
        }
    }

    /** Saves the current queue as a playlist off the main thread; [onSaved] runs on main. */
    fun saveQueueAsPlaylist(name: String, onSaved: (SavedPlaylist) -> Unit = {}) {
        val store = playlistStore ?: return
        val queue = _uiState.value.roomState?.queue.orEmpty()
        if (queue.isEmpty()) return
        scope.launch {
            val saved = updateSavedPlaylists { store.save(name = name, tracks = queue, sourceUrl = null) }
            if (saved != null) onSaved(saved)
        }
    }

    fun renameSavedPlaylist(id: String, newName: String) {
        val store = playlistStore ?: return
        scope.launch { updateSavedPlaylists { store.rename(id, newName) } }
    }

    fun deleteSavedPlaylist(id: String) {
        val store = playlistStore ?: return
        scope.launch { updateSavedPlaylists { store.delete(id) } }
    }

    fun toggleLike(track: TrackDto) {
        val store = likedStore ?: return
        if (track.videoId.isBlank()) return
        scope.launch {
            val (liked, updated) = withContext(playlistIo) { store.toggle(track) }
            _uiState.update { it.copy(likedSongs = updated) }
            _toastEvents.tryEmit(if (liked) "Saved to Liked Songs" else "Removed from Liked Songs")
        }
    }

    /**
     * Runs [op] on the serial playlist I/O dispatcher, then publishes the store's current list.
     * Serial, so updates land in the order they were requested. Returns [op]'s result, or null
     * when the store is full (a toast explains why).
     */
    private suspend fun <T> updateSavedPlaylists(op: () -> T): T? {
        val store = playlistStore ?: return null
        val (result, all) = withContext(playlistIo) {
            val result = try {
                op()
            } catch (e: PlaylistLimitException) {
                _toastEvents.tryEmit(e.message ?: "Too many saved playlists")
                null
            }
            result to store.getAll()
        }
        _uiState.update { it.copy(savedPlaylists = all) }
        return result
    }

    fun dismissSuggestion(track: TrackDto) {
        val room = _uiState.value.roomState ?: return
        recordLocalRecent(track.videoId)
        _uiState.update { cur ->
            val updatedDismissed = cur.dismissedSuggestionVideoIds + track.videoId
            val updatedLocal = cur.localSuggestions.filterNot { it.videoId == track.videoId }
            val updatedRoom = if (room.suggestionsSupported) {
                room.copy(suggestions = room.suggestions.filterNot { it.videoId == track.videoId })
            } else {
                room
            }
            cur.copy(
                roomState = updatedRoom,
                localSuggestions = updatedLocal,
                dismissedSuggestionVideoIds = updatedDismissed,
            )
        }
        if (room.suggestionsSupported) {
            wsClient.send(OutgoingDismissSuggestion(videoId = track.videoId))
        }
    }

    fun setAutoplay(enabled: Boolean) {
        val room = _uiState.value.roomState ?: return
        if (room.suggestionsSupported) {
            wsClient.send(OutgoingSetAutoplay(enabled = enabled))
        } else {
            _uiState.update { it.copy(localAutoplay = enabled) }
        }
    }

    fun toggleRoomPublic() {
        val room = _uiState.value.roomState ?: return
        val token = prefs?.getHostToken(room.roomCode) ?: return
        val next = !room.isPublic
        wsClient.send(OutgoingSetPublic(isPublic = next, hostToken = token))
        _toastEvents.tryEmit(if (next) "Room is now public" else "Room is now private")
    }

    fun refreshLobbyRooms(serverUrlOverride: String? = null) {
        val rawUrl = (serverUrlOverride ?: _uiState.value.serverUrl).trim().ifBlank { BuildConfig.DEFAULT_SERVER_URL }
        val httpBase = DeepLinkParser.normalizeHttpBaseUrl(rawUrl)
        val recentCodes = prefs?.getRecentRoomCodes().orEmpty()
        _uiState.update { it.copy(isLoadingLobbyRooms = true) }
        scope.launch {
            val (pubList, myList) = withContext(Dispatchers.IO) {
                val pub = fetchPublicRooms(httpBase)
                val mine = if (recentCodes.isNotEmpty()) fetchMyRooms(httpBase, recentCodes) else emptyList()
                pub to mine
            }
            _uiState.update {
                it.copy(
                    publicRooms = pubList ?: it.publicRooms,
                    myRooms = myList ?: if (recentCodes.isEmpty()) emptyList() else it.myRooms,
                    isLoadingLobbyRooms = false,
                )
            }
        }
    }

    private fun fetchPublicRooms(httpBase: String): List<RoomSummaryDto>? {
        val request = Request.Builder().url("$httpBase/public-rooms").get().build()
        return runCatching {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                protocolJson.decodeFromString(RoomListResponseDto.serializer(), body).rooms
            }
        }.getOrNull()
    }

    private fun fetchMyRooms(httpBase: String, codes: List<String>): List<RoomSummaryDto>? {
        val jsonBody = protocolJson.encodeToString(MyRoomsRequestDto.serializer(), MyRoomsRequestDto(codes))
        val request = Request.Builder()
            .url("$httpBase/my-rooms")
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                protocolJson.decodeFromString(RoomListResponseDto.serializer(), body).rooms
            }
        }.getOrNull()
    }

    fun promoteSuggestion(track: TrackDto, playNow: Boolean) {
        val labelled = track.copy(addedBy = _uiState.value.displayName.ifBlank { track.addedBy })
        addTrack(labelled, playNow = playNow)
    }

    fun selectTrack(queueItemId: String) {
        val version = _uiState.value.roomState?.stateVersion ?: return
        wsClient.send(OutgoingTrackCmd("CMD_SELECT_TRACK", version, queueItemId))
    }

    fun removeTrack(queueItemId: String) {
        val room = _uiState.value.roomState ?: return
        val index = room.queue.indexOfFirst { it.queueItemId == queueItemId }
        if (index == -1) return
        val removed = room.queue[index]
        val wasActive = index == room.trackIndex

        val updatedQueue = room.queue.toMutableList().apply { removeAt(index) }
        val updatedTrackIndex = when {
            updatedQueue.isEmpty() -> -1
            index < room.trackIndex -> room.trackIndex - 1
            index == room.trackIndex -> index.coerceAtMost(updatedQueue.lastIndex)
            else -> room.trackIndex
        }
        _uiState.update {
            it.copy(
                roomState = room.copy(
                    queue = updatedQueue,
                    trackIndex = updatedTrackIndex,
                ),
            )
        }
        wsClient.send(OutgoingTrackCmd("CMD_REMOVE_TRACK", room.stateVersion, queueItemId))
        _undoDeleteEvents.tryEmit(UndoDeleteEvent(removed, index, wasActive))
    }

    fun undoRemoveTrack(event: UndoDeleteEvent) {
        val version = _uiState.value.roomState?.stateVersion ?: 0
        wsClient.send(
            OutgoingAddTrack(
                baseStateVersion = version,
                playNow = event.wasActiveTrack,
                track = event.track,
                insertIndex = event.originalIndex,
            ),
        )
    }

    fun moveTrack(queueItemId: String, toIndex: Int) {
        val room = _uiState.value.roomState ?: return
        val fromIndex = room.queue.indexOfFirst { it.queueItemId == queueItemId }
        if (fromIndex == -1) return
        val clampedTo = toIndex.coerceIn(0, room.queue.lastIndex)
        if (fromIndex == clampedTo) return

        val activeId = room.currentTrack?.queueItemId
        val updatedQueue = room.queue.toMutableList().apply {
            val item = removeAt(fromIndex)
            add(clampedTo, item)
        }
        val updatedTrackIndex = if (activeId != null) {
            updatedQueue.indexOfFirst { it.queueItemId == activeId }
        } else {
            room.trackIndex
        }
        // Apply optimistic order immediately so releasing a drag never snaps back before server echo.
        _uiState.update {
            it.copy(
                roomState = room.copy(
                    queue = updatedQueue,
                    trackIndex = updatedTrackIndex,
                ),
            )
        }
        wsClient.send(OutgoingMoveTrack(baseStateVersion = room.stateVersion, queueItemId = queueItemId, toIndex = clampedTo))
    }

    fun togglePlayPause() {
        val room = _uiState.value.roomState ?: return
        if (room.status == "PLAYING") {
            requestPause(_uiState.value.localPlayerPositionMs)
        } else {
            requestPlay()
        }
    }

    fun requestPlay() {
        val room = _uiState.value.roomState ?: return
        if (room.status != "PLAYING") {
            wsClient.send(OutgoingSimpleCmd("CMD_PLAY", room.stateVersion))
        }
    }

    fun requestPause(positionMs: Long = _uiState.value.localPlayerPositionMs) {
        val room = _uiState.value.roomState ?: return
        if (room.status == "PLAYING") {
            wsClient.send(
                OutgoingPause(
                    baseStateVersion = room.stateVersion,
                    positionMs = positionMs.coerceAtLeast(0L),
                ),
            )
        }
    }

    fun nextTrack() {
        val room = _uiState.value.roomState ?: return
        if (room.suggestionsSupported || room.trackIndex + 1 < room.queue.size) {
            wsClient.send(OutgoingSimpleCmd("CMD_NEXT", room.stateVersion))
        } else if (_uiState.value.effectiveAutoplay) {
            val nextSug = _uiState.value.effectiveSuggestions.firstOrNull() ?: return
            addTrack(nextSug.copy(addedBy = "Autoplay"), playNow = true)
        }
    }

    fun prevTrack() {
        val version = _uiState.value.roomState?.stateVersion ?: return
        wsClient.send(OutgoingSimpleCmd("CMD_PREV", version))
    }

    fun notifySeeking(isSeeking: Boolean) {
        wsClient.send(OutgoingSeeking(isSeeking = isSeeking))
    }

    fun seekByDelta(deltaMs: Long) {
        val room = _uiState.value.roomState ?: return
        val duration = _uiState.value.localPlayerDurationMs.takeIf { it > 0L }
            ?: room.currentTrack?.durationMs ?: 0L
        val target = (_uiState.value.localPlayerPositionMs + deltaMs).let { raw ->
            if (duration > 0L) raw.coerceIn(0L, duration) else raw.coerceAtLeast(0L)
        }
        commitSeek(target)
    }

    fun commitSeek(positionMs: Long) {
        val version = _uiState.value.roomState?.stateVersion ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        lastOptimisticSeekElapsedMs = SystemClock.elapsedRealtime()
        _uiState.update { it.copy(localPlayerPositionMs = clamped) }
        wsClient.send(OutgoingSeek(baseStateVersion = version, positionMs = clamped))
        wsClient.send(OutgoingSeeking(isSeeking = false))
    }

    fun adjustLocalOutputOffset(deltaMs: Long) {
        _uiState.update { state ->
            val next = (state.localOutputOffsetMs + deltaMs).coerceIn(-300L, 300L)
            state.copy(localOutputOffsetMs = next)
        }
    }

    internal fun sendClientReady(queueItemId: String) {
        wsClient.send(OutgoingReady(queueItemId = queueItemId))
    }

    internal fun sendTrackEnded(queueItemId: String, stateVersion: Int) {
        wsClient.send(OutgoingTrackCmd("CMD_TRACK_ENDED", stateVersion, queueItemId))
    }

    internal fun updatePlaybackTelemetry(
        positionMs: Long,
        durationMs: Long,
        isBufferingAudio: Boolean,
        driftMs: Long,
        speed: Float,
        audioError: String? = _uiState.value.audioLoadError,
    ) {
        val preserveOptimisticSeek =
            SystemClock.elapsedRealtime() - lastOptimisticSeekElapsedMs < 500L
        _uiState.update {
            it.copy(
                localPlayerPositionMs = if (preserveOptimisticSeek) it.localPlayerPositionMs else positionMs,
                localPlayerDurationMs = durationMs,
                isBufferingAudio = isBufferingAudio,
                lastDriftMs = driftMs,
                activePlaybackSpeed = speed,
                audioLoadError = audioError,
            )
        }
    }

    internal fun setAudioError(message: String?) {
        _uiState.update { it.copy(audioLoadError = message, isBufferingAudio = false) }
    }

    override fun onConnectionChanged(state: ConnectionState, errorMessage: String?) {
        _uiState.update { it.copy(connectionState = state, connectionError = errorMessage) }
    }

    override fun onRoomState(state: RoomStateDto) {
        lastRoomStateElapsedMs = SystemClock.elapsedRealtime()
        if (_uiState.value.sleepAfterTrack && sleepAfterTrackItemId != null) {
            if (state.currentTrack?.queueItemId != sleepAfterTrackItemId) {
                _toastEvents.tryEmit("Sleep timer ended")
                leaveRoom()
                return
            }
        }
        val receivedToken = state.hostToken?.takeIf { it.isNotBlank() }
        if (receivedToken != null) {
            prefs?.saveHostToken(state.roomCode, receivedToken)
        }
        val hadPriorState = lastNotifiedStateVersion != -1
        if (state.stateVersion > lastNotifiedStateVersion) {
            lastNotifiedStateVersion = state.stateVersion
            val actorId = state.lastActionClientId
            val actorName = state.lastActionBy
            val label = state.lastActionLabel
            if (hadPriorState &&
                actorId != null &&
                actorId != clientId &&
                !actorName.isNullOrBlank() &&
                !label.isNullOrBlank()
            ) {
                _toastEvents.tryEmit("$actorName $label")
            }
        }
        state.currentTrack?.videoId?.let { recordLocalRecent(it) }
        state.queue.forEach { recordLocalRecent(it.videoId) }

        val queuedIds = state.queue.map { it.videoId }.toHashSet()
        _uiState.update { cur ->
            val updatedLocal = if (state.queue.isEmpty()) {
                emptyList()
            } else {
                cur.localSuggestions.filterNot { it.videoId in queuedIds }
            }
            cur.copy(
                roomState = state,
                isRoomHost = cur.isRoomHost || receivedToken != null,
                localSuggestions = updatedLocal,
                localSuggestionsSeedVideoId = if (state.queue.isEmpty()) null else cur.localSuggestionsSeedVideoId,
            )
        }
        maybeRefreshSuggestions(state)
        maybeAutoPlayWhenQueueEnded(state)
    }

    private fun recordLocalRecent(videoId: String) {
        if (videoId.isBlank()) return
        localRecentVideoIds.remove(videoId)
        localRecentVideoIds.add(videoId)
        while (localRecentVideoIds.size > 40) {
            val oldest = localRecentVideoIds.firstOrNull() ?: break
            localRecentVideoIds.remove(oldest)
        }
    }

    private fun maybeRefreshSuggestions(state: RoomStateDto) {
        val seedTrack = state.currentTrack ?: state.queue.lastOrNull()
        if (seedTrack == null) {
            suggestionsJob?.cancel()
            suggestionsFetchingSeedId = null
            lastAttemptedSuggestionSeedId = null
            return
        }
        val seedVideoId = seedTrack.videoId
        if (suggestionsFetchingSeedId == seedVideoId && suggestionsJob?.isActive == true) {
            return
        }

        val currentUi = _uiState.value
        val needsRefresh = if (state.suggestionsSupported) {
            val needInitialForNewSeed = state.suggestionsSeedVideoId == null && state.suggestions.isEmpty()
            val needTopUp = state.suggestions.size < 4
            (needInitialForNewSeed || needTopUp) && lastAttemptedSuggestionSeedId != seedVideoId
        } else {
            val queuedIds = state.queue.map { it.videoId }.toHashSet()
            val validLocal = currentUi.localSuggestions.filterNot { it.videoId in queuedIds }
            val needInitial = currentUi.localSuggestionsSeedVideoId == null && validLocal.isEmpty()
            val needTopUp = validLocal.size < 4
            (needInitial || needTopUp) && lastAttemptedSuggestionSeedId != seedVideoId
        }
        if (!needsRefresh) return

        suggestionsJob?.cancel()
        suggestionsFetchingSeedId = seedVideoId
        lastAttemptedSuggestionSeedId = seedVideoId
        _uiState.update { it.copy(isLoadingSuggestions = true) }

        suggestionsJob = scope.launch {
            try {
                val roomBefore = _uiState.value.roomState ?: return@launch
                val exclude = buildSet {
                    roomBefore.queue.forEach { add(it.videoId) }
                    addAll(localRecentVideoIds)
                    addAll(currentUi.dismissedSuggestionVideoIds)
                }
                var fetched = YouTubeAudioRepository.fetchSuggestions(seedVideoId, exclude)
                if (fetched.isEmpty()) {
                    val strictExclude = roomBefore.queue.map { it.videoId }.toSet() +
                        currentUi.dismissedSuggestionVideoIds
                    fetched = YouTubeAudioRepository.fetchSuggestions(seedVideoId, strictExclude)
                }

                val roomNow = _uiState.value.roomState ?: return@launch
                val stillRelevant = roomNow.currentTrack?.videoId == seedVideoId ||
                    roomNow.queue.lastOrNull()?.videoId == seedVideoId
                if (!stillRelevant) return@launch

                if (roomNow.suggestionsSupported) {
                    if (fetched.isNotEmpty()) {
                        wsClient.send(
                            OutgoingSetSuggestions(
                                seedVideoId = seedVideoId,
                                tracks = fetched.take(15),
                                replace = roomNow.suggestions.isEmpty() ||
                                    (roomNow.suggestionsSeedVideoId == null &&
                                        roomNow.currentTrack?.videoId == seedVideoId),
                            ),
                        )
                    }
                } else {
                    _uiState.update { cur ->
                        val qIds = cur.roomState?.queue?.map { it.videoId }?.toSet().orEmpty()
                        val existing = cur.localSuggestions.filterNot { it.videoId in qIds }
                        val existingIds = existing.map { it.videoId }.toHashSet()
                        val merged = (
                            existing + fetched.filterNot { it.videoId in existingIds || it.videoId in qIds }
                        ).take(15)
                        cur.copy(
                            localSuggestions = merged,
                            localSuggestionsSeedVideoId = seedVideoId,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            } finally {
                if (suggestionsFetchingSeedId == seedVideoId) {
                    suggestionsFetchingSeedId = null
                }
                _uiState.update { it.copy(isLoadingSuggestions = false) }
            }
        }
    }

    private fun maybeAutoPlayWhenQueueEnded(state: RoomStateDto) {
        if (state.suggestionsSupported) return
        val current = state.currentTrack ?: return
        if (!_uiState.value.localAutoplay) return
        if (state.status != "PAUSED" || state.lastActionLabel != "finished queue") return
        if (state.trackIndex != state.queue.lastIndex) return
        if (lastAutoplayTriggeredItemId == current.queueItemId) return

        val nextSug = _uiState.value.effectiveSuggestions.firstOrNull() ?: return
        lastAutoplayTriggeredItemId = current.queueItemId
        addTrack(nextSug.copy(addedBy = "Autoplay"), playNow = true)
    }

    override fun onSeekingStatus(status: SeekingStatusDto) {
        scope.launch {
            seekingNoticeJob?.cancel()
            if (!status.isSeeking) {
                _uiState.update { it.copy(seekingNotice = null) }
                return@launch
            }
            _uiState.update { it.copy(seekingNotice = "${status.name} is scrubbing...") }
            seekingNoticeJob = scope.launch {
                kotlinx.coroutines.delay(3000L)
                _uiState.update { it.copy(seekingNotice = null) }
            }
        }
    }

    override fun onReaction(reaction: ReactionDto) {
        scope.launch {
            pushFloatingReaction(reaction.emoji, reaction.name)
        }
    }

    override fun onClockUpdated(bestRttMs: Long, offsetMs: Long) {
        _uiState.update { it.copy(bestRttMs = bestRttMs, clockSynced = clockSync.isSynced) }
    }

    override fun onRoomRejected(message: String) {
        lyricsJob?.cancel()
        suggestionsJob?.cancel()
        suggestionsFetchingSeedId = null
        lastAttemptedSuggestionSeedId = null
        lastAutoplayTriggeredItemId = null
        localRecentVideoIds.clear()
        lastNotifiedStateVersion = -1
        _uiState.update {
            JamWaveUiState(
                displayName = it.displayName,
                themePreference = it.themePreference,
                themeStyle = it.themeStyle,
                // Back to the saved default: an invite's server was for that session only.
                serverUrl = savedServerUrl(),
                localOutputOffsetMs = it.localOutputOffsetMs,
                searchFilter = it.searchFilter,
                updateState = it.updateState,
                // Saved playlists live on the device, not in the room: keep them across rooms.
                savedPlaylists = it.savedPlaylists,
                joinError = message,
            )
        }
    }

    private const val SEARCH_DEBOUNCE_MS = 450L
    private const val PLAYLIST_ERROR_MESSAGE =
        "Couldn't open this playlist. Private playlists can't be imported; set it to unlisted and try again."

    fun generateRoomCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }

    fun currentEstimatedServerTimeMs(): Long {
        return if (clockSync.isSynced) {
            clockSync.estimatedServerTimeMs()
        } else {
            // Advance fallback clock monotonically from the last received server snapshot.
            val snapshot = _uiState.value.roomState
            if (snapshot != null && snapshot.serverNowMs > 0L && lastRoomStateElapsedMs > 0L) {
                snapshot.serverNowMs + (SystemClock.elapsedRealtime() - lastRoomStateElapsedMs).coerceAtLeast(0L)
            } else {
                SystemClock.elapsedRealtime()
            }
        }
    }
}
