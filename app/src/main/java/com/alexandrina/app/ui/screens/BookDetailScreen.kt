package com.alexandrina.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookShelfCrossRef
import com.alexandrina.app.data.db.ChapterSummaryRow
import com.alexandrina.app.data.db.ShelfEntity
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailScreen(
    book: BookEntity,
    chapters: List<ChapterSummaryRow>,
    shelves: List<ShelfEntity>,
    memberships: List<BookShelfCrossRef>,
    isParsing: Boolean,
    speechRate: Float,
    onBack: () -> Unit,
    onContinueReading: () -> Unit,
    onPlayAudio: () -> Unit,
    onOpenChapter: (chapterIndex: Int, sentenceIndex: Int, autoPlay: Boolean) -> Unit,
    onToggleBookInShelf: (shelfId: String, add: Boolean) -> Unit,
    onCreateShelf: (String) -> Unit,
    onDeleteBook: () -> Unit,
    onUpdateMetadata: (title: String, author: String, description: String) -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    var synopsisExpanded by remember(book.id) { mutableStateOf(true) }
    var chapterFilter by remember(book.id) { mutableStateOf("") }
    var showMoveSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showNewShelfInput by remember { mutableStateOf(false) }
    var newShelfName by remember { mutableStateOf("") }

    val progressFraction = (book.progressPercent / 100f).coerceIn(0f, 1f)
    val pctLabel = SentenceSegmenter.formatPercent(book.progressPercent)
    val filteredChapters = remember(chapters, chapterFilter) {
        val q = chapterFilter.trim().lowercase()
        if (q.isEmpty()) chapters else chapters.filter { it.title.lowercase().contains(q) }
    }

    val synopsisText = book.description.trim()
    val canCollapseSynopsis = synopsisText.length > 260
    val estTotalSec = remember(book.totalWords, book.audioDurationMs, speechRate) {
        if (book.audioDurationMs > 0L) (book.audioDurationMs / 1000L / speechRate.coerceAtLeast(0.5f)).toLong()
        else SentenceSegmenter.estimateSecondsFromWords(book.totalWords, speechRate)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // Hero Header with subtle editorial backdrop gradient (zero heavy GPU blur cost)
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    palette.accentContainer.copy(alpha = 0.65f),
                                    palette.background
                                )
                            )
                        )
                        .padding(bottom = 12.dp)
                ) {
                    Column {
                        // Top bar: Back left, Info right
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Volver",
                                    tint = palette.textPrimary
                                )
                            }
                            IconButton(onClick = { showInfoDialog = true }) {
                                Icon(
                                    Icons.Rounded.Info,
                                    contentDescription = "Información y editar",
                                    tint = palette.textPrimary
                                )
                            }
                        }

                        // Cover + Title + Author + Wavy Progress Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BookCoverView(
                                title = book.title,
                                author = book.author,
                                format = book.format,
                                coverPath = book.coverPath,
                                coverSeed = book.coverSeed,
                                modifier = Modifier
                                    .width(108.dp)
                                    .aspectRatio(0.68f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.outline.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = book.title,
                                    fontFamily = FontRegistry.LiterataFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp,
                                    lineHeight = 26.sp,
                                    color = palette.textPrimary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonOutline,
                                        contentDescription = null,
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = book.author,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    WavyProgressBar(
                                        progress = progressFraction,
                                        activeColor = palette.accent,
                                        trackColor = palette.outline,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(12.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = pctLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                }
                                if (estTotalSec > 0L) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "${book.format} · ${SentenceSegmenter.formatDuration(estTotalSec)} aprox.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Segmented 2-button action card: Mover | Eliminar
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .border(1.dp, palette.outline.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clickable { showMoveSheet = true },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Mover",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(36.dp)
                                .background(palette.outline)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clickable { showDeleteDialog = true },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Eliminar",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }

            // Expandable Synopsis / Description
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .animateContentSize()
                ) {
                    if (synopsisText.isNotBlank()) {
                        Text(
                            text = synopsisText,
                            fontFamily = FontRegistry.LiterataFamily,
                            fontSize = 15.5.sp,
                            lineHeight = 23.sp,
                            color = palette.textPrimary,
                            maxLines = if (synopsisExpanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (canCollapseSynopsis) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { synopsisExpanded = !synopsisExpanded }
                                    .padding(top = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (synopsisExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (synopsisExpanded) "Contraer descripción" else "Expandir descripción",
                                    tint = palette.textSecondary
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showInfoDialog = true }
                        ) {
                            Text(
                                text = "Este documento no incluye sinopsis. Toca aquí o en el icono (i) para añadir una descripción.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }

            // Chapters section
            item {
                HorizontalDivider(
                    color = palette.outline.copy(alpha = 0.5f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Capítulos (${chapters.size})",
                        fontFamily = FontRegistry.LiterataFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = palette.textPrimary
                    )
                    if (isParsing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Indexando…",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                if (chapters.size > 6) {
                    OutlinedTextField(
                        value = chapterFilter,
                        onValueChange = { chapterFilter = it },
                        placeholder = { Text("Filtrar capítulos…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            if (filteredChapters.isEmpty() && !isParsing) {
                item {
                    Text(
                        text = if (chapterFilter.isNotBlank()) "Sin capítulos que coincidan." else "Abre el libro para extraer sus capítulos.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                    )
                }
            } else {
                items(filteredChapters, key = { "${it.bookId}_${it.chapterIndex}" }) { ch ->
                    val isCurrent = ch.chapterIndex == book.currentChapterIndex
                    val est = if (ch.audioEndMs > ch.audioStartMs) (ch.audioEndMs - ch.audioStartMs) / 1000L
                    else SentenceSegmenter.estimateSecondsFromWords(ch.wordCount, speechRate)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenChapter(ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, false)
                            }
                            .background(if (isCurrent) palette.accentContainer.copy(alpha = 0.45f) else Color.Transparent)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (ch.completed) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Oído",
                                tint = palette.success,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                text = "${ch.chapterIndex + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCurrent) palette.accent else palette.textSecondary,
                                modifier = Modifier.width(24.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ch.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${SentenceSegmenter.formatDuration(est)} · ${(ch.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        IconButton(
                            onClick = {
                                onOpenChapter(ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, true)
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Escuchar ${ch.title}",
                                tint = palette.accent
                            )
                        }
                    }
                }
            }
        }

        // Sticky Bottom Pill CTA ("Continuar desde X%" + quick audio button)
        Surface(
            color = palette.background,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onContinueReading,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = if (book.progressPercent > 0f) "Continuar desde $pctLabel" else "Comenzar lectura",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = palette.surface,
                    modifier = Modifier
                        .size(50.dp)
                        .border(1.dp, palette.outline, CircleShape)
                        .clickable(onClick = onPlayAudio)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Headphones,
                            contentDescription = "Escuchar audiolibro",
                            tint = palette.accent
                        )
                    }
                }
            }
        }
    }

    // === Move / Assign Shelves Bottom Sheet ===
    if (showMoveSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoveSheet = false; showNewShelfInput = false },
            containerColor = palette.surface
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mover a estanterías", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    TextButton(onClick = { showNewShelfInput = !showNewShelfInput }) {
                        Icon(Icons.Rounded.CreateNewFolder, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Nueva")
                    }
                }
                if (showNewShelfInput) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        OutlinedTextField(
                            value = newShelfName,
                            onValueChange = { newShelfName = it },
                            placeholder = { Text("Nombre de estantería") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            if (newShelfName.isNotBlank()) {
                                onCreateShelf(newShelfName)
                                newShelfName = ""
                                showNewShelfInput = false
                            }
                        }) { Text("Crear") }
                    }
                }
                shelves.forEach { shelf ->
                    val checked = memberships.any { it.bookId == book.id && it.shelfId == shelf.id }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleBookInShelf(shelf.id, !checked) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onToggleBookInShelf(shelf.id, it) }
                        )
                        Text(shelf.name, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // === Delete Confirmation ===
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Eliminar libro") },
            text = {
                Text("Se quitará «${book.title}» de la lista de Alexandrina. Tu archivo original en el teléfono permanecerá intacto.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    onDeleteBook()
                }) { Text("Eliminar", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancelar") }
            }
        )
    }

    // === Book Info & Edit Metadata Dialog ===
    if (showInfoDialog) {
        var editTitle by remember(book.id) { mutableStateOf(book.title) }
        var editAuthor by remember(book.id) { mutableStateOf(book.author) }
        var editDesc by remember(book.id) { mutableStateOf(book.description) }
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Detalles del libro") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${book.format} · ${book.totalChapters} cap. · ${book.totalWords} pal. · ${book.fileName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Título") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAuthor,
                        onValueChange = { editAuthor = it },
                        label = { Text("Autor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { editDesc = it },
                        label = { Text("Descripción / Sinopsis") },
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateMetadata(editTitle, editAuthor, editDesc)
                    showInfoDialog = false
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showInfoDialog = false }) { Text("Cerrar") }
            }
        )
    }
}

/**
 * Lightweight Compose Canvas wavy progress indicator matching the editorial book-detail design.
 */
@Composable
private fun WavyProgressBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        val strokePx = 2.6.dp.toPx()
        val clamped = progress.coerceIn(0f, 1f)
        val activeEndX = size.width * clamped

        // Remaining straight track
        if (activeEndX < size.width) {
            drawLine(
                color = trackColor,
                start = Offset(activeEndX, midY),
                end = Offset(size.width, midY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Filled subtle sine wave
        if (activeEndX > 2f) {
            val amplitude = size.height * 0.22f
            val wavelength = 28.dp.toPx()
            val path = Path()
            val step = 3f
            var x = 0f
            path.moveTo(0f, midY)
            while (x <= activeEndX) {
                val y = midY + sin((x / wavelength) * 2.0 * PI).toFloat() * amplitude
                path.lineTo(x, y)
                x += step
            }
            if (x - step < activeEndX) {
                val y = midY + sin((activeEndX / wavelength) * 2.0 * PI).toFloat() * amplitude
                path.lineTo(activeEndX, y)
            }
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
