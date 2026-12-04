package com.vibemusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibemusic.app.data.db.ListeningEventEntity
import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import com.vibemusic.app.ui.components.AlbumCard
import com.vibemusic.app.ui.components.EmptyState
import com.vibemusic.app.ui.components.PermissionBanner
import com.vibemusic.app.ui.components.PlaylistCard
import com.vibemusic.app.ui.components.TrackRow
import com.vibemusic.app.ui.components.VibePageBackground
import com.vibemusic.app.ui.groupAlbums
import com.vibemusic.app.ui.theme.VibeCream
import com.vibemusic.app.ui.theme.VibeLine
import com.vibemusic.app.ui.theme.VibeMuted
import com.vibemusic.app.ui.theme.VibeRed
import com.vibemusic.app.ui.theme.VibeSurface
import com.vibemusic.app.viewmodel.VibeViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val libraryTabs = listOf(
    "Dispositivo",
    "Descargas",
    "Importados",
    "Álbumes",
    "Listas",
    "Favoritos",
    "Historial"
)

@Composable
fun LibraryScreen(
    vm: VibeViewModel,
    onOpenPlayer: () -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportFiles: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onDownload: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val tracks by vm.allTracks.collectAsStateWithLifecycle()
    val deviceTracks by vm.deviceTracks.collectAsStateWithLifecycle()
    val downloadedTracks by vm.downloadedTracks.collectAsStateWithLifecycle()
    val importedTracks by vm.importedTracks.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val history by vm.listeningHistory.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val player by vm.playerState.collectAsStateWithLifecycle()
    val scanState by vm.scanState.collectAsStateWithLifecycle()
    val initializing by vm.initializing.collectAsStateWithLifecycle()
    val downloadDetails by vm.downloadDetails.collectAsStateWithLifecycle()

    val albums = remember(tracks) { groupAlbums(tracks) }
    val downloadSizes = remember(downloadDetails) {
        downloadDetails.associate { it.trackId to it.sizeBytes }
    }
    var selectedTab by rememberSaveable { mutableStateOf(0) }

    VibePageBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            LibraryHeader(
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                onImportFiles = onImportFiles,
                onDownload = onDownload,
                onCreatePlaylist = onCreatePlaylist
            )

            PermissionBanner(
                scanState = scanState,
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenAppSettings
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(libraryTabs.size) { index ->
                    TabChip(
                        label = libraryTabs[index],
                        selected = selectedTab == index,
                        onClick = { selectedTab = index }
                    )
                }
            }

            if (initializing && tracks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = VibeRed)
                }
                return@Column
            }

            Box(Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> DeviceTab(
                        tracks = deviceTracks,
                        favoriteIds = favoriteIds,
                        currentId = player.mediaId,
                        isPlaying = player.isPlaying,
                        onPlay = { track ->
                            vm.playFromList(deviceTracks, track)
                            onOpenPlayer()
                        },
                        onFavorite = vm::toggleFavorite,
                        onMore = onTrackMore,
                        onRescan = {
                            if (vm.hasAudioPermission()) vm.rescanLibrary() else onRequestPermission()
                        }
                    )

                    1 -> DownloadTab(
                        downloads = downloadedTracks,
                        sizes = downloadSizes,
                        favoriteIds = favoriteIds,
                        currentId = player.mediaId,
                        isPlaying = player.isPlaying,
                        onPlay = { track ->
                            vm.playFromList(downloadedTracks, track)
                            onOpenPlayer()
                        },
                        onFavorite = vm::toggleFavorite,
                        onMore = onTrackMore,
                        onDownload = onDownload
                    )

                    2 -> ImportedTab(
                        tracks = importedTracks,
                        favoriteIds = favoriteIds,
                        currentId = player.mediaId,
                        isPlaying = player.isPlaying,
                        onPlay = { track ->
                            vm.playFromList(importedTracks, track)
                            onOpenPlayer()
                        },
                        onFavorite = vm::toggleFavorite,
                        onMore = onTrackMore,
                        onImportFiles = onImportFiles
                    )

                    3 -> AlbumsTab(
                        albums = albums,
                        onOpenAlbum = onOpenAlbum
                    )

                    4 -> PlaylistsTab(
                        playlists = playlists,
                        onOpenPlaylist = onOpenPlaylist,
                        onCreatePlaylist = onCreatePlaylist
                    )

                    5 -> FavoritesTab(
                        favorites = favorites,
                        favoriteIds = favoriteIds,
                        currentId = player.mediaId,
                        isPlaying = player.isPlaying,
                        onPlay = { track ->
                            vm.playFromList(favorites, track)
                            onOpenPlayer()
                        },
                        onFavorite = vm::toggleFavorite,
                        onMore = onTrackMore
                    )

                    else -> HistoryTab(
                        history = history,
                        onPlay = { event ->
                            vm.playListeningEvent(event)
                            onOpenPlayer()
                        },
                        onClear = vm::clearListeningHistory
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportFiles: () -> Unit,
    onDownload: () -> Unit,
    onCreatePlaylist: () -> Unit
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Biblioteca",
                    style = MaterialTheme.typography.headlineLarge,
                    color = VibeCream
                )
                Text(
                    "Dispositivo, descargas e importados por separado.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VibeMuted
                )
            }
            IconButton(onClick = onOpenSearch) {
                Icon(Icons.Rounded.Search, contentDescription = "Buscar", tint = VibeCream)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Ajustes", tint = VibeCream)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(VibeSurface)
                .clickable(onClick = onOpenSearch)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = VibeMuted, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Buscar en tu biblioteca o en el catálogo…",
                style = MaterialTheme.typography.bodyMedium,
                color = VibeMuted
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeaderAction(Icons.Rounded.FolderOpen, "Importar", onImportFiles)
            HeaderAction(Icons.Rounded.Download, "Descargar", onDownload)
            HeaderAction(Icons.Rounded.Add, "Nueva lista", onCreatePlaylist)
        }
    }
}

