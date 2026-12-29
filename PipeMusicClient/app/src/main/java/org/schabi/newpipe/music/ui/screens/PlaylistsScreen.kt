package org.schabi.newpipe.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R
import org.schabi.newpipe.music.data.db.PlaylistWithCount
import org.schabi.newpipe.music.ui.components.Artwork
import org.schabi.newpipe.music.ui.components.EmptyState

/**
 * Spotify-style library list of the user's playlists. Liked Songs is pinned on top, followed by
 * one row per playlist with square artwork, name, track count and sync badge.
 */
@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistWithCount>,
    favoritesCount: Int,
    onOpen: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onOpenFavorites: () -> Unit,
    onPlayFavorites: () -> Unit,
    onShuffleFavorites: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var createDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var nameInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.pm_playlists_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    nameInput = ""
                    createDialog = true
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.pm_action_new_playlist),
                        tint = colors.onSurface
                    )
                }
            }
        }

        item {
            FavoritesRow(
                favoritesCount = favoritesCount,
                onOpenFavorites = onOpenFavorites,
                onPlayFavorites = onPlayFavorites,
                onShuffleFavorites = onShuffleFavorites
            )
        }

        if (playlists.isEmpty()) {
            item {
                EmptyState(
                    title = stringResource(R.string.pm_playlists_empty_title),
                    description = stringResource(R.string.pm_playlists_empty_desc),
                    icon = Icons.Rounded.PlaylistPlay,
                    actionLabel = stringResource(R.string.pm_action_new_playlist),
                    onAction = {
                        nameInput = ""
                        createDialog = true
                    }
                )
            }
        } else {
            items(playlists, key = { playlist -> playlist.id }) { playlist ->
                PlaylistRow(
                    playlist = playlist,
                    onClick = { onOpen(playlist.id) },
                    onRename = {
                        renameTarget = playlist
                        nameInput = playlist.name
                    },
                    onDelete = { deleteTarget = playlist }
                )
            }
        }
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text(stringResource(R.string.pm_new_playlist_title)) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(stringResource(R.string.pm_playlist_name_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (nameInput.isNotBlank()) {
                        onCreate(nameInput.trim())
                    }
                    createDialog = false
                }) {
                    Text(stringResource(R.string.pm_action_create))
                }
            },
            dismissButton = {
                TextButton(onClick = { createDialog = false }) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        )
    }

    val rename = renameTarget
    if (rename != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.pm_rename_playlist_title)) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (nameInput.isNotBlank()) {
                        onRename(rename.id, nameInput.trim())
                    }
                    renameTarget = null
                }) {
                    Text(stringResource(R.string.pm_action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        )
    }

    val pendingDelete = deleteTarget
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.pm_delete_playlist_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.pm_delete_playlist_message,
                        pendingDelete.name
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(pendingDelete.id)
                    deleteTarget = null
                }) {
                    Text(
                        stringResource(R.string.pm_action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.pm_action_cancel))
                }
            }
        )
    }
}

@Composable
private fun FavoritesRow(
    favoritesCount: Int,
    onOpenFavorites: () -> Unit,
    onPlayFavorites: () -> Unit,
    onShuffleFavorites: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onOpenFavorites() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF4A39D4), Color(0xFF9F7BFF))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.pm_liked_songs),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.pm_tracks_count, favoritesCount),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
        }
        IconButton(onClick = onShuffleFavorites, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = stringResource(R.string.pm_action_shuffle_favorites),
                tint = colors.onSurfaceVariant
            )
        }
        IconButton(onClick = onPlayFavorites, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.pm_action_play),
                tint = colors.primary
            )
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: PlaylistWithCount,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(
            source = playlist.coverUrl,
            size = 58.dp,
            modifier = Modifier.size(58.dp),
            shape = RoundedCornerShape(4.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playlist.remoteKey != null) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = stringResource(
                            R.string.pm_linked_playlist_title_generic
                        ),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = stringResource(R.string.pm_tracks_short, playlist.trackCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.pm_playlist_actions),
                    tint = colors.onSurfaceVariant
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pm_action_rename)) },
                    onClick = {
                        menu = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.pm_delete_playlist_title)) },
                    onClick = {
                        menu = false
                        onDelete()
                    }
                )
            }
        }
    }
}
