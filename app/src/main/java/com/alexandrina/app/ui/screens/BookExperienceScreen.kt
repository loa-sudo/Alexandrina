package com.alexandrina.app.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.service.PlaybackUiState
import com.alexandrina.app.service.SleepTimerState
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import kotlinx.serialization.json.Json

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookExperienceScreen(
    book: BookEntity,
    chapters: List<ChapterEntity>,
    bookmarks: List<BookmarkEntity>,
    customFonts: List<CustomFontEntity>,
    prefs: AppPreferences,
    playback: PlaybackUiState,
    initialAudioMode: Boolean,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekSentence: (Int, Int) -> Unit,
    onSeekPercent: (Float) -> Unit,
    onSetSleepTimer: (String, Int) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onUpdatePrefs: ((AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: () -> Unit,
    onSaveBookmark: (Int, String, Int, Long, String, String, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onExportBookmarksMd: (BookEntity, List<BookmarkEntity>) -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val isAudioFile = book.format == "AUDIO"
    var isAudioMode by remember(book.id, isAudioFile) { mutableStateOf(isAudioFile || initialAudioMode) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }

    val json = remember { Json { ignoreUnknownKeys = true } }
    val activeChapterIdx = if (playback.currentBook?.id == book.id) playback.currentChapterIndex else book.currentChapterIndex
    val activeSentenceIdx = if (playback.currentBook?.id == book.id) playback.currentSentenceIndex else book.currentSentenceIndex
    val activeProgressPct = if (playback.currentBook?.id == book.id) playback.progressPercent else book.progressPercent
    val isBookPlaying = playback.currentBook?.id == book.id && playback.isPlaying
    val currentChapter = chapters.getOrNull(activeChapterIdx)

    val paragraphs = remember(currentChapter?.paragraphsJson) {
        currentChapter?.let {
            runCatching { json.decodeFromString<List<String>>(it.paragraphsJson) }.getOrDefault(emptyList())
        }.orEmpty()
    }
    val spans = remember(paragraphs) { SentenceSegmenter.buildChapterSpans(paragraphs) }
    val spansByPara = remember(spans) { spans.groupBy { it.paragraphIndex } }
    val activeSpan = spans.getOrNull(activeSentenceIdx)

    val bookBookmarks = remember(bookmarks, book.id) { bookmarks.filter { it.bookId == book.id } }
    val readerFontFamily = remember(prefs.readerFontId, customFonts) {
        FontRegistry.resolve(prefs.readerFontId, customFonts)
    }

    val remainingSec = remember(book.totalWords, activeProgressPct, prefs.speechRate, playback.audioDurationMs, playback.currentAudioPositionMs) {
        if (isAudioFile && playback.audioDurationMs > 0L) {
            ((playback.audioDurationMs - playback.currentAudioPositionMs).coerceAtLeast(0L) / 1000L / prefs.speechRate.coerceAtLeast(0.5f)).toLong()
        } else {
            val remWords = (book.totalWords * (1f - (activeProgressPct / 100f))).toInt().coerceAtLeast(0)
            SentenceSegmenter.estimateSecondsFromWords(remWords, prefs.speechRate)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Top App Bar with Leer | Audio Segmented Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = palette.textPrimary)
            }
            Spacer(Modifier.weight(1f))
            if (!isAudioFile) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surfaceVariant
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        ModeChip("Leer", !isAudioMode, Icons.AutoMirrored.Rounded.MenuBook) { isAudioMode = false }
                        ModeChip("Audio", isAudioMode, Icons.Rounded.Headphones) { isAudioMode = true }
                    }
                }
            } else {
                Text("Audiolibro local", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            }
            Spacer(Modifier.weight(1f))
            if (!isAudioFile) {
                IconButton(onClick = { showAppearanceSheet = true }) {
                    Icon(Icons.Rounded.FontDownload, "Apariencia y fuentes", tint = palette.textPrimary)
                }
            }
            IconButton(onClick = { showBookmarkDialog = true }) {
                Icon(Icons.Rounded.BookmarkAdd, "Guardar marcador", tint = palette.textPrimary)
            }
            IconButton(onClick = { showChaptersSheet = true }) {
                Icon(Icons.AutoMirrored.Rounded.List, "Capítulos y notas", tint = palette.textPrimary)
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.outline))

        if (playback.isLoading && chapters.isEmpty() && !isAudioFile) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = palette.accent)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        playback.statusMessage ?: "Preparando capítulos del libro…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }
        } else if (isAudioMode || isAudioFile) {
            // === AUDIOBOOK PLAYER VIEW ===
            var scrubbing by remember { mutableStateOf(false) }
            var scrubValue by remember { mutableFloatStateOf(activeProgressPct) }
            val displayPct = if (scrubbing) scrubValue else activeProgressPct

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                BookCoverView(
                    title = book.title,
                    author = book.author,
                    format = book.format,
                    coverPath = book.coverPath,
                    coverSeed = book.coverSeed,
                    modifier = Modifier
                        .height(230.dp)
                        .aspectRatio(0.68f)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = book.title,
                        fontFamily = FontRegistry.LiterataFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 21.sp,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.surfaceVariant,
                        modifier = Modifier.clickable { showChaptersSheet = true }
                    ) {
                        Text(
                            text = "${currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}"} (${activeChapterIdx + 1}/${chapters.size.coerceAtLeast(1)})",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                if (!isAudioFile && activeSpan != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                            .clickable { isAudioMode = false }
                    ) {
                        Text(
                            text = "«${activeSpan.text}»",
                            fontFamily = readerFontFamily,
                            fontSize = 14.5.sp,
                            lineHeight = 21.sp,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                // Scrubber Bar
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = displayPct.coerceIn(0f, 100f),
                        onValueChange = {
                            scrubbing = true
                            scrubValue = it
                        },
                        onValueChangeFinished = {
                            scrubbing = false
                            onSeekPercent(scrubValue)
                        },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.surfaceVariant
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isAudioFile && playback.audioDurationMs > 0L)
                                SentenceSegmenter.formatClock(playback.currentAudioPositionMs)
                            else "${SentenceSegmenter.formatPercent(displayPct)} del libro",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                        Text(
                            text = "Restan ${SentenceSegmenter.formatDuration(remainingSec)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                    }
                }

                // Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrevChapter, enabled = activeChapterIdx > 0 || isAudioFile) {
                        Icon(Icons.Rounded.SkipPrevious, "Capítulo anterior", modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }
                    IconButton(onClick = onSkipBack) {
                        Icon(Icons.Rounded.Replay10, "Retroceder ${prefs.skipSeconds}s", modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.accent,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .size(72.dp)
                            .clickable(onClick = onTogglePlay)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isBookPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isBookPlaying) "Pausar" else "Reproducir",
                                tint = palette.onAccent,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                    IconButton(onClick = onSkipForward) {
                        Icon(Icons.Rounded.Forward10, "Adelantar ${prefs.skipSeconds}s", modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }
                    IconButton(onClick = onNextChapter, enabled = activeChapterIdx + 1 < chapters.size) {
                        Icon(Icons.Rounded.SkipNext, "Siguiente capítulo", modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }
                }

                // Quick Bottom Bar
                val sleepText = when (val st = playback.sleepTimer) {
                    is SleepTimerState.Off -> "Dormir"
                    is SleepTimerState.EndOfChapter -> "Fin cap."
                    is SleepTimerState.Countdown -> playback.sleepRemainingSec?.let { SentenceSegmenter.formatClock(it * 1000L) } ?: "${st.totalMinutes}m"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    QuickPill("${String.format("%.2f", prefs.speechRate)}×", Icons.Rounded.Speed) { showVoiceSheet = true }
                    QuickPill("Voz", Icons.Rounded.VolumeUp) { showVoiceSheet = true }
                    QuickPill(sleepText, Icons.Rounded.NightlightRound, active = playback.sleepTimer !is SleepTimerState.Off) {
                        showSleepSheet = true
                    }
                    QuickPill("Capítulos", Icons.AutoMirrored.Rounded.List) { showChaptersSheet = true }
                }
            }
        } else {
            // === SYNCHRONIZED TEXT READER VIEW ===
            val listState = rememberLazyListState()
            val activeParagraphIdx = activeSpan?.paragraphIndex ?: 0

            LaunchedEffect(activeParagraphIdx, activeChapterIdx, prefs.autoScrollActiveSentence) {
                if (prefs.autoScrollActiveSentence && paragraphs.isNotEmpty()) {
                    runCatching { listState.animateScrollToItem((activeParagraphIdx + 1).coerceAtLeast(0)) }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(modifier = Modifier.padding(bottom = 10.dp)) {
                        Text(
                            text = "CAPÍTULO ${activeChapterIdx + 1} DE ${chapters.size.coerceAtLeast(1)}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = palette.accent
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = currentChapter?.title ?: book.title,
                            fontFamily = FontRegistry.LiterataFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 23.sp,
                            lineHeight = 28.sp,
                            color = palette.textPrimary
                        )
                    }
                }

                itemsIndexed(paragraphs) { pIdx, paraText ->
                    val paraSpans = spansByPara[pIdx].orEmpty()
                    val annotated = remember(paraText, paraSpans, activeSentenceIdx, palette, prefs.highlightStyle) {
                        buildAnnotatedString {
                            append(paraText)
                            paraSpans.forEach { sp ->
                                val isCurrent = sp.index == activeSentenceIdx
                                val start = sp.startInParagraph.coerceIn(0, paraText.length)
                                val end = sp.endInParagraph.coerceIn(start, paraText.length)
                                addStringAnnotation("sentence", sp.index.toString(), start, end)
                                if (isCurrent) {
                                    when (prefs.highlightStyle) {
                                        "UNDERLINE" -> addStyle(
                                            SpanStyle(
                                                textDecoration = TextDecoration.Underline,
                                                color = palette.accent,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            start,
                                            end
                                        )
                                        "BORDER" -> addStyle(
                                            SpanStyle(
                                                background = palette.accentContainer,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.textPrimary
                                            ),
                                            start,
                                            end
                                        )
                                        else -> addStyle(
                                            SpanStyle(
                                                background = palette.accentContainer,
                                                color = palette.textPrimary
                                            ),
                                            start,
                                            end
                                        )
                                    }
                                }
                            }
                        }
                    }

                    @Suppress("DEPRECATION")
                    ClickableText(
                        text = annotated,
                        style = TextStyle(
                            fontFamily = readerFontFamily,
                            fontSize = prefs.fontSizeSp.sp,
                            lineHeight = (prefs.fontSizeSp * prefs.lineHeightMultiplier).sp,
                            color = palette.textPrimary,
                            textAlign = if (prefs.justifyText) TextAlign.Justify else TextAlign.Start
                        ),
                        onClick = { offset ->
                            val hit = annotated.getStringAnnotations("sentence", offset, offset).firstOrNull()
                            val idx = hit?.item?.toIntOrNull()
                            if (idx != null) onSeekSentence(activeChapterIdx, idx)
                        }
                    )
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(onClick = onPrevChapter, enabled = activeChapterIdx > 0) {
                            Icon(Icons.Rounded.ChevronLeft, null)
                            Text("Anterior")
                        }
                        Button(
                            onClick = onNextChapter,
                            enabled = activeChapterIdx + 1 < chapters.size,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                        ) {
                            Text("Siguiente")
                            Icon(Icons.Rounded.ChevronRight, null)
                        }
                    }
                }
            }

            // Compact Reader Bottom Bar
            Surface(color = palette.surface, shadowElevation = 6.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { (activeProgressPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = palette.accent,
                        trackColor = palette.surfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${SentenceSegmenter.formatPercent(activeProgressPct)} · Restan ${SentenceSegmenter.formatDuration(remainingSec)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Toca una frase para escuchar desde ahí",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        IconButton(onClick = { showVoiceSheet = true }) {
                            Text(
                                "${String.format("%.1f", prefs.speechRate)}×",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = palette.accent,
                            modifier = Modifier.size(44.dp).clickable(onClick = onTogglePlay)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isBookPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isBookPlaying) "Pausar" else "Escuchar",
                                    tint = palette.onAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // === Chapters & Bookmarks Sheet ===
    if (showChaptersSheet) {
        var sheetTab by remember { mutableIntStateOf(0) }
        var filterCh by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().height(500.dp)) {
                TabRow(selectedTabIndex = sheetTab, containerColor = palette.surface) {
                    Tab(selected = sheetTab == 0, onClick = { sheetTab = 0 }, text = { Text("Capítulos (${chapters.size})") })
                    Tab(selected = sheetTab == 1, onClick = { sheetTab = 1 }, text = { Text("Notas (${bookBookmarks.size})") })
                }
                if (sheetTab == 0) {
                    if (chapters.size > 5) {
                        OutlinedTextField(
                            value = filterCh,
                            onValueChange = { filterCh = it },
                            placeholder = { Text("Filtrar capítulos…") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    val list = if (filterCh.isBlank()) chapters else chapters.filter { it.title.contains(filterCh, true) }
                    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(list, key = { it.chapterIndex }) { ch ->
                            val isCurrent = ch.chapterIndex == activeChapterIdx
                            val est = if (ch.audioEndMs > ch.audioStartMs) (ch.audioEndMs - ch.audioStartMs) / 1000L
                            else SentenceSegmenter.estimateSecondsFromWords(ch.wordCount, prefs.speechRate)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) palette.accentContainer else Color.Transparent)
                                    .clickable {
                                        onSeekSentence(ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex)
                                        showChaptersSheet = false
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (ch.completed) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = palette.success, modifier = Modifier.size(20.dp))
                                } else {
                                    Text("${ch.chapterIndex + 1}", style = MaterialTheme.typography.labelLarge, color = if (isCurrent) palette.accent else palette.textSecondary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ch.title, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${SentenceSegmenter.formatDuration(est)} · ${(ch.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                } else {
                    if (bookBookmarks.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
                            OutlinedButton(onClick = { onExportBookmarksMd(book, bookBookmarks) }) {
                                Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Exportar .md")
                            }
                        }
                    }
                    if (bookBookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("Aún no hay marcadores en este libro.", color = palette.textSecondary)
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(bookBookmarks, key = { it.id }) { bm ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.background,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                                        .clickable {
                                            onSeekSentence(bm.chapterIndex, bm.sentenceIndex)
                                            showChaptersSheet = false
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("«${bm.quote}»", fontFamily = readerFontFamily, fontSize = 14.sp, color = palette.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        if (bm.note.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(bm.note, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("${bm.chapterTitle} · ${SentenceSegmenter.formatPercent(bm.progressPercent)}", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                            IconButton(onClick = { onDeleteBookmark(bm.id) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Rounded.DeleteOutline, "Eliminar", tint = palette.danger, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // === Voice & Speed Sheet ===
    if (showVoiceSheet) {
        ModalBottomSheet(onDismissRequest = { showVoiceSheet = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Velocidad y voz del teléfono", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Spacer(Modifier.height(12.dp))
                Text("Velocidad: ${String.format("%.2f", prefs.speechRate)}×", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0.85f, 1.0f, 1.15f, 1.25f, 1.5f, 1.75f)) { s ->
                        FilterChip(
                            selected = kotlin.math.abs(prefs.speechRate - s) < 0.02f,
                            onClick = { onUpdatePrefs { it.copy(speechRate = s) } },
                            label = { Text("${s}×") }
                        )
                    }
                }
                Slider(
                    value = prefs.speechRate,
                    onValueChange = { v -> onUpdatePrefs { it.copy(speechRate = v) } },
                    valueRange = 0.5f..2.25f
                )
                Text("Tono: ${String.format("%.2f", prefs.speechPitch)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = prefs.speechPitch,
                    onValueChange = { v -> onUpdatePrefs { it.copy(speechPitch = v) } },
                    valueRange = 0.7f..1.3f
                )
                val voices = if (prefs.showAllVoiceLocales) playback.availableVoices
                else playback.availableVoices.filter { it.isSpanish }.ifEmpty { playback.availableVoices }

                if (voices.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Voces disponibles (${voices.size})", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { onPreviewVoice(prefs.ttsVoiceName) }) {
                            Icon(Icons.Rounded.VolumeUp, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Probar")
                        }
                    }
                    LazyColumn(modifier = Modifier.height(180.dp)) {
                        items(voices, key = { it.name }) { v ->
                            val selected = prefs.ttsVoiceName == v.name
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.accentContainer else Color.Transparent)
                                    .clickable {
                                        onUpdatePrefs { it.copy(ttsVoiceName = v.name) }
                                        onPreviewVoice(v.name)
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(v.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(v.label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // === Reader Appearance Sheet ===
    if (showAppearanceSheet) {
        ModalBottomSheet(onDismissRequest = { showAppearanceSheet = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Colores y fuentes de lectura", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Spacer(Modifier.height(10.dp))
                Text("Paleta", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AlexandrinaPalettes.all, key = { it.id }) { p ->
                        FilterChip(
                            selected = prefs.paletteId == p.id,
                            onClick = { onUpdatePrefs { it.copy(paletteId = p.id) } },
                            label = { Text(p.name) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Fuente", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                    TextButton(onClick = onImportCustomFont) {
                        Text("+ Cargar .ttf / .otf", color = palette.accent)
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FontRegistry.allOptions(customFonts), key = { it.id }) { f ->
                        FilterChip(
                            selected = prefs.readerFontId == f.id,
                            onClick = { onUpdatePrefs { it.copy(readerFontId = f.id) } },
                            label = { Text(f.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Tamaño de texto: ${prefs.fontSizeSp.toInt()} sp", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = prefs.fontSizeSp,
                    onValueChange = { v -> onUpdatePrefs { it.copy(fontSizeSp = v) } },
                    valueRange = 14f..28f
                )
                Text("Interlineado: ${String.format("%.2f", prefs.lineHeightMultiplier)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = prefs.lineHeightMultiplier,
                    onValueChange = { v -> onUpdatePrefs { it.copy(lineHeightMultiplier = v) } },
                    valueRange = 1.3f..2.1f
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Texto justificado", style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = prefs.justifyText, onCheckedChange = { c -> onUpdatePrefs { it.copy(justifyText = c) } })
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // === Sleep Timer Sheet ===
    if (showSleepSheet) {
        ModalBottomSheet(onDismissRequest = { showSleepSheet = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Temporizador de apagado", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(selected = playback.sleepTimer is SleepTimerState.Off, onClick = {
                            onSetSleepTimer("OFF", 0); showSleepSheet = false
                        }, label = { Text("Desactivado") })
                    }
                    items(listOf(5, 15, 30, 45, 60)) { mins ->
                        FilterChip(selected = false, onClick = {
                            onSetSleepTimer("MINUTES", mins); showSleepSheet = false
                        }, label = { Text("$mins min") })
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onSetSleepTimer("END_OF_CHAPTER", 0); showSleepSheet = false },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pausar al terminar el capítulo actual")
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // === Add Bookmark Dialog ===
    if (showBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        var colorTag by remember { mutableStateOf("WINE") }
        val quote = activeSpan?.text ?: currentChapter?.title ?: book.title
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("Guardar marcador") },
            text = {
                Column {
                    Text("«${quote.take(180)}»", fontFamily = readerFontFamily, fontSize = 13.5.sp, color = palette.textSecondary)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Nota personal (opcional)") },
                        maxLines = 3
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("WINE" to "Vino", "AMBER" to "Ámbar", "FOREST" to "Bosque", "SLATE" to "Pizarra").forEach { (id, lbl) ->
                            FilterChip(selected = colorTag == id, onClick = { colorTag = id }, label = { Text(lbl) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveBookmark(
                        activeChapterIdx,
                        currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}",
                        activeSentenceIdx,
                        playback.currentAudioPositionMs,
                        quote,
                        note,
                        colorTag
                    )
                    showBookmarkDialog = false
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showBookmarkDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun ModeChip(
    label: String,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) palette.surface else Color.Transparent,
        shadowElevation = if (active) 2.dp else 0.dp,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = if (active) palette.accent else palette.textSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) palette.textPrimary else palette.textSecondary,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun QuickPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) palette.accentContainer else Color.Transparent,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, tint = if (active) palette.accent else palette.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = 11.sp, color = if (active) palette.accent else palette.textSecondary, fontWeight = FontWeight.Medium)
        }
    }
}
