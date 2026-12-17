package com.spongycode.jamwave.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.spongycode.jamwave.MainActivity
import com.spongycode.jamwave.data.RoomStateDto
import com.spongycode.jamwave.data.TrackDto
import com.spongycode.jamwave.data.Thumbnails
import com.spongycode.jamwave.data.YouTubeAudioRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Background MediaSessionService owning ExoPlayer, MediaCache progressive playback,
 * future-scheduled synchronized starts, and the 250ms continuous drift-correction loop.
 */
@OptIn(UnstableApi::class)
class JamWavePlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var player: ExoPlayer
    private lateinit var sessionPlayer: RoomSessionPlayer
    private var mediaSession: MediaSession? = null

    private var resolveJob: Job? = null
    private var prefetchJob: Job? = null
    private var scheduledStartJob: Job? = null
    private var errorRetryJob: Job? = null
    private var syncLoopJob: Job? = null

    private var loadedQueueItemId: String? = null
    private var loadedVideoId: String? = null
    private var readySentForItemId: String? = null
    private var trackEndedSentForItemId: String? = null
    private var prefetchedVideoId: String? = null
    private var errorRetryCount: Int = 0

    private var lastHardSeekElapsedMs: Long = 0L
    private var lastPlayOrSeekElapsedMs: Long = 0L
    private var lastSpeedChangeElapsedMs: Long = 0L
    private var lastAppliedSpeed: Float = 1.0f
    private var consecutiveDriftTicks: Int = 0
    private var lastDriftSign: Int = 0
    private var consecutiveSettledTicks: Int = 0
    private var consecutiveHardSeekTicks: Int = 0
    private var isPlayerPreparedForCurrent = false
    private var scheduledForAnchorKey: String? = null
    private var lastReconciledAnchorKey: String? = null

    override fun onCreate() {
        super.onCreate()
        MediaCacheHolder.init(this)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 90_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(MediaCacheHolder.buildMediaSourceFactory()))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                setSeekParameters(SeekParameters.EXACT)
                addListener(playerListener)
            }

        sessionPlayer = RoomSessionPlayer(player)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .build()

        observeRoomState()
        startSyncLoop()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        syncLoopJob?.cancel()
        resolveJob?.cancel()
        prefetchJob?.cancel()
        scheduledStartJob?.cancel()
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
        player.release()
        super.onDestroy()
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val room = JamWaveCoordinator.uiState.value.roomState ?: return
            val currentTrack = room.currentTrack ?: return
            if (playbackState == Player.STATE_READY && loadedQueueItemId == currentTrack.queueItemId) {
                isPlayerPreparedForCurrent = true
                errorRetryCount = 0
                JamWaveCoordinator.setAudioError(null)
                if (readySentForItemId != currentTrack.queueItemId) {
                    readySentForItemId = currentTrack.queueItemId
                    JamWaveCoordinator.sendClientReady(currentTrack.queueItemId)
                }
                reconcileStateImmediate(room)
                maybePrefetchNextTrack()
            } else if (playbackState == Player.STATE_ENDED && loadedQueueItemId == currentTrack.queueItemId) {
                if (trackEndedSentForItemId != currentTrack.queueItemId) {
                    trackEndedSentForItemId = currentTrack.queueItemId
                    JamWaveCoordinator.sendTrackEnded(currentTrack.queueItemId, room.stateVersion)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val videoId = loadedVideoId
            if (videoId != null) {
                YouTubeAudioRepository.invalidate(videoId)
            }
            isPlayerPreparedForCurrent = false
            val currentTrack = JamWaveCoordinator.uiState.value.roomState?.currentTrack
            if (currentTrack != null &&
                currentTrack.queueItemId == loadedQueueItemId &&
                errorRetryCount < 2
            ) {
                errorRetryCount += 1
                val attempt = errorRetryCount
                errorRetryJob?.cancel()
                errorRetryJob = serviceScope.launch {
                    delay(600L * attempt)
                    val latest = JamWaveCoordinator.uiState.value.roomState?.currentTrack
                    if (latest?.queueItemId == currentTrack.queueItemId) {
                        loadNewTrack(latest, resetRetries = false)
                    }
                }
                return
            }
            JamWaveCoordinator.setAudioError(error.message ?: "Playback error")
        }
    }

    private fun observeRoomState() {
        serviceScope.launch {
            JamWaveCoordinator.uiState
                .map { it.inRoom to it.roomState }
                .distinctUntilChanged()
                .collect { (inRoom, room) ->
                    sessionPlayer.refreshRoomCommands()
                    if (!inRoom || room == null) {
                        if (!inRoom) resetPlayback()
                        return@collect
                    }
                    val track = room.currentTrack
                    if (track == null) {
                        resetPlayback()
                        return@collect
                    }
                    val needsErrorRecovery = player.playerError != null ||
                        (player.playbackState == Player.STATE_IDLE &&
                            !isPlayerPreparedForCurrent &&
                            resolveJob?.isActive != true &&
                            errorRetryJob?.isActive != true)
                    if (track.queueItemId != loadedQueueItemId || needsErrorRecovery) {
                        loadNewTrack(track)
                    } else {
                        reconcileStateImmediate(room)
                        if (isPlayerPreparedForCurrent) {
                            maybePrefetchNextTrack()
                        }
                    }
                }
        }
    }

    private fun resetDriftCounters(resetSpeedState: Boolean = false) {
        consecutiveDriftTicks = 0
        lastDriftSign = 0
        consecutiveSettledTicks = 0
        consecutiveHardSeekTicks = 0
        if (resetSpeedState) {
            lastAppliedSpeed = 1.0f
            lastSpeedChangeElapsedMs = 0L
        }
    }

    private fun resetPlayback() {
        resolveJob?.cancel()
        prefetchJob?.cancel()
        scheduledStartJob?.cancel()
        errorRetryJob?.cancel()
        errorRetryCount = 0
        loadedQueueItemId = null
        loadedVideoId = null
        readySentForItemId = null
        trackEndedSentForItemId = null
        isPlayerPreparedForCurrent = false
        scheduledForAnchorKey = null
        lastReconciledAnchorKey = null
        resetDriftCounters(resetSpeedState = true)
        player.stop()
        player.clearMediaItems()
        JamWaveCoordinator.updatePlaybackTelemetry(0L, 0L, false, 0L, 1.0f, null)
    }

    private fun loadNewTrack(track: TrackDto, resetRetries: Boolean = true) {
        resolveJob?.cancel()
        scheduledStartJob?.cancel()
        errorRetryJob?.cancel()
        if (resetRetries) errorRetryCount = 0
        JamWaveCoordinator.setAudioError(null)
        loadedQueueItemId = track.queueItemId
        loadedVideoId = track.videoId
        readySentForItemId = null
        trackEndedSentForItemId = null
        isPlayerPreparedForCurrent = false
        scheduledForAnchorKey = null
        lastReconciledAnchorKey = null
        resetDriftCounters(resetSpeedState = true)

        player.playWhenReady = false
        player.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
        JamWaveCoordinator.updatePlaybackTelemetry(0L, track.durationMs, true, 0L, 1.0f, null)

        resolveJob = serviceScope.launch {
            try {
                val resolved = YouTubeAudioRepository.resolveAudioStream(track.videoId)
                if (loadedQueueItemId != track.queueItemId) return@launch

                val metadata = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setArtworkUri(Uri.parse(Thumbnails.safeUrl(track.thumbnailUrl, track.videoId)))
                    .build()

                val mediaItem = MediaItem.Builder()
                    .setMediaId(track.videoId)
                    .setUri(resolved.streamUrl)
                    .setCustomCacheKey(MediaCacheHolder.cacheKey(track.videoId, resolved.itag))
                    .setMediaMetadata(metadata)
                    .build()

                player.setMediaItem(mediaItem)
                player.prepare()
            } catch (e: Exception) {
                if (loadedQueueItemId == track.queueItemId) {
                    JamWaveCoordinator.setAudioError(e.message ?: "Failed to resolve YouTube audio")
                    // Unblock other peers at the barrier if this track failed locally.
                    readySentForItemId = track.queueItemId
                    JamWaveCoordinator.sendClientReady(track.queueItemId)
                }
            }
        }
    }

    private fun reconcileStateImmediate(room: RoomStateDto) {
        if (!isPlayerPreparedForCurrent) return
        val serverNow = JamWaveCoordinator.currentEstimatedServerTimeMs()
        val anchorKey = "${room.currentTrack?.queueItemId}:${room.status}:${room.anchorServerTimeMs}:${room.anchorPositionMs}"

        if (room.status != "PLAYING") {
            scheduledStartJob?.cancel()
            scheduledForAnchorKey = null
            resetDriftCounters()
            if (player.isPlaying || player.playWhenReady) {
                player.pause()
            }
            applySpeed(1.0f, force = true)
            val posDiff = kotlin.math.abs(player.currentPosition - room.anchorPositionMs)
            if (posDiff > 80L && canIssueSeek()) {
                issueSeek(room.anchorPositionMs)
            }
            return
        }

        // Future-scheduled start: cue at anchorPositionMs and wait until anchorServerTimeMs.
        val waitMs = room.anchorServerTimeMs - serverNow
        if (waitMs > 25L) {
            if (scheduledForAnchorKey != anchorKey) {
                scheduledForAnchorKey = anchorKey
                lastReconciledAnchorKey = anchorKey
                scheduledStartJob?.cancel()
                player.pause()
                if (kotlin.math.abs(player.currentPosition - room.anchorPositionMs) > 50L) {
                    issueSeek(room.anchorPositionMs)
                }
                scheduledStartJob = serviceScope.launch {
                    val remaining = room.anchorServerTimeMs - JamWaveCoordinator.currentEstimatedServerTimeMs()
                    if (remaining > 0L) delay(remaining)
                    val latestRoom = JamWaveCoordinator.uiState.value.roomState
                    if (latestRoom?.status == "PLAYING" &&
                        latestRoom.currentTrack?.queueItemId == room.currentTrack?.queueItemId &&
                        latestRoom.anchorServerTimeMs == room.anchorServerTimeMs
                    ) {
                        lastPlayOrSeekElapsedMs = SystemClock.elapsedRealtime()
                        player.play()
                    }
                }
            }
        } else {
            scheduledStartJob?.cancel()
            scheduledForAnchorKey = null
            val target = computeRoomTargetPosition(room)
            if (lastReconciledAnchorKey != anchorKey &&
                kotlin.math.abs(player.currentPosition - target) > 80L
            ) {
                issueSeek(target, reason = "reconcileAnchor")
            }
            lastReconciledAnchorKey = anchorKey
            if (!player.playWhenReady) {
                lastPlayOrSeekElapsedMs = SystemClock.elapsedRealtime()
                player.play()
            }
        }
    }

    private fun startSyncLoop() {
        syncLoopJob?.cancel()
        syncLoopJob = serviceScope.launch {
            while (isActive) {
                delay(250L)
                val ui = JamWaveCoordinator.uiState.value
                val room = ui.roomState
                val track = room?.currentTrack
                if (!ui.inRoom || room == null || track == null) {
                    continue
                }

                val duration = player.duration.takeIf { it > 0L } ?: track.durationMs
                if (!isPlayerPreparedForCurrent) {
                    val projected = computeRoomTargetPosition(room)
                    JamWaveCoordinator.updatePlaybackTelemetry(
                        positionMs = projected,
                        durationMs = duration,
                        isBufferingAudio = true,
                        driftMs = 0L,
                        speed = 1.0f,
                    )
                    continue
                }

                val actualPos = player.currentPosition.coerceAtLeast(0L)
                val buffering = player.playbackState == Player.STATE_BUFFERING || room.status == "BUFFERING"

                if (room.status != "PLAYING") {
                    JamWaveCoordinator.updatePlaybackTelemetry(
                        positionMs = actualPos,
                        durationMs = duration,
                        isBufferingAudio = buffering,
                        driftMs = 0L,
                        speed = 1.0f,
                    )
                    continue
                }

                // Wait until scheduled future start time arrives before drifting/nudging.
                val nowServerMs = JamWaveCoordinator.currentEstimatedServerTimeMs()
                if (nowServerMs < room.anchorServerTimeMs) {
                    JamWaveCoordinator.updatePlaybackTelemetry(
                        positionMs = actualPos,
                        durationMs = duration,
                        isBufferingAudio = buffering,
                        driftMs = 0L,
                        speed = 1.0f,
                    )
                    continue
                }

                if (!player.playWhenReady) {
                    player.play()
                }

                val targetPos = computeRoomTargetPosition(room)
                val currentlyNudging = lastAppliedSpeed != 1.0f
                val (driftMs, action) = SyncMath.evaluateDrift(
                    actualPositionMs = actualPos,
                    targetPositionMs = targetPos,
                    currentlyNudging = currentlyNudging,
                    localOutputOffsetMs = ui.localOutputOffsetMs,
                )

                val sinceTransitionMs = SystemClock.elapsedRealtime() - lastPlayOrSeekElapsedMs
                if (player.playbackState == Player.STATE_READY &&
                    sinceTransitionMs >= DRIFT_SETTLE_AFTER_SEEK_MS
                ) {
                    when (action) {
                        DriftAction.KeepNormal -> {
                            consecutiveDriftTicks = 0
                            consecutiveHardSeekTicks = 0
                            lastDriftSign = 0
                            if (lastAppliedSpeed != 1.0f) {
                                consecutiveSettledTicks++
                                if (consecutiveSettledTicks >= SETTLED_TICKS_TO_EXIT) {
                                    applySpeed(1.0f, driftMs = driftMs)
                                    consecutiveSettledTicks = 0
                                }
                            } else {
                                consecutiveSettledTicks = 0
                            }
                        }
                        is DriftAction.NudgeSpeed -> {
                            consecutiveSettledTicks = 0
                            consecutiveHardSeekTicks = 0
                            val sign = if (driftMs < 0L) -1 else 1
                            if (sign == lastDriftSign) {
                                consecutiveDriftTicks++
                            } else {
                                lastDriftSign = sign
                                consecutiveDriftTicks = 1
                            }
                            if (lastAppliedSpeed != 1.0f || consecutiveDriftTicks >= DRIFT_TICKS_TO_ENTER) {
                                applySpeed(action.speed, driftMs = driftMs)
                            }
                        }
                        is DriftAction.HardSeek -> {
                            consecutiveDriftTicks = 0
                            consecutiveSettledTicks = 0
                            lastDriftSign = 0
                            consecutiveHardSeekTicks++
                            if (consecutiveHardSeekTicks >= HARD_SEEK_TICKS_TO_ENTER &&
                                canAutoHardSeek()
                            ) {
                                resetDriftCounters()
                                applySpeed(1.0f, force = true, driftMs = driftMs)
                                issueSeek(action.targetPositionMs, reason = "syncHardSeek(drift=${driftMs}ms)")
                            }
                        }
                    }
                }

                // Display live projected timestamp while ExoPlayer briefly buffers mid-song,
                // and actual audio timestamp once playing smoothly.
                val displayPos = if (player.isPlaying) actualPos else targetPos
                JamWaveCoordinator.updatePlaybackTelemetry(
                    positionMs = displayPos,
                    durationMs = duration,
                    isBufferingAudio = buffering,
                    driftMs = driftMs,
                    speed = lastAppliedSpeed,
                )
            }
        }
    }

    private fun computeRoomTargetPosition(room: RoomStateDto): Long {
        val trackDuration = player.duration.takeIf { it > 0L } ?: (room.currentTrack?.durationMs ?: 0L)
        return SyncMath.computeTargetPositionMs(
            status = room.status,
            anchorPositionMs = room.anchorPositionMs,
            anchorServerTimeMs = room.anchorServerTimeMs,
            playbackSpeed = room.playbackSpeed,
            durationMs = trackDuration,
            estimatedServerTimeMs = JamWaveCoordinator.currentEstimatedServerTimeMs(),
        )
    }

    private fun applySpeed(speed: Float, force: Boolean = false, driftMs: Long? = null) {
        if (lastAppliedSpeed == speed) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSpeedChangeElapsedMs < SPEED_CHANGE_COOLDOWN_MS) {
            return
        }
        lastAppliedSpeed = speed
        lastSpeedChangeElapsedMs = now
        Log.i(TAG, "applySpeed=$speed force=$force drift=${driftMs ?: "n/a"}ms")
        // Keep pitch locked at 1.0f so catch-up/slow-down nudges never detune vocals/music.
        player.setPlaybackParameters(PlaybackParameters(speed, 1.0f))
    }

    private companion object {
        const val TAG = "JamWaveSync"
        const val DRIFT_TICKS_TO_ENTER = 3
        const val SETTLED_TICKS_TO_EXIT = 2
        const val HARD_SEEK_TICKS_TO_ENTER = 4
        const val DRIFT_SETTLE_AFTER_SEEK_MS = 1_500L
        const val AUTO_HARD_SEEK_COOLDOWN_MS = 3_000L
        const val SPEED_CHANGE_COOLDOWN_MS = 3_000L
    }

    private fun canIssueSeek(): Boolean =
        SystemClock.elapsedRealtime() - lastHardSeekElapsedMs >= 650L

    private fun canAutoHardSeek(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return now - lastHardSeekElapsedMs >= AUTO_HARD_SEEK_COOLDOWN_MS &&
            now - lastPlayOrSeekElapsedMs >= AUTO_HARD_SEEK_COOLDOWN_MS
    }

    private fun issueSeek(targetPositionMs: Long, reason: String = "seek") {
        val now = SystemClock.elapsedRealtime()
        lastHardSeekElapsedMs = now
        lastPlayOrSeekElapsedMs = now
        resetDriftCounters()
        Log.i(TAG, "issueSeek($reason) target=$targetPositionMs cur=${player.currentPosition}")
        player.seekTo(targetPositionMs.coerceAtLeast(0L))
    }

    private fun maybePrefetchNextTrack() {
        val ui = JamWaveCoordinator.uiState.value
        val room = ui.roomState ?: return
        val nextTrack = room.queue.getOrNull(room.trackIndex + 1)
            ?: ui.effectiveSuggestions.firstOrNull()?.takeIf { ui.effectiveAutoplay }
            ?: return
        if (prefetchedVideoId == nextTrack.videoId) return
        prefetchedVideoId = nextTrack.videoId

        prefetchJob?.cancel()
        prefetchJob = serviceScope.launch(Dispatchers.IO) {
            try {
                val resolved = YouTubeAudioRepository.resolveAudioStream(nextTrack.videoId)
                MediaCacheHolder.prefetchToCache(
                    resolved.streamUrl,
                    MediaCacheHolder.cacheKey(nextTrack.videoId, resolved.itag),
                )
            } catch (_: Exception) {
                // Pre-fetch is best-effort; playback resolves on demand if skipped before caching completes.
            }
        }
    }

    /**
     * Bridges MediaSession notification / lock-screen / Bluetooth controls to the shared room
     * instead of mutating local ExoPlayer state directly.
     */
    private inner class RoomSessionPlayer(
        exoPlayer: ExoPlayer,
    ) : ForwardingSimpleBasePlayer(exoPlayer) {

        fun refreshRoomCommands() {
            invalidateState()
        }

        override fun getState(): State {
            val base = super.getState()
            val ui = JamWaveCoordinator.uiState.value
            val room = ui.roomState
            val hasTrack = room?.currentTrack != null
            val hasNext = room != null && (
                room.trackIndex + 1 < room.queue.size ||
                    (ui.effectiveAutoplay && ui.effectiveSuggestions.isNotEmpty())
                )

            val commands = base.availableCommands.buildUpon().apply {
                if (hasTrack) {
                    add(Player.COMMAND_PLAY_PAUSE)
                    add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                } else {
                    remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                    remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                }
                if (hasNext) {
                    add(Player.COMMAND_SEEK_TO_NEXT)
                    add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                } else {
                    remove(Player.COMMAND_SEEK_TO_NEXT)
                    remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                }
            }.build()

            return base.buildUpon()
                .setAvailableCommands(commands)
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady) {
                JamWaveCoordinator.requestPlay()
            } else {
                player.pause()
                JamWaveCoordinator.requestPause(player.currentPosition)
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ): ListenableFuture<*> {
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                -> JamWaveCoordinator.nextTrack()

                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                -> JamWaveCoordinator.prevTrack()

                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> {
                    issueSeek(positionMs)
                    JamWaveCoordinator.commitSeek(positionMs)
                }

                Player.COMMAND_SEEK_BACK -> {
                    val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                    issueSeek(target)
                    JamWaveCoordinator.commitSeek(target)
                }

                Player.COMMAND_SEEK_FORWARD -> {
                    val target = player.currentPosition + 10_000L
                    issueSeek(target)
                    JamWaveCoordinator.commitSeek(target)
                }

                else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
            }
            return Futures.immediateVoidFuture()
        }
    }
}