@Composable
private fun HeaderAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = VibeSurface,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = VibeRed, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = VibeCream)
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) VibeRed else VibeSurface,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else VibeMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun CountLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = VibeMuted,
        modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun DeviceTab(
    tracks: List<Track>,
    favoriteIds: Set<String>,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onMore: (Track) -> Unit,
    onRescan: () -> Unit
) {
    if (tracks.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Smartphone,
                    title = "Sin música del dispositivo",
                    message = "VibeMusic solo muestra aquí las canciones encontradas al escanear el almacenamiento del móvil. Vuelve a escanear para actualizar la lista.",
                    actionLabel = "Escanear ahora",
                    onAction = onRescan
                )
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${tracks.size} ${if (tracks.size == 1) "canción en el dispositivo" else "canciones en el dispositivo"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = VibeMuted,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = VibeSurface,
                    onClick = onRescan
                ) {
                    Text(
                        "Actualizar",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibeRed,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
        items(tracks, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isFavorite = track.id in favoriteIds,
                isCurrent = currentId == track.id,
                isPlaying = isPlaying,
                onClick = { onPlay(track) },
                onFavorite = { onFavorite(track) },
                onMore = { onMore(track) }
            )
        }
    }
}

@Composable
private fun DownloadTab(
    downloads: List<Track>,
    sizes: Map<String, Long>,
    favoriteIds: Set<String>,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onMore: (Track) -> Unit,
    onDownload: () -> Unit
) {
    if (downloads.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Download,
                    title = "Sin música descargada",
                    message = "Abre una canción y elige «Descargar canción»: se guarda con su portada y metadatos. " +
                        "Aquí también puedes añadir un enlace HTTPS autorizado.",
                    actionLabel = "Añadir por enlace",
                    onAction = onDownload
                )
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            CountLine(
                "${downloads.size} ${if (downloads.size == 1) "descarga de VibeMusic" else "descargas de VibeMusic"}"
            )
        }
        items(downloads, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isFavorite = track.id in favoriteIds,
                isCurrent = currentId == track.id,
                isPlaying = isPlaying,
                caption = when {
                    track.addedAt > 0L -> listOfNotNull(
                        "Descargada el ${formatDate(track.addedAt)}",
                        sizes[track.id]?.takeIf { it > 0L }?.let(::formatBytes)
                    ).joinToString(" · ")
                    else -> sizes[track.id]?.takeIf { it > 0L }?.let(::formatBytes)
                },
                onClick = { onPlay(track) },
                onFavorite = { onFavorite(track) },
                onMore = { onMore(track) }
            )
        }
    }
}

@Composable
private fun ImportedTab(
    tracks: List<Track>,
    favoriteIds: Set<String>,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onMore: (Track) -> Unit,
    onImportFiles: () -> Unit
) {
    if (tracks.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.UploadFile,
                    title = "Sin archivos importados",
                    message = "Los audios que importes desde el selector de Android se guardan como copia privada de VibeMusic y aparecen aquí.",
                    actionLabel = "Importar archivos",
                    onAction = onImportFiles
                )
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            CountLine(
                "${tracks.size} ${if (tracks.size == 1) "archivo importado" else "archivos importados"}"
            )
        }
        items(tracks, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isFavorite = track.id in favoriteIds,
                isCurrent = currentId == track.id,
                isPlaying = isPlaying,
                caption = if (track.addedAt > 0L) "Importado el ${formatDate(track.addedAt)}" else null,
                onClick = { onPlay(track) },
                onFavorite = { onFavorite(track) },
                onMore = { onMore(track) }
            )
        }
    }
}

