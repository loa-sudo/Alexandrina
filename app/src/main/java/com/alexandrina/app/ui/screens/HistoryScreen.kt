package com.alexandrina.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.ListeningHistoryEntity
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import java.util.Calendar

@Composable
fun HistoryScreen(
    books: List<BookEntity>,
    history: List<ListeningHistoryEntity>,
    onResumeEntry: (BookEntity, Int, Int) -> Unit,
    onClearHistory: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val palette = LocalAlexandrinaPalette.current
    val bookMap = remember(books) { books.associateBy { it.id } }
    val totalListenedSec = remember(books) { books.sumOf { it.listenedSeconds } }
    val startedCount = remember(books) { books.count { it.progressPercent > 0f } }
    val finishedCount = remember(books) { books.count { it.progressPercent >= 99.5f } }
    val chaptersCompleted = remember(history) { history.count { it.completedChapter } }
    val listenedBooks = remember(books) {
        books.filter { it.progressPercent > 0f || it.listenedSeconds > 0L }
            .sortedByDescending { it.lastOpenedAt }
    }

    val grouped = remember(history) {
        history.groupBy { dateGroupLabel(it.timestamp) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver",
                            tint = palette.textPrimary
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Historial", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    Text(
                        "Todo lo que has escuchado y tu progreso acumulado.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
                if (history.isNotEmpty()) {
                    OutlinedButton(onClick = onClearHistory, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Limpiar")
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(SentenceSegmenter.formatDuration(totalListenedSec), "Tiempo oído", Modifier.weight(1f))
                StatCard("$chaptersCompleted", "Cap. oídos", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("$startedCount", "Iniciados", Modifier.weight(1f))
                StatCard("$finishedCount", "Terminados", Modifier.weight(1f))
            }
        }

        if (listenedBooks.isNotEmpty()) {
            item {
                Text(
                    "AVANCE POR LIBRO",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(listenedBooks, key = { "prog_${it.id}" }) { book ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                        .clickable { onResumeEntry(book, book.currentChapterIndex, book.currentSentenceIndex) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                book.title,
                                fontFamily = FontRegistry.LiterataFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                SentenceSegmenter.formatPercent(book.progressPercent),
                                color = palette.accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (book.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                            color = palette.accent,
                            trackColor = palette.surfaceVariant
                        )
                    }
                }
            }
        }

        if (history.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).border(1.dp, palette.outline, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Aún no hay sesiones registradas", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cada vez que pauses o termines un capítulo aparecerá aquí para retomarlo con un toque.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        } else {
            grouped.forEach { (groupLabel, entries) ->
                item(key = "grp_$groupLabel") {
                    Text(
                        groupLabel.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
                items(entries, key = { it.id }) { entry ->
                    val book = bookMap[entry.bookId]
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BookCoverView(
                                title = entry.bookTitle,
                                author = entry.bookAuthor,
                                format = entry.bookFormat,
                                coverPath = book?.coverPath ?: entry.coverPath,
                                coverSeed = entry.coverSeed,
                                modifier = Modifier
                                    .width(42.dp)
                                    .aspectRatio(0.68f)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.bookTitle, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.chapterTitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "${SentenceSegmenter.formatPercent(entry.progressPercent)} · ${SentenceSegmenter.formatDuration(entry.durationSec)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                    if (entry.completedChapter) {
                                        Icon(Icons.Rounded.CheckCircle, "Capítulo oído", tint = palette.success, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                            if (book != null) {
                                OutlinedButton(
                                    onClick = { onResumeEntry(book, entry.chapterIndex, entry.sentenceIndex) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Text("Ir", fontSize = 12.sp)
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
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    val palette = LocalAlexandrinaPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        modifier = modifier.border(1.dp, palette.outline, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = value,
                fontFamily = FontRegistry.LiterataFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = palette.textPrimary
            )
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        }
    }
}

private fun dateGroupLabel(timestampMs: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val today = now.get(Calendar.DAY_OF_YEAR)
    val year = now.get(Calendar.YEAR)
    val tDay = target.get(Calendar.DAY_OF_YEAR)
    val tYear = target.get(Calendar.YEAR)
    return when {
        year == tYear && today == tDay -> "Hoy"
        year == tYear && today - tDay == 1 -> "Ayer"
        System.currentTimeMillis() - timestampMs < 7L * 86_400_000L -> "Esta semana"
        else -> "Anteriores"
    }
}
