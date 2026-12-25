package com.alexandrina.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alexandrina.app.R
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.service.PlaybackUiState
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import java.io.File

@Composable
fun AlexandrinaRavenBadge(
    size: Dp = 34.dp,
    modifier: Modifier = Modifier
) {
    // Use the raster PNG seal directly; Compose painterResource() crashes on <inset> XML drawables.
    Surface(
        shape = RoundedCornerShape(size * 0.28f),
        color = Color(0xFF9F1239),
        shadowElevation = if (size >= 48.dp) 4.dp else 1.dp,
        modifier = modifier.size(size)
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_alexandrina_seal),
            contentDescription = "Alexandrina",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (size >= 44.dp) size * 0.08f else size * 0.06f)
        )
    }
}

private val CoverPalettePairs = listOf(
    Color(0xFF9F1239) to Color(0xFF6B0B26), // Rojo Vino editorial
    Color(0xFF1F4E46) to Color(0xFF12322D), // Bosque antiguo
    Color(0xFF23395B) to Color(0xFF16253C), // Índigo profundo
    Color(0xFF6D4C25) to Color(0xFF4A3216), // Cuero ámbar
    Color(0xFF542E47) to Color(0xFF391C30), // Ciruela clásico
    Color(0xFF373A36) to Color(0xFF232522)  // Pizarra editorial
)

@Composable
fun BookCoverView(
    title: String,
    author: String,
    format: String,
    coverPath: String?,
    coverSeed: Int,
    modifier: Modifier = Modifier
) {
    val file = coverPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
    if (file != null) {
        val context = LocalContext.current
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(file)
                .size(320, 470)
                .allowRgb565(true)
                .crossfade(false)
                .build(),
            contentDescription = "Portada de $title",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        val (bgTop, bgBot) = CoverPalettePairs[(coverSeed.coerceAtLeast(0)) % CoverPalettePairs.size]
        Box(
            modifier = modifier
                .background(Brush.verticalGradient(listOf(bgTop, bgBot)))
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color = Color(0x33FFFFFF),
                    start = Offset(6f, 0f),
                    end = Offset(6f, size.height),
                    strokeWidth = 3f
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.75.dp, Color(0x55FAF9F6), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = format,
                    fontSize = 8.sp,
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xCCFAF9F6)
                )
                Text(
                    text = title,
                    fontFamily = FontRegistry.LiterataFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    color = Color(0xFFFAF9F6),
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = author,
                    fontSize = 8.5.sp,
                    color = Color(0xB8FAF9F6),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    playback: PlaybackUiState,
    skipSeconds: Int,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    modifier: Modifier = Modifier
) {
    val book: BookEntity = playback.currentBook ?: return
    val palette = LocalAlexandrinaPalette.current
    val chTitle = playback.chapters.getOrNull(playback.currentChapterIndex)?.title ?: "Capítulo 1"
    val pct = playback.progressPercent.coerceIn(0f, 100f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen),
        color = palette.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp
    ) {
        Column {
            LinearProgressIndicator(
                progress = { pct / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = palette.accent,
                trackColor = palette.surfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookCoverView(
                    title = book.title,
                    author = book.author,
                    format = book.format,
                    coverPath = book.coverPath,
                    coverSeed = book.coverSeed,
                    modifier = Modifier
                        .width(38.dp)
                        .aspectRatio(0.68f)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$chTitle · ${SentenceSegmenter.formatPercent(pct)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onSkipBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "Retroceder $skipSeconds s",
                        tint = palette.textSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.accent,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(onClick = onTogglePlay)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pausar" else "Reproducir",
                            tint = palette.onAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                IconButton(onClick = onSkipForward, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = "Adelantar $skipSeconds s",
                        tint = palette.textSecondary
                    )
                }
            }
        }
    }
}
