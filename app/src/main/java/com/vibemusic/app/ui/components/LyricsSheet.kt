package com.vibemusic.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibemusic.app.data.lyrics.LyricLine
import com.vibemusic.app.data.lyrics.LyricsState
import com.vibemusic.app.data.model.Track
import com.vibemusic.app.ui.theme.VibeCream
import com.vibemusic.app.ui.theme.VibeLine
import com.vibemusic.app.ui.theme.VibeMuted
import com.vibemusic.app.ui.theme.VibeRed
import com.vibemusic.app.ui.theme.VibeSurface

/**
 * Synced lyrics from LRCLIB. The line being sung is highlighted and the list
 * follows playback; tapping a line seeks there. Unsynced lyrics are shown as
 * plain text without pretending to know the timing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    track: Track,
    state: LyricsState,
    positionMs: Long,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSeek: (Long) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VibeSurface,
        contentColor = VibeCream,
        dragHandle = { BottomSheetDefaults.DragHandle(color = VibeLine) }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Lyrics,
                    contentDescription = null,
                    tint = VibeRed,
                    modifier = Modifier.padding(end = 10.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = VibeCream,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = VibeMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            when (state) {
                LyricsState.Idle, LyricsState.Loading -> LyricsLoading()
                is LyricsState.Unavailable -> LyricsUnavailable(state.message, onRetry)
                is LyricsState.Ready -> LyricsBody(
                    state = state,
                    positionMs = positionMs,
                    onSeek = onSeek
                )
            }
            Text(
                text = "Letra de LRCLIB, base abierta y gratuita. Solo se envían título, artista y duración.",
                style = MaterialTheme.typography.labelSmall,
                color = VibeMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun LyricsLoading() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(220.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = VibeRed, strokeWidth = 3.dp)
            Spacer(Modifier.height(14.dp))
            Text("Buscando la letra…", style = MaterialTheme.typography.bodySmall, color = VibeMuted)
        }
    }
}

@Composable
private fun LyricsUnavailable(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = VibeMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = VibeRed,
            modifier = Modifier.clickable(onClick = onRetry)
        ) {
            Text(
                "Reintentar",
                style = MaterialTheme.typography.labelLarge,
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun LyricsBody(
    state: LyricsState.Ready,
    positionMs: Long,
    onSeek: (Long) -> Unit
) {
    val lyrics = state.lyrics
    val currentIndex = remember(lyrics, positionMs) {
        if (!lyrics.synced) -1
        else lyrics.lines.indexOfLast { it.atMs >= 0 && it.atMs <= positionMs }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) {
            listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(lyrics.lines) { index, line ->
            LyricRow(
                line = line,
                highlighted = index == currentIndex,
                clickable = lyrics.synced && line.atMs >= 0,
                onClick = { onSeek(line.atMs) }
            )
        }
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    highlighted: Boolean,
    clickable: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = line.text,
        style = if (highlighted) {
            MaterialTheme.typography.titleMedium
        } else {
            MaterialTheme.typography.bodyLarge
        },
        color = if (highlighted) VibeCream else VibeMuted,
        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier)
    )
}
