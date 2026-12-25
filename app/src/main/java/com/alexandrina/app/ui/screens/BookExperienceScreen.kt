package com.alexandrina.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.R
import com.alexandrina.app.data.db.BookDedicationEntity
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.service.OnlineNeuralTtsClient
import com.alexandrina.app.service.PlaybackUiState
import com.alexandrina.app.service.SleepTimerState
import com.alexandrina.app.service.SoundEnhancerConfig
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.components.TreeRatingCard
import com.alexandrina.app.ui.components.TreeStageGraphic
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class SelectionTarget(
    val paragraphIndex: Int,
    val paragraphText: String,
    val initialRange: TextRange,
    val sentenceIndex: Int
)

private fun tagColor(tag: String, isDark: Boolean): Color = when (tag.uppercase()) {
    "AMBER" -> if (isDark) Color(0x66D97706) else Color(0x55F59E0B)
    "FOREST" -> if (isDark) Color(0x6610B981) else Color(0x4410B981)
    "SLATE" -> if (isDark) Color(0x6664748B) else Color(0x4464748B)
    else -> if (isDark) Color(0x66E11D48) else Color(0x409F1239) // WINE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookExperienceScreen(
    book: BookEntity,
    chapters: List<ChapterEntity>,
    paragraphs: List<String>,
    activeChapterIdx: Int,
    activeSentenceIdx: Int,
    isLoadingReader: Boolean,
    bookmarks: List<BookmarkEntity>,
    customFonts: List<CustomFontEntity>,
    dedications: List<BookDedicationEntity> = emptyList(),
    prefs: AppPreferences,
    playback: PlaybackUiState,
    initialAudioMode: Boolean,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekSentencePlaying: (Int, Int) -> Unit,
    onMoveBookmarkQuietly: (Int, Int) -> Unit,
    onSeekPercent: (Float) -> Unit,
    onSetSleepTimer: (String, Int) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onRefreshVoices: () -> Unit,
    onSelectTtsEngine: (String) -> Unit,
    onCacheCurrentChapter: () -> Unit = {},
    onRateBook: (Int) -> Unit = {},
    onMarkRatingPromptShown: () -> Unit = {},
    onOpenShareBook: () -> Unit = {},
    onUpdatePrefs: (syncTts: Boolean, (AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: () -> Unit,
    onSaveHighlightOrNote: (
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        audioPositionMs: Long,
        quote: String,
        note: String,
        colorTag: String,
        paragraphIndex: Int,
        startOffset: Int,
        endOffset: Int,
        entryType: String
    ) -> Unit,
    onUpdateBookmarkNote: (id: String, newNote: String, newColorTag: String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onLookupDictionary: (String) -> Unit,
    onExportBookmarksMd: (BookEntity, List<BookmarkEntity>) -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val isAudioFile = book.format == "AUDIO"
    var isAudioMode by remember(book.id, isAudioFile, initialAudioMode) {
        mutableStateOf(isAudioFile || initialAudioMode)
    }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var showCompletionRatePrompt by remember(book.id) { mutableStateOf(false) }
    var chainExpanded by remember(book.id) { mutableStateOf(false) }
    var selectionTarget by remember { mutableStateOf<SelectionTarget?>(null) }
    var editingBookmark by remember { mutableStateOf<BookmarkEntity?>(null) }

    val isBookPlaying = playback.currentBook?.id == book.id && playback.isPlaying
    val activeProgressPct = if (playback.currentBook?.id == book.id) playback.progressPercent else book.progressPercent
    val currentChapter = chapters.getOrNull(activeChapterIdx)

    val spans = remember(paragraphs) { SentenceSegmenter.buildChapterSpans(paragraphs) }
    val spansByPara = remember(spans) { spans.groupBy { it.paragraphIndex } }
    val activeSpan = spans.getOrNull(activeSentenceIdx)

    val bookBookmarks = remember(bookmarks, book.id) { bookmarks.filter { it.bookId == book.id } }
    val chapterHighlights = remember(bookBookmarks, activeChapterIdx) {
        bookBookmarks.filter {
            it.chapterIndex == activeChapterIdx &&
                (it.entryType == "HIGHLIGHT" || it.entryType == "WORD") &&
                it.paragraphIndex >= 0 &&
                it.startOffset >= 0 &&
                it.endOffset > it.startOffset
        }.groupBy { it.paragraphIndex }
    }
    val highlightNotesOnly = remember(bookBookmarks) {
        bookBookmarks.filter { it.entryType != "WORD" }
    }
    val savedWords = remember(bookBookmarks) {
        bookBookmarks.filter { it.entryType == "WORD" }
    }

    val readerFontFamily = remember(prefs.readerFontId, customFonts) {
        FontRegistry.resolve(prefs.readerFontId, customFonts)
    }
    val textAlign = when (prefs.textAlignMode) {
        "CENTER" -> TextAlign.Center
        "JUSTIFY" -> TextAlign.Justify
        else -> TextAlign.Start
    }

    val remainingSec = remember(book.totalWords, activeProgressPct, prefs.speechRate, playback.audioDurationMs, playback.currentAudioPositionMs) {
        if (isAudioFile && playback.audioDurationMs > 0L) {
            ((playback.audioDurationMs - playback.currentAudioPositionMs).coerceAtLeast(0L) / 1000L / prefs.speechRate.coerceAtLeast(0.5f)).toLong()
        } else {
            val remWords = (book.totalWords * (1f - (activeProgressPct / 100f))).toInt().coerceAtLeast(0)
            SentenceSegmenter.estimateSecondsFromWords(remWords, prefs.speechRate)
        }
    }

    LaunchedEffect(activeProgressPct, book.rating, book.ratingPromptShown) {
        if (activeProgressPct >= 99.5f && book.rating == 0 && !book.ratingPromptShown && !showCompletionRatePrompt) {
            showCompletionRatePrompt = true
            onMarkRatingPromptShown()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Clean decluttered Top App Bar: Back | Leer/Audio | 2 icons max
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 4.dp, vertical = 6.dp),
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
            if (!isAudioFile && !isAudioMode) {
                IconButton(onClick = { showAppearanceSheet = true }) {
                    Icon(Icons.Rounded.FontDownload, "Tipografía y colores", tint = palette.textPrimary)
                }
            } else {
                IconButton(onClick = { showSleepSheet = true }) {
                    Icon(Icons.Rounded.NightlightRound, "Temporizador de sueño", tint = palette.textPrimary)
                }
            }
            IconButton(onClick = { showChaptersSheet = true }) {
                Icon(Icons.AutoMirrored.Rounded.List, "Capítulos y notas", tint = palette.textPrimary)
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.outline))

        if ((isLoadingReader || playback.isLoading) && chapters.isEmpty() && !isAudioFile) {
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
                        .height(226.dp)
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
                    QuickPill("Voz (ES)", Icons.AutoMirrored.Rounded.VolumeUp) {
                        onRefreshVoices()
                        showVoiceSheet = true
                    }
                    QuickPill(sleepText, Icons.Rounded.NightlightRound, active = playback.sleepTimer !is SleepTimerState.Off) {
                        showSleepSheet = true
                    }
                    QuickPill("Capítulos", Icons.AutoMirrored.Rounded.List) { showChaptersSheet = true }
                }
            }
        } else {
            // === SYNCHRONIZED TEXT READER VIEW (NEVER auto-resumes on tap when paused!) ===
            val listState = rememberLazyListState()
            val activeParagraphIdx = activeSpan?.paragraphIndex ?: 0

            LaunchedEffect(activeParagraphIdx, activeChapterIdx, prefs.autoScrollActiveSentence, isBookPlaying) {
                if (prefs.autoScrollActiveSentence && isBookPlaying && paragraphs.isNotEmpty()) {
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
                    if (activeChapterIdx == 0 && dedications.isNotEmpty()) {
                        val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale("es", "ES")) }
                        val latest = dedications.last()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFFAF9F6),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 18.dp)
                                .border(1.5.dp, Color(0xFF9F1239), RoundedCornerShape(16.dp))
                                .animateContentSize()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_alexandrina_seal),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(Color(0xFF9F1239)),
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "EX LIBRIS · ALEXANDRINA",
                                    fontSize = 10.sp,
                                    letterSpacing = 1.6.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF9F1239)
                                )
                                if (latest.treeRating > 0) {
                                    Spacer(Modifier.height(6.dp))
                                    TreeStageGraphic(stage = latest.treeRating, modifier = Modifier.size(34.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "De ${latest.senderAlias} para ${latest.recipientAlias}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF9F1239),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "«${latest.message}»",
                                    fontFamily = FontRegistry.LiterataFamily,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 15.5.sp,
                                    lineHeight = 22.sp,
                                    color = Color(0xFF1F1B18),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    dateFmt.format(Date(latest.createdAt)),
                                    fontSize = 11.sp,
                                    color = Color(0xFF655A54)
                                )
                                if (dedications.size > 1) {
                                    TextButton(onClick = { chainExpanded = !chainExpanded }) {
                                        Text(
                                            if (chainExpanded) "Ocultar dedicatorias anteriores" else "Ver cadena de ${dedications.size} lectores",
                                            fontSize = 12.sp,
                                            color = Color(0xFF9F1239)
                                        )
                                    }
                                    if (chainExpanded) {
                                        dedications.dropLast(1).asReversed().forEach { prev ->
                                            HorizontalDivider(color = Color(0x339F1239), modifier = Modifier.padding(vertical = 6.dp))
                                            Text(
                                                "De ${prev.senderAlias} para ${prev.recipientAlias} · ${dateFmt.format(Date(prev.createdAt))}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF9F1239),
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                "«${prev.message}»",
                                                fontFamily = FontRegistry.LiterataFamily,
                                                fontStyle = FontStyle.Italic,
                                                fontSize = 13.5.sp,
                                                color = Color(0xFF3E3530),
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                    val savedForPara = chapterHighlights[pIdx].orEmpty()
                    val isDark = palette.isDark

                    val annotated = remember(paraText, paraSpans, savedForPara, activeSentenceIdx, palette, prefs.highlightStyle, isDark) {
                        buildAnnotatedString {
                            append(paraText)
                            // Permanent user highlights & saved words
                            savedForPara.forEach { hl ->
                                val s = hl.startOffset.coerceIn(0, paraText.length)
                                val e = hl.endOffset.coerceIn(s, paraText.length)
                                if (e > s) {
                                    addStringAnnotation("highlight", hl.id, s, e)
                                    addStyle(
                                        SpanStyle(
                                            background = tagColor(hl.colorTag, isDark),
                                            textDecoration = if (hl.entryType == "WORD") TextDecoration.Underline else TextDecoration.None
                                        ),
                                        s,
                                        e
                                    )
                                }
                            }
                            // Active playback / bookmark sentence indicator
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

                    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

                    Text(
                        text = annotated,
                        style = TextStyle(
                            fontFamily = readerFontFamily,
                            fontSize = prefs.fontSizeSp.sp,
                            lineHeight = (prefs.fontSizeSp * prefs.lineHeightMultiplier).sp,
                            fontWeight = if (prefs.readerBold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (prefs.readerItalic) FontStyle.Italic else FontStyle.Normal,
                            fontSynthesis = FontSynthesis.All,
                            color = palette.textPrimary,
                            textAlign = textAlign
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(annotated, isBookPlaying, activeChapterIdx, pIdx) {
                                detectTapGestures(
                                    onTap = { pos ->
                                        val lr = layoutResult ?: return@detectTapGestures
                                        val offset = lr.getOffsetForPosition(pos).coerceIn(0, paraText.length)
                                        val hlHit = annotated.getStringAnnotations("highlight", offset, offset).firstOrNull()
                                        if (hlHit != null) {
                                            editingBookmark = bookBookmarks.firstOrNull { it.id == hlHit.item }
                                            return@detectTapGestures
                                        }
                                        val sHit = annotated.getStringAnnotations("sentence", offset, offset).firstOrNull()
                                        val sIdx = sHit?.item?.toIntOrNull() ?: return@detectTapGestures
                                        if (isBookPlaying) {
                                            onSeekSentencePlaying(activeChapterIdx, sIdx)
                                        } else {
                                            // Paused: move marker silently — NEVER resume audio!
                                            onMoveBookmarkQuietly(activeChapterIdx, sIdx)
                                        }
                                    },
                                    onLongPress = { pos ->
                                        val lr = layoutResult ?: return@detectTapGestures
                                        val offset = lr.getOffsetForPosition(pos).coerceIn(0, (paraText.length - 1).coerceAtLeast(0))
                                        val wordRange = runCatching { lr.getWordBoundary(offset) }
                                            .getOrDefault(TextRange(offset, offset))
                                        val sHit = annotated.getStringAnnotations("sentence", offset, offset).firstOrNull()
                                        val sIdx = sHit?.item?.toIntOrNull() ?: activeSentenceIdx
                                        selectionTarget = SelectionTarget(
                                            paragraphIndex = pIdx,
                                            paragraphText = paraText,
                                            initialRange = wordRange,
                                            sentenceIndex = sIdx
                                        )
                                    }
                                )
                            },
                        onTextLayout = { layoutResult = it }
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
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${SentenceSegmenter.formatPercent(activeProgressPct)} · Restan ${SentenceSegmenter.formatDuration(remainingSec)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (isBookPlaying) "Toca una frase para saltar · Mantén para remarcar"
                                else "Pausado · Mantén para remarcar o buscar palabra",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { showBookmarkDialog = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.BookmarkAdd, "Guardar marcador", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onRefreshVoices(); showVoiceSheet = true }, modifier = Modifier.size(40.dp)) {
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

    // === Free Selection / Highlight / Dictionary Studio Sheet ===
    selectionTarget?.let { target ->
        TextSelectionStudioSheet(
            target = target,
            chapterIndex = activeChapterIdx,
            chapterTitle = currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}",
            isDark = palette.isDark,
            onDismiss = { selectionTarget = null },
            onLookupDictionary = { word ->
                onLookupDictionary(word)
            },
            onSaveWord = { word, start, end ->
                onSaveHighlightOrNote(
                    activeChapterIdx,
                    currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}",
                    target.sentenceIndex,
                    playback.currentAudioPositionMs,
                    word,
                    "",
                    "AMBER",
                    target.paragraphIndex,
                    start,
                    end,
                    "WORD"
                )
                selectionTarget = null
            },
            onSaveHighlight = { quote, note, colorTag, start, end ->
                onSaveHighlightOrNote(
                    activeChapterIdx,
                    currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}",
                    target.sentenceIndex,
                    playback.currentAudioPositionMs,
                    quote,
                    note,
                    colorTag,
                    target.paragraphIndex,
                    start,
                    end,
                    "HIGHLIGHT"
                )
                selectionTarget = null
            },
            onPlaceMarkerQuietly = {
                onMoveBookmarkQuietly(activeChapterIdx, target.sentenceIndex)
                selectionTarget = null
            }
        )
    }

    // === Edit / Delete Existing Highlight Dialog ===
    editingBookmark?.let { bm ->
        var noteText by remember(bm.id) { mutableStateOf(bm.note) }
        var colorTag by remember(bm.id) { mutableStateOf(bm.colorTag) }
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            title = { Text(if (bm.entryType == "WORD") "Palabra guardada" else "Frase remarcada") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("«${bm.quote}»", fontFamily = readerFontFamily, fontSize = 14.sp, color = palette.textPrimary)
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Nota o significado (opcional)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("WINE" to "Vino", "AMBER" to "Ámbar", "FOREST" to "Bosque", "SLATE" to "Pizarra")) { (id, lbl) ->
                            FilterChip(selected = colorTag == id, onClick = { colorTag = id }, label = { Text(lbl) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onLookupDictionary(bm.quote) }) {
                            Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Diccionario")
                        }
                        TextButton(onClick = {
                            onDeleteBookmark(bm.id)
                            editingBookmark = null
                        }) { Text("Eliminar", color = palette.danger) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateBookmarkNote(bm.id, noteText, colorTag)
                    editingBookmark = null
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) { Text("Cerrar") }
            }
        )
    }

    // === 3-Tab Drawer: Capítulos | Remarcados | Vocabulario ===
    if (showChaptersSheet) {
        var sheetTab by remember { mutableIntStateOf(0) }
        var filterCh by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().height(520.dp)) {
                TabRow(selectedTabIndex = sheetTab, containerColor = palette.surface) {
                    Tab(selected = sheetTab == 0, onClick = { sheetTab = 0 }, text = { Text("Capítulos (${chapters.size})") })
                    Tab(selected = sheetTab == 1, onClick = { sheetTab = 1 }, text = { Text("Remarcados (${highlightNotesOnly.size})") })
                    Tab(selected = sheetTab == 2, onClick = { sheetTab = 2 }, text = { Text("Palabras (${savedWords.size})") })
                }
                when (sheetTab) {
                    0 -> {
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
                                            val targetSent = if (ch.completed) 0 else ch.lastSentenceIndex
                                            if (isBookPlaying) onSeekSentencePlaying(ch.chapterIndex, targetSent)
                                            else onMoveBookmarkQuietly(ch.chapterIndex, targetSent)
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
                                    IconButton(
                                        onClick = {
                                            onSeekSentencePlaying(ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex)
                                            showChaptersSheet = false
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, "Escuchar", tint = palette.accent, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (bookBookmarks.isNotEmpty()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
                                OutlinedButton(onClick = { onExportBookmarksMd(book, bookBookmarks) }) {
                                    Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Exportar .md")
                                }
                            }
                        }
                        if (highlightNotesOnly.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text("Mantén presionado cualquier texto para remarcar una frase libremente.", color = palette.textSecondary, textAlign = TextAlign.Center)
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(highlightNotesOnly, key = { it.id }) { bm ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.background,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (isBookPlaying) onSeekSentencePlaying(bm.chapterIndex, bm.sentenceIndex)
                                                else onMoveBookmarkQuietly(bm.chapterIndex, bm.sentenceIndex)
                                                showChaptersSheet = false
                                            }
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(tagColor(bm.colorTag, palette.isDark))
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            ) {
                                                Text("«${bm.quote}»", fontFamily = readerFontFamily, fontSize = 14.sp, color = palette.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (bm.note.isNotBlank()) {
                                                Spacer(Modifier.height(5.dp))
                                                Text(bm.note, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("${bm.chapterTitle} · ${SentenceSegmenter.formatPercent(bm.progressPercent)}", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                                Row {
                                                    IconButton(onClick = { editingBookmark = bm }, modifier = Modifier.size(30.dp)) {
                                                        Icon(Icons.Rounded.Edit, "Editar", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                                    }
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
                    else -> {
                        if (savedWords.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text("Mantén presionada cualquier palabra para guardarla o buscarla en el diccionario.", color = palette.textSecondary, textAlign = TextAlign.Center)
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(savedWords, key = { it.id }) { w ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.background,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(w.quote, fontFamily = readerFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.textPrimary)
                                                Text(w.note.ifBlank { w.chapterTitle }, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                            }
                                            IconButton(onClick = { onLookupDictionary(w.quote) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Rounded.Search, "Buscar en diccionario", tint = palette.accent, modifier = Modifier.size(19.dp))
                                            }
                                            IconButton(onClick = { onDeleteBookmark(w.id) }, modifier = Modifier.size(34.dp)) {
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

    // === Simplified Voice Sheet (Network / Offline + 1-tap Cache + 3 Profiles + Collapsed 4-Control Sound Enhancer) ===
    if (showVoiceSheet) {
        var draftRate by remember(prefs.speechRate) { mutableFloatStateOf(prefs.speechRate) }
        var draftWarmth by remember(prefs.soundWarmth) { mutableFloatStateOf(prefs.soundWarmth) }
        var draftAntiMetallic by remember(prefs.soundAntiMetallic) { mutableFloatStateOf(prefs.soundAntiMetallic) }
        var draftRoom by remember(prefs.soundRoomAmbience) { mutableFloatStateOf(prefs.soundRoomAmbience) }
        var draftPause by remember(prefs.paragraphPauseMs) { mutableFloatStateOf(prefs.paragraphPauseMs.toFloat()) }
        var showSoundTuning by remember { mutableStateOf(false) }

        val visibleVoices = remember(playback.availableVoices, prefs.useNetworkVoices) {
            if (prefs.useNetworkVoices) playback.availableVoices
            else playback.availableVoices.filter { it.isOffline }
        }

        ModalBottomSheet(onDismissRequest = { showVoiceSheet = false }, containerColor = palette.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voz y sonido", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (playback.isOnline && prefs.useNetworkVoices) palette.accentContainer else palette.surfaceVariant
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = if (playback.isOnline && prefs.useNetworkVoices) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = if (playback.isOnline && prefs.useNetworkVoices) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (playback.isOnline && prefs.useNetworkVoices) "En red · Neuronal" else "Offline · Local",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (playback.isOnline && prefs.useNetworkVoices) palette.accent else palette.textSecondary
                            )
                        }
                    }
                }

                // Network toggle + 1-tap chapter download
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Usar voces en red cuando haya internet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(
                        checked = prefs.useNetworkVoices,
                        onCheckedChange = { c -> onUpdatePrefs(true) { it.copy(useNetworkVoices = c) } }
                    )
                }

                if (!isAudioFile) {
                    if (playback.isDownloadingChapterAudio) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Descargando capítulo… ${(playback.chapterDownloadProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                            LinearProgressIndicator(
                                progress = { playback.chapterDownloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                                color = palette.accent
                            )
                        }
                    } else if (playback.isCurrentChapterCached) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.surfaceVariant.copy(alpha = 0.6f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = palette.success, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Capítulo guardado offline con voz neuronal",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                        }
                    } else if (prefs.useNetworkVoices) {
                        OutlinedButton(
                            onClick = onCacheCurrentChapter,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Descargar este capítulo para offline")
                        }
                    }
                }

                // 3 One-Tap Sound Profiles
                Column {
                    Text("Perfil de sonido", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "WARM" to "Cálido",
                            "NIGHT" to "Noche",
                            "CLEAR" to "Nítido"
                        ).forEach { (id, lbl) ->
                            FilterChip(
                                selected = prefs.voiceTimbrePreset == id,
                                onClick = {
                                    val cfg = SoundEnhancerConfig.fromPreset(id)
                                    draftWarmth = cfg.warmth
                                    draftAntiMetallic = cfg.antiMetallic
                                    draftRoom = cfg.roomAmbience
                                    onUpdatePrefs(true) {
                                        it.copy(
                                            voiceTimbrePreset = cfg.preset,
                                            soundWarmth = cfg.warmth,
                                            soundAntiMetallic = cfg.antiMetallic,
                                            soundRoomAmbience = cfg.roomAmbience
                                        )
                                    }
                                },
                                label = { Text(lbl) }
                            )
                        }
                    }
                }

                // Speed chips + slider
                Column {
                    Text("Velocidad: ${String.format("%.2f", draftRate)}×", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(0.85f, 1.0f, 1.15f, 1.25f, 1.5f)) { s ->
                            FilterChip(
                                selected = kotlin.math.abs(draftRate - s) < 0.02f,
                                onClick = {
                                    draftRate = s
                                    onUpdatePrefs(true) { it.copy(speechRate = s) }
                                },
                                label = { Text("${s}×") }
                            )
                        }
                    }
                    Slider(
                        value = draftRate,
                        onValueChange = { draftRate = it },
                        onValueChangeFinished = { onUpdatePrefs(true) { it.copy(speechRate = draftRate) } },
                        valueRange = 0.5f..2.25f
                    )
                }

                // Clean Spanish Voice Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voces en español (${visibleVoices.size})", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { onPreviewVoice(prefs.ttsVoiceName) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Probar")
                    }
                }
                if (visibleVoices.isEmpty()) {
                    Text(
                        "No se detectaron voces locales en español. Activa las voces en red o instala español en los ajustes del teléfono.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        visibleVoices.forEach { v ->
                            val selected = prefs.ttsVoiceName == v.name || (prefs.ttsVoiceName.isBlank() && v == visibleVoices.first())
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) palette.accentContainer else Color.Transparent)
                                    .clickable {
                                        onUpdatePrefs(true) { it.copy(ttsVoiceName = v.name) }
                                        onPreviewVoice(v.name)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        v.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(v.label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }

                // Collapsed "Mejorar sonido" accordion with 4 intuitive controls
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                        .animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showSoundTuning = !showSoundTuning }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Mejorar sonido",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                if (showSoundTuning) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = palette.accent
                            )
                        }
                        if (showSoundTuning) {
                            Text("Calidez / Graves: ${(draftWarmth * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = draftWarmth,
                                onValueChange = { draftWarmth = it },
                                onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundWarmth = draftWarmth) } },
                                valueRange = 0f..1f
                            )
                            Text("Suavizado anti-metálico: ${(draftAntiMetallic * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = draftAntiMetallic,
                                onValueChange = { draftAntiMetallic = it },
                                onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundAntiMetallic = draftAntiMetallic) } },
                                valueRange = 0f..1f
                            )
                            Text("Acústica de sala: ${(draftRoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = draftRoom,
                                onValueChange = { draftRoom = it },
                                onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundRoomAmbience = draftRoom) } },
                                valueRange = 0f..1f
                            )
                            Text("Pausas naturales: ${draftPause.toInt()} ms", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = draftPause,
                                onValueChange = { draftPause = it },
                                onValueChangeFinished = { onUpdatePrefs(true) { it.copy(paragraphPauseMs = draftPause.toInt()) } },
                                valueRange = 0f..1200f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Diferenciar diálogos del narrador", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = prefs.dialogueVoiceStyle,
                                    onCheckedChange = { c -> onUpdatePrefs(true) { it.copy(dialogueVoiceStyle = c) } }
                                )
                            }
                            if (playback.availableEngines.size > 1) {
                                Text("Motor local de respaldo", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)) {
                                    items(playback.availableEngines, key = { it.packageName }) { eng ->
                                        val selected = playback.activeEnginePackage == eng.packageName || prefs.ttsEnginePackage == eng.packageName
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onSelectTtsEngine(eng.packageName) },
                                            label = { Text(eng.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // === Gentle 100% Completion Evolutionary Tree Rating & Share Dialog ===
    if (showCompletionRatePrompt) {
        AlertDialog(
            onDismissRequest = { showCompletionRatePrompt = false },
            title = { Text("¡Terminaste «${book.title}»!") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "¿Qué tanto floreció esta lectura para ti? Puedes calificarla con el árbol y compartirla con dedicatoria.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    TreeRatingCard(
                        rating = book.rating,
                        onRate = { r -> onRateBook(r) }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCompletionRatePrompt = false
                    onOpenShareBook()
                }) {
                    Icon(Icons.Rounded.CardGiftcard, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Dedicar / Compartir")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCompletionRatePrompt = false }) { Text("Ahora no") }
            }
        )
    }

    // === Reader Appearance Sheet (Alignment, Bold, Italic, Size -A/+A, Colors, Fonts) ===
    if (showAppearanceSheet) {
        var draftFontSize by remember(prefs.fontSizeSp) { mutableFloatStateOf(prefs.fontSizeSp) }
        var draftLineHeight by remember(prefs.lineHeightMultiplier) { mutableFloatStateOf(prefs.lineHeightMultiplier) }

        ModalBottomSheet(onDismissRequest = { showAppearanceSheet = false }, containerColor = palette.surface) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("Colores y tipografía", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Spacer(Modifier.height(10.dp))
                Text("Paleta", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AlexandrinaPalettes.all, key = { it.id }) { p ->
                        FilterChip(
                            selected = prefs.paletteId == p.id,
                            onClick = { onUpdatePrefs(false) { it.copy(paletteId = p.id) } },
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
                            onClick = { onUpdatePrefs(false) { it.copy(readerFontId = f.id) } },
                            label = { Text(f.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Alineación", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("LEFT" to "Izquierda", "CENTER" to "Centrado", "JUSTIFY" to "Justificado").forEach { (id, lbl) ->
                        FilterChip(
                            selected = prefs.textAlignMode == id,
                            onClick = { onUpdatePrefs(false) { it.copy(textAlignMode = id, justifyText = id == "JUSTIFY") } },
                            label = { Text(lbl) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.readerBold,
                        onClick = { onUpdatePrefs(false) { it.copy(readerBold = !it.readerBold) } },
                        label = { Text("Negrita", fontWeight = FontWeight.Bold) }
                    )
                    FilterChip(
                        selected = prefs.readerItalic,
                        onClick = { onUpdatePrefs(false) { it.copy(readerItalic = !it.readerItalic) } },
                        label = { Text("Itálica", fontStyle = FontStyle.Italic) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tamaño: ${draftFontSize.toInt()} sp", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(
                            onClick = {
                                val next = (draftFontSize - 1f).coerceIn(12f, 34f)
                                draftFontSize = next
                                onUpdatePrefs(false) { it.copy(fontSizeSp = next) }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("A-") }
                        OutlinedButton(
                            onClick = {
                                val next = (draftFontSize + 1f).coerceIn(12f, 34f)
                                draftFontSize = next
                                onUpdatePrefs(false) { it.copy(fontSizeSp = next) }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("A+") }
                    }
                }
                Slider(
                    value = draftFontSize,
                    onValueChange = { draftFontSize = it },
                    onValueChangeFinished = { onUpdatePrefs(false) { it.copy(fontSizeSp = draftFontSize) } },
                    valueRange = 12f..34f
                )
                Text("Interlineado: ${String.format("%.2f", draftLineHeight)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = draftLineHeight,
                    onValueChange = { draftLineHeight = it },
                    onValueChangeFinished = { onUpdatePrefs(false) { it.copy(lineHeightMultiplier = draftLineHeight) } },
                    valueRange = 1.3f..2.2f
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Seguir frase activa al escuchar", style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = prefs.autoScrollActiveSentence, onCheckedChange = { c -> onUpdatePrefs(false) { it.copy(autoScrollActiveSentence = c) } })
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("WINE" to "Vino", "AMBER" to "Ámbar", "FOREST" to "Bosque", "SLATE" to "Pizarra")) { (id, lbl) ->
                            FilterChip(selected = colorTag == id, onClick = { colorTag = id }, label = { Text(lbl) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveHighlightOrNote(
                        activeChapterIdx,
                        currentChapter?.title ?: "Capítulo ${activeChapterIdx + 1}",
                        activeSentenceIdx,
                        playback.currentAudioPositionMs,
                        quote,
                        note,
                        colorTag,
                        activeSpan?.paragraphIndex ?: -1,
                        activeSpan?.startInParagraph ?: -1,
                        activeSpan?.endInParagraph ?: -1,
                        "BOOKMARK"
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSelectionStudioSheet(
    target: SelectionTarget,
    chapterIndex: Int,
    chapterTitle: String,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onLookupDictionary: (String) -> Unit,
    onSaveWord: (String, Int, Int) -> Unit,
    onSaveHighlight: (quote: String, note: String, colorTag: String, start: Int, end: Int) -> Unit,
    onPlaceMarkerQuietly: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val text = target.paragraphText
    var tfv by remember(target) {
        mutableStateOf(
            TextFieldValue(
                text = text,
                selection = TextRange(
                    target.initialRange.start.coerceIn(0, text.length),
                    target.initialRange.end.coerceIn(0, text.length)
                )
            )
        )
    }
    var note by remember(target) { mutableStateOf("") }
    var colorTag by remember { mutableStateOf("WINE") }

    val selStart = minOf(tfv.selection.start, tfv.selection.end).coerceIn(0, text.length)
    val selEnd = maxOf(tfv.selection.start, tfv.selection.end).coerceIn(selStart, text.length)
    val selectedText = text.substring(selStart, selEnd).trim()
    val isSingleWord = selectedText.isNotEmpty() && !selectedText.contains(' ')

    fun expandByWord(deltaStart: Int, deltaEnd: Int) {
        var s = selStart
        var e = selEnd
        if (deltaStart < 0 && s > 0) {
            var i = (s - 1).coerceAtLeast(0)
            while (i > 0 && text[i].isWhitespace()) i--
            while (i > 0 && !text[i - 1].isWhitespace()) i--
            s = i
        }
        if (deltaEnd > 0 && e < text.length) {
            var i = e
            while (i < text.length && text[i].isWhitespace()) i++
            while (i < text.length && !text[i].isWhitespace()) i++
            e = i
        }
        tfv = tfv.copy(selection = TextRange(s, e))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Selección libre · $chapterTitle",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Text(
                "Arrastra los controles sobre el texto para elegir cualquier palabra o fragmento, incluso entre signos de puntuación.",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )

            OutlinedTextField(
                value = tfv,
                onValueChange = { incoming ->
                    // Read-only text while allowing free selection handles
                    tfv = TextFieldValue(text = text, selection = incoming.selection)
                },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 6
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            tfv = tfv.copy(selection = TextRange(target.initialRange.start.coerceIn(0, text.length), target.initialRange.end.coerceIn(0, text.length)))
                        },
                        label = { Text("Palabra") }
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { expandByWord(-1, 0) },
                        label = { Text("← 1 pal.") }
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { expandByWord(0, 1) },
                        label = { Text("+1 pal. →") }
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { tfv = tfv.copy(selection = TextRange(0, text.length)) },
                        label = { Text("Párrafo") }
                    )
                }
            }

            if (selectedText.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = tagColor(colorTag, isDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "«${selectedText.take(200)}»",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { if (selectedText.isNotEmpty()) onLookupDictionary(selectedText) },
                    enabled = selectedText.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Diccionario")
                }
                OutlinedButton(
                    onClick = { if (selectedText.isNotEmpty()) onSaveWord(selectedText, selStart, selEnd) },
                    enabled = selectedText.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isSingleWord) "Guardar palabra" else "Vocabulario")
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("WINE" to "Vino", "AMBER" to "Ámbar", "FOREST" to "Bosque", "SLATE" to "Pizarra")) { (id, lbl) ->
                    FilterChip(selected = colorTag == id, onClick = { colorTag = id }, label = { Text(lbl) })
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Nota personal (opcional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    if (selectedText.isNotEmpty()) {
                        onSaveHighlight(selectedText, note, colorTag, selStart, selEnd)
                    }
                },
                enabled = selectedText.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.BorderColor, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Remarcar y guardar frase")
            }

            TextButton(
                onClick = onPlaceMarkerQuietly,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Colocar marcador aquí (sin reproducir)", color = palette.textSecondary)
            }
            Spacer(Modifier.height(10.dp))
        }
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
