package com.spongycode.jamwave.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.spongycode.jamwave.data.OutgoingAddTracks
import com.spongycode.jamwave.data.PlaylistSearchResult
import com.spongycode.jamwave.data.SavedPlaylist
import com.spongycode.jamwave.data.SavedPlaylistStore
import com.spongycode.jamwave.data.Thumbnails
import com.spongycode.jamwave.data.TrackDto
import com.spongycode.jamwave.playback.PlaylistImportState

/** How a playlist's tracks go into the room queue. */
internal enum class PlaylistAddMode { ADD_ALL, SHUFFLE_IN, PLAY_NEXT }

private const val PREVIEW_TRACK_COUNT = 5
private const val LIKED_PLAYLIST_ID = "__liked__"

internal fun trackCountLabel(count: Int): String = if (count == 1) "1 track" else "$count tracks"

/** Second line of a playlist search row: "<uploader> • <N> tracks", parts omitted when unknown. */
internal fun playlistResultSubtitle(uploader: String, trackCount: Int?): String {
    val parts = listOfNotNull(uploader.trim().takeIf { it.isNotEmpty() }, trackCount?.let { trackCountLabel(it) })
    return parts.joinToString(" • ").ifEmpty { "YouTube playlist" }
}

/** Up Next header count; [compact] drops the swipe hint so the header buttons fit at 360dp. */
internal fun upNextCountLabel(count: Int, compact: Boolean): String = when {
    count == 0 || compact -> trackCountLabel(count)
    else -> "${trackCountLabel(count)} • swipe left to delete"
}

/**
 * Import preview for a pasted YouTube playlist link or a playlist search result: loading, error,
 * or the preview card. [onBackToResults] (search results only) adds a "Back to results" button.
 */
@Composable
internal fun ImportPlaylistPane(
    state: PlaylistImportState,
    onAdd: (tracks: List<TrackDto>, mode: PlaylistAddMode, label: String) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
    onBackToResults: (() -> Unit)? = null,
) {
    if (onBackToResults == null) {
        ImportPlaylistContent(state = state, onAdd = onAdd, onSave = onSave, onRetry = onRetry)
        return
    }
    BackHandler(onBack = onBackToResults)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BackTextButton(label = "Back to results", onClick = onBackToResults)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            ImportPlaylistContent(state = state, onAdd = onAdd, onSave = onSave, onRetry = onRetry)
        }
    }
}

@Composable
private fun BackTextButton(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = null,
            tint = AccentSoft,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = AccentSoft,
        )
    }
}

@Composable
private fun ImportPlaylistContent(
    state: PlaylistImportState,
    onAdd: (tracks: List<TrackDto>, mode: PlaylistAddMode, label: String) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        PlaylistImportState.Idle, is PlaylistImportState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = AccentViolet, strokeWidth = 2.5.dp)
                    Text(
                        text = "Opening playlist...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        }
        is PlaylistImportState.Error -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, start = 12.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = DangerRose,
                    textAlign = TextAlign.Center,
                )
                TextButton(onClick = onRetry) {
                    Text("Try again", color = AccentSoft, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        is PlaylistImportState.Loaded -> {
            val playlist = state.playlist
            val countText = trackCountLabel(playlist.tracks.size) +
                if (playlist.truncated) " (first ${playlist.tracks.size})" else ""
            PlaylistPreviewCard(
                title = playlist.title,
                subtitle = playlist.uploader.ifBlank { "YouTube playlist" },
                thumbnailUrl = playlist.thumbnailUrl,
                countText = countText,
                tracks = playlist.tracks,
                onAdd = { mode -> onAdd(playlist.tracks, mode, playlist.title) },
                saveAction = onSave,
            )
        }
    }
}

/**
 * Shared preview card for imported and saved playlists: cover, title, subtitle, count, the first
 * few track titles, and the Add all / Shuffle in / Play next (/ Save) actions.
 */