@Composable
private fun AlbumsTab(
    albums: List<com.vibemusic.app.ui.AlbumGroup>,
    onOpenAlbum: (String) -> Unit
) {
    if (albums.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Album,
                    title = "Sin álbumes",
                    message = "Los álbumes aparecen cuando hay canciones con metadatos de álbum."
                )
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        items(albums.size) { index ->
            val album = albums[index]
            AlbumCard(
                album = album,
                onClick = { onOpenAlbum(album.name) }
            )
        }
    }
}

@Composable
private fun PlaylistsTab(
    playlists: List<com.vibemusic.app.data.db.PlaylistWithCount>,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    if (playlists.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.QueueMusic,
                    title = "Crea tu primera lista",
                    message = "Organiza canciones por ambiente, estado de ánimo o lo que quieras.",
                    actionLabel = "Nueva lista",
                    onAction = onCreatePlaylist
                )
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(playlists, key = { it.playlist.id }) { item ->
            PlaylistCard(
                playlist = com.vibemusic.app.data.model.PlaylistSummary(
                    id = item.playlist.id,
                    name = item.playlist.name,
                    trackCount = item.trackCount,
                    createdAt = item.playlist.createdAt,
                    updatedAt = item.playlist.updatedAt
                ),
                onClick = { onOpenPlaylist(item.playlist.id) }
            )
        }
    }
}

@Composable
private fun FavoritesTab(
    favorites: List<Track>,
    favoriteIds: Set<String>,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onMore: (Track) -> Unit
) {
    if (favorites.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.Favorite,
                    title = "Aún no hay favoritas",
                    message = "Toca el corazón de una canción para guardarla aquí."
                )
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item { CountLine("${favorites.size} ${if (favorites.size == 1) "canción favorita" else "canciones favoritas"}") }
        items(favorites, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isFavorite = track.id in favoriteIds,
                isCurrent = currentId == track.id,
                isPlaying = isPlaying,
                onClick = { onPlay(track) },
                onFavorite = { onFavorite(track) },
                onMore = { onMore(track) }
            )
        }
    }
}

@Composable
private fun HistoryTab(
    history: List<ListeningEventEntity>,
    onPlay: (ListeningEventEntity) -> Unit,
    onClear: () -> Unit
) {
    if (history.isEmpty()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.History,
                    title = "Sin historial todavía",
                    message = "Lo que escuches aparecerá aquí. Se guarda solo en este dispositivo."
                )
            }
        }
        return
    }
    val grouped = remember(history) {
        history.groupBy { it.trackId }.values
            .map { events -> events.first() to events.size }
            .sortedByDescending { it.first.playedAt }
            .take(100)
    }
    val artists = remember(history) {
        history.map { it.artist }.filter { it.isNotBlank() }.distinct().size
    }
    val minutes = remember(history) {
        history.sumOf { it.positionMs }.coerceAtLeast(0L) / 60_000L
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${history.size} reproducciones",
                        style = MaterialTheme.typography.titleMedium,
                        color = VibeCream
                    )
                    Text(
                        "$artists artistas · $minutes min escuchados",
                        style = MaterialTheme.typography.bodySmall,
                        color = VibeMuted
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Borrar historial",
                        tint = VibeMuted
                    )
                }
            }
        }
        items(grouped, key = { it.first.id }) { pair ->
            val event = pair.first
            val count = pair.second
            TrackRow(
                track = event.toHistoryTrack(),
                showAlbum = false,
                caption = buildString {
                    append(relativeTime(event.playedAt))
                    if (count > 1) append(" · $count reproducciones")
                },
                onClick = { onPlay(event) }
            )
        }
    }
}

private fun ListeningEventEntity.toHistoryTrack(): Track {
    val trackSource = TrackSource.entries.firstOrNull { it.name == source } ?: TrackSource.LOCAL
    return Track(
        id = trackId,
        uri = "",
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUri = artworkUri,
        source = trackSource,
        genre = genre
    )
}

private fun relativeTime(timestamp: Long): String {
    val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> "Ahora mismo"
        diff < 3_600_000L -> "Hace ${diff / 60_000L} min"
        diff < 86_400_000L -> "Hace ${diff / 3_600_000L} h"
        diff < 7 * 86_400_000L -> "Hace ${diff / 86_400_000L} d"
        else -> formatDate(timestamp)
    }
}

private fun formatDate(timestamp: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(timestamp))

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) "$bytes B"
    else String.format(Locale.getDefault(), "%.1f %s", value, units[index])
}