@Composable
internal fun PlaylistPreviewCard(
    title: String,
    subtitle: String,
    thumbnailUrl: String,
    countText: String,
    tracks: List<TrackDto>,
    onAdd: (PlaylistAddMode) -> Unit,
    saveAction: (() -> Unit)? = null,
    headerActions: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = CardDark,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PlaylistCover(thumbnailUrl = thumbnailUrl, size = 76)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = countText,
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentSoft,
                            maxLines = 1,
                        )
                    }
                }

                if (tracks.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        tracks.take(PREVIEW_TRACK_COUNT).forEachIndexed { index, track ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextMuted,
                                    modifier = Modifier.padding(top = 1.dp),
                                )
                                Text(
                                    text = "${track.title} · ${track.artist}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary.copy(alpha = 0.86f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (tracks.size > PREVIEW_TRACK_COUNT) {
                            Text(
                                text = "+ ${tracks.size - PREVIEW_TRACK_COUNT} more",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                    }
                }

                if (tracks.size > OutgoingAddTracks.MAX_TRACKS) {
                    Text(
                        text = "Adds up to ${OutgoingAddTracks.MAX_TRACKS} tracks at a time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarnAmber,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaylistActionButton(
                        label = "Add all",
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        primary = true,
                        onClick = { onAdd(PlaylistAddMode.ADD_ALL) },
                        modifier = Modifier.weight(1f),
                    )
                    PlaylistActionButton(
                        label = "Shuffle in",
                        icon = Icons.Rounded.Shuffle,
                        onClick = { onAdd(PlaylistAddMode.SHUFFLE_IN) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaylistActionButton(
                        label = "Play next",
                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        onClick = { onAdd(PlaylistAddMode.PLAY_NEXT) },
                        modifier = Modifier.weight(1f),
                    )
                    if (saveAction != null) {
                        PlaylistActionButton(
                            label = "Save",
                            icon = Icons.Rounded.BookmarkBorder,
                            onClick = saveAction,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f))
                    }
                }

                headerActions?.invoke()
            }
        }
    }
}

@Composable
private fun PlaylistActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    Surface(
        color = if (primary) AccentViolet else CardElevated,
        shape = RoundedCornerShape(14.dp),
        border = if (primary) null else BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (primary) OnAccent else TextPrimary,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (primary) OnAccent else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaylistCover(thumbnailUrl: String, size: Int) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardElevated),
        contentAlignment = Alignment.Center,
    ) {
        // Playlist covers have no single video to fall back to: show the placeholder instead.
        if (!Thumbnails.isAllowedUrl(thumbnailUrl)) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size((size / 2.4f).dp),
            )
        } else {
            AsyncImage(
                model = thumbnailUrl.trim(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** "Saved" tab of the search overlay: saved list, or one saved playlist's preview. */
@Composable
internal fun SavedPlaylistsPane(
    playlists: List<SavedPlaylist>,
    likedSongs: List<TrackDto>,
    onAdd: (tracks: List<TrackDto>, mode: PlaylistAddMode, label: String) -> Unit,
    onToggleLike: (TrackDto) -> Unit,
    onQueueTrack: (TrackDto) -> Unit,
    onPlayNextTrack: (TrackDto) -> Unit,
    onRename: (id: String, newName: String) -> Unit,
    onDelete: (id: String) -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<SavedPlaylist?>(null) }
    var deleting by remember { mutableStateOf<SavedPlaylist?>(null) }
    val selected = selectedId?.let { id -> playlists.firstOrNull { it.id == id } }

    if (selectedId == LIKED_PLAYLIST_ID && likedSongs.isNotEmpty()) {
        BackHandler { selectedId = null }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackTextButton(label = "My playlists", onClick = { selectedId = null })
            Surface(
                color = CardDark,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LikedSongsCover(size = 56)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Liked Songs",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Saved on this phone • ${trackCountLabel(likedSongs.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlaylistActionButton(
                            label = "Add all",
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            primary = true,
                            onClick = { onAdd(likedSongs, PlaylistAddMode.ADD_ALL, "Liked Songs") },
                            modifier = Modifier.weight(1f),
                        )
                        PlaylistActionButton(
                            label = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            primary = false,
                            onClick = { onAdd(likedSongs, PlaylistAddMode.SHUFFLE_IN, "Liked Songs") },
                            modifier = Modifier.weight(1f),
                        )
                        PlaylistActionButton(
                            label = "Play next",
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            primary = false,
                            onClick = { onAdd(likedSongs, PlaylistAddMode.PLAY_NEXT, "Liked Songs") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(likedSongs, key = { it.videoId }) { track ->
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onQueueTrack(track) },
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
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(BgDark),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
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
                            Surface(
                                color = CardElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onToggleLike(track)
                                        if (likedSongs.size <= 1) selectedId = null
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = "Remove from Liked Songs",
                                        tint = DangerRose,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            Surface(
                                color = CardElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onPlayNextTrack(track) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = "Play next",
                                        tint = AccentSoft,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                            Surface(
                                color = CardElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onQueueTrack(track) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Add to queue",
                                        tint = AccentSoft,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    } else if (selected != null) {
        BackHandler { selectedId = null }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackTextButton(label = "My playlists", onClick = { selectedId = null })
            PlaylistPreviewCard(
                title = selected.name,
                subtitle = "Saved on this phone",
                thumbnailUrl = selected.tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                countText = trackCountLabel(selected.tracks.size),
                tracks = selected.tracks,
                onAdd = { mode -> onAdd(selected.tracks, mode, selected.name) },
                headerActions = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { renaming = selected }) {
                            Text("Rename", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { deleting = selected }) {
                            Text("Delete", color = DangerRose, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
            )
        }
    } else if (playlists.isEmpty() && likedSongs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "No liked songs or saved playlists yet. Tap the heart on any song, " +
                    "paste a YouTube playlist link in search, or save the queue from Up Next.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (likedSongs.isNotEmpty()) {
                item(key = LIKED_PLAYLIST_ID) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { selectedId = LIKED_PLAYLIST_ID }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LikedSongsCover(size = 48)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Liked Songs",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = trackCountLabel(likedSongs.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            items(playlists, key = { it.id }) { playlist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { selectedId = playlist.id }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PlaylistCover(
                        thumbnailUrl = playlist.tracks.firstOrNull()?.thumbnailUrl.orEmpty(),
                        size = 48,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = trackCountLabel(playlist.tracks.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    renaming?.let { target ->
        PlaylistNameDialog(
            title = "Rename playlist",
            initialName = target.name,
            confirmLabel = "Save",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                onRename(target.id, name)
                renaming = null
            },
        )
    }

    deleting?.let { target ->
        ConfirmDeletePlaylistDialog(
            name = target.name,
            onDismiss = { deleting = null },
            onConfirm = {
                onDelete(target.id)
                if (selectedId == target.id) selectedId = null
                deleting = null
            },
        )
    }
}

/** "Playlists" tab of the search overlay: YouTube playlist search results. */
@Composable
internal fun PlaylistSearchResultsPane(
    query: String,
    results: List<PlaylistSearchResult>,
    isSearching: Boolean,
    error: String?,
    onOpen: (PlaylistSearchResult) -> Unit,
) {
    when {
        query.trim().length < 2 -> CenteredHint("Search YouTube for playlists, or paste a playlist link")
        error != null -> Text(
            text = error,
            color = DangerRose,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        results.isEmpty() && isSearching -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AccentViolet, strokeWidth = 2.5.dp)
        }
        results.isEmpty() -> CenteredHint("No playlists found")
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(results, key = { it.playlistId }) { result ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpen(result) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PlaylistCover(thumbnailUrl = result.thumbnailUrl, size = 48)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = result.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = playlistResultSubtitle(result.uploader, result.trackCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var nameInput by remember { mutableStateOf(initialName.take(SavedPlaylistStore.MAX_NAME_LENGTH)) }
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
                    text = title,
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
                                text = "Playlist name",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted,
                            )
                        }
                        BasicTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it.take(SavedPlaylistStore.MAX_NAME_LENGTH) },
                            singleLine = true,
                            cursorBrush = SolidColor(AccentSoft),
                            textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = { if (nameInput.isNotBlank()) onConfirm(nameInput) },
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
                        onClick = { if (nameInput.isNotBlank()) onConfirm(nameInput) },
                        enabled = nameInput.isNotBlank(),
                    ) {
                        Text(confirmLabel, color = SyncMint, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmDeletePlaylistDialog(
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = CardDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Delete playlist?",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "\"$name\" will be removed from this phone. This can't be undone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted)
                    }
                    TextButton(onClick = onConfirm) {
                        Text("Delete", color = DangerRose, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LikedSongsCover(size: Int) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 5).dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        DangerRose.copy(alpha = 0.32f),
                        AccentViolet.copy(alpha = 0.32f),
                    ),
                ),
            ),
    ) {
        Icon(
            imageVector = Icons.Rounded.Favorite,
            contentDescription = null,
            tint = DangerRose,
            modifier = Modifier.size((size / 2).dp),
        )
    }
}
