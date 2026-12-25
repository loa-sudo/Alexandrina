package com.alexandrina.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.service.PlaybackCommandClient
import com.alexandrina.app.service.PlaybackStateHolder
import com.alexandrina.app.ui.MainViewModel
import com.alexandrina.app.ui.components.MiniPlayerBar
import com.alexandrina.app.ui.components.ShareDedicationSheet
import com.alexandrina.app.ui.components.TreeStageGraphic
import com.alexandrina.app.ui.screens.BookDetailScreen
import com.alexandrina.app.ui.screens.BookExperienceScreen
import com.alexandrina.app.ui.screens.CommunityScreen
import com.alexandrina.app.ui.screens.HistoryScreen
import com.alexandrina.app.ui.screens.LibraryScreen
import com.alexandrina.app.ui.screens.SearchScreen
import com.alexandrina.app.ui.screens.SettingsScreen
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.AlexandrinaTheme
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette

private data class ShareSheetRequest(
    val book: BookEntity,
    val dedicationOnly: Boolean = false,
    val recipientPreset: String = ""
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional for playback notification on Android 13+ */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        handleIncomingIntent(intent)

        setContent {
            val prefs by viewModel.preferences.collectAsState()
            val palette = remember(prefs.paletteId) { AlexandrinaPalettes.byId(prefs.paletteId) }
            AlexandrinaTheme(palette = palette) {
                AlexandrinaRoot(viewModel = viewModel, activity = this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri: Uri = intent.data ?: return
            viewModel.importSharedPackageOrCard(uri)
        }
    }
}

@Composable
private fun AlexandrinaRoot(viewModel: MainViewModel, activity: MainActivity) {
    val palette = LocalAlexandrinaPalette.current
    val prefs by viewModel.preferences.collectAsState()
    val books by viewModel.books.collectAsState()
    val shelves by viewModel.shelves.collectAsState()
    val memberships by viewModel.memberships.collectAsState()
    val bookmarks by viewModel.bookmarks.collectAsState()
    val history by viewModel.history.collectAsState()
    val customFonts by viewModel.customFonts.collectAsState()
    val dedications by viewModel.dedications.collectAsState()
    val communityExchanges by viewModel.communityExchanges.collectAsState()
    val giftReveal by viewModel.giftRevealState.collectAsState()
    val scanState by viewModel.scanState.collectAsState()
    val playback by viewModel.playbackState.collectAsState()

    val detailBookId by viewModel.detailBookId.collectAsState()
    val detailChapters by viewModel.detailChapters.collectAsState()
    val isParsingDetail by viewModel.isParsingDetail.collectAsState()

    val readerBookId by viewModel.readerBookId.collectAsState()
    val activeBookChapters by viewModel.activeBookChapters.collectAsState()
    val activeBookParagraphs by viewModel.activeBookParagraphs.collectAsState()
    val readerChapterIdx by viewModel.readerChapterIndex.collectAsState()
    val readerSentenceIdx by viewModel.readerSentenceIndex.collectAsState()
    val isLoadingReader by viewModel.isLoadingReader.collectAsState()

    val allChapters by viewModel.allChaptersList.collectAsState()
    val textSearchHits by viewModel.textSearchHits.collectAsState()
    val isSearchingText by viewModel.isSearchingText.collectAsState()
    val uiMessage by viewModel.uiMessage.collectAsState()
    val pendingBackupPromptUri by viewModel.pendingBackupPromptUri.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) } // 0=Biblioteca, 1=Explorar, 2=Comunidad, 3=Ajustes
    var showHistoryOverlay by remember { mutableStateOf(false) }
    var openInitialAudioMode by remember { mutableStateOf(false) }
    var shareSheetRequest by remember { mutableStateOf<ShareSheetRequest?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.onFolderSelected(uri)
    }
    val filesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importIndividualFiles(uris)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCustomFont(uri)
    }
    val sharedPackagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importSharedPackageOrCard(uri)
    }
    val backupExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }
    val backupRestorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.restoreBackupFromUri(uri)
    }

    LaunchedEffect(uiMessage) {
        uiMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(playback.statusMessage) {
        playback.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            PlaybackStateHolder.clearMessage()
        }
    }

    val readerBook = books.firstOrNull { it.id == readerBookId }
    val detailBook = books.firstOrNull { it.id == detailBookId }

    val isThisBookInPlayback = readerBook != null && playback.currentBook?.id == readerBook.id
    val effectiveChapterIdx = if (isThisBookInPlayback && (playback.isPlaying || playback.isServiceActive)) {
        playback.currentChapterIndex
    } else readerChapterIdx
    val effectiveSentenceIdx = if (isThisBookInPlayback && (playback.isPlaying || playback.isServiceActive)) {
        playback.currentSentenceIndex
    } else readerSentenceIdx

    LaunchedEffect(readerBook?.id, effectiveChapterIdx) {
        if (readerBook != null && readerBook.format != "AUDIO") {
            viewModel.loadReaderChapterParagraphs(readerBook.id, effectiveChapterIdx)
        }
    }

    when {
        readerBook != null -> {
            val effectiveChapters = if (isThisBookInPlayback && playback.chapters.isNotEmpty()) playback.chapters else activeBookChapters
            val bookDedications = remember(dedications, readerBook.id) {
                dedications.filter { it.bookId == readerBook.id }.sortedBy { it.orderIndex }
            }
            BackHandler { viewModel.closeBookExperience() }
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = palette.background
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    BookExperienceScreen(
                        book = readerBook,
                        chapters = effectiveChapters,
                        paragraphs = activeBookParagraphs,
                        activeChapterIdx = effectiveChapterIdx,
                        activeSentenceIdx = effectiveSentenceIdx,
                        isLoadingReader = isLoadingReader,
                        bookmarks = bookmarks,
                        customFonts = customFonts,
                        dedications = bookDedications,
                        prefs = prefs,
                        playback = playback,
                        initialAudioMode = openInitialAudioMode,
                        onBack = { viewModel.closeBookExperience() },
                        onTogglePlay = {
                            if (isThisBookInPlayback && playback.isServiceActive) {
                                PlaybackCommandClient.togglePlay(activity)
                            } else {
                                PlaybackCommandClient.openBook(
                                    context = activity,
                                    bookId = readerBook.id,
                                    chapterIndex = effectiveChapterIdx,
                                    sentenceIndex = effectiveSentenceIdx,
                                    autoPlay = true
                                )
                            }
                        },
                        onSkipBack = { PlaybackCommandClient.skipBack(activity) },
                        onSkipForward = { PlaybackCommandClient.skipForward(activity) },
                        onPrevChapter = {
                            if (isThisBookInPlayback && playback.isPlaying) {
                                PlaybackCommandClient.prevChapter(activity)
                            } else {
                                val prev = (effectiveChapterIdx - 1).coerceAtLeast(0)
                                viewModel.moveReadingBookmarkQuietly(readerBook, prev, 0, effectiveChapters)
                            }
                        },
                        onNextChapter = {
                            if (isThisBookInPlayback && playback.isPlaying) {
                                PlaybackCommandClient.nextChapter(activity)
                            } else {
                                val next = (effectiveChapterIdx + 1).coerceAtMost((effectiveChapters.size - 1).coerceAtLeast(0))
                                viewModel.moveReadingBookmarkQuietly(readerBook, next, 0, effectiveChapters)
                            }
                        },
                        onSeekSentencePlaying = { chIdx, sIdx ->
                            if (isThisBookInPlayback && playback.isServiceActive) {
                                PlaybackCommandClient.seekSentence(activity, chIdx, sIdx, autoPlay = true)
                            } else {
                                PlaybackCommandClient.openBook(activity, readerBook.id, chIdx, sIdx, autoPlay = true)
                            }
                        },
                        onMoveBookmarkQuietly = { chIdx, sIdx ->
                            viewModel.moveReadingBookmarkQuietly(readerBook, chIdx, sIdx, effectiveChapters)
                        },
                        onSeekPercent = { pct -> PlaybackCommandClient.seekPercent(activity, pct) },
                        onSetSleepTimer = { mode, mins -> PlaybackCommandClient.setSleepTimer(activity, mode, mins) },
                        onPreviewVoice = { voiceName -> PlaybackCommandClient.previewVoice(activity, voiceName) },
                        onRefreshVoices = { PlaybackCommandClient.refreshVoices(activity) },
                        onSelectTtsEngine = { pkg -> PlaybackCommandClient.selectTtsEngine(activity, pkg) },
                        onCacheCurrentChapter = {
                            PlaybackCommandClient.cacheCurrentChapter(activity, readerBook.id, effectiveChapterIdx)
                        },
                        onRateBook = { r -> viewModel.rateBook(readerBook.id, r) },
                        onMarkRatingPromptShown = { viewModel.markRatingPromptShown(readerBook.id) },
                        onOpenShareBook = { shareSheetRequest = ShareSheetRequest(readerBook, dedicationOnly = false) },
                        onUpdatePrefs = { syncTts, transform -> viewModel.updatePreferences(syncTts, transform) },
                        onImportCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                        onSaveHighlightOrNote = { chIdx, chTitle, sIdx, posMs, quote, note, color, pIdx, start, end, type ->
                            viewModel.saveHighlightOrNote(
                                readerBook, chIdx, chTitle, sIdx, posMs, quote, note, color, pIdx, start, end, type
                            )
                        },
                        onUpdateBookmarkNote = { id, note, color -> viewModel.updateBookmarkNote(id, note, color) },
                        onDeleteBookmark = { viewModel.deleteBookmark(it) },
                        onLookupDictionary = { viewModel.lookupWordInDictionary(it) },
                        onExportBookmarksMd = { b, list -> viewModel.exportBookmarksMarkdown(b, list) }
                    )
                }
            }
        }
        detailBook != null -> {
            val bookDedications = remember(dedications, detailBook.id) {
                dedications.filter { it.bookId == detailBook.id }.sortedBy { it.orderIndex }
            }
            BackHandler { viewModel.closeBookDetail() }
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = palette.background
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    BookDetailScreen(
                        book = detailBook,
                        chapters = detailChapters,
                        shelves = shelves,
                        memberships = memberships,
                        dedications = bookDedications,
                        isParsing = isParsingDetail,
                        speechRate = prefs.speechRate,
                        onBack = { viewModel.closeBookDetail() },
                        onContinueReading = {
                            openInitialAudioMode = detailBook.format == "AUDIO"
                            viewModel.openBookExperience(detailBook.id, autoPlay = false)
                        },
                        onPlayAudio = {
                            openInitialAudioMode = true
                            viewModel.openBookExperience(detailBook.id, autoPlay = true)
                        },
                        onOpenChapter = { chIdx, sIdx, autoPlay ->
                            openInitialAudioMode = autoPlay || detailBook.format == "AUDIO"
                            viewModel.openBookExperience(detailBook.id, chIdx, sIdx, autoPlay = autoPlay)
                        },
                        onToggleBookInShelf = { shelfId, add -> viewModel.toggleBookInShelf(detailBook.id, shelfId, add) },
                        onCreateShelf = { viewModel.createShelf(it) },
                        onDeleteBook = { viewModel.deleteBook(detailBook) },
                        onUpdateMetadata = { t, a, d -> viewModel.updateBookMetadata(detailBook.id, t, a, d) },
                        onRateBook = { r -> viewModel.rateBook(detailBook.id, r) },
                        onOpenShareSheet = { dedOnly ->
                            shareSheetRequest = ShareSheetRequest(detailBook, dedicationOnly = dedOnly)
                        }
                    )
                }
            }
        }
        showHistoryOverlay -> {
            BackHandler { showHistoryOverlay = false }
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = palette.background
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    HistoryScreen(
                        books = books,
                        history = history,
                        onResumeEntry = { book, chIdx, sIdx ->
                            showHistoryOverlay = false
                            openInitialAudioMode = true
                            viewModel.openBookExperience(book.id, chIdx, sIdx, autoPlay = true)
                        },
                        onClearHistory = { viewModel.clearHistory() },
                        onBack = { showHistoryOverlay = false }
                    )
                }
            }
        }
        else -> {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = palette.background,
                bottomBar = {
                    Column {
                        if (playback.currentBook != null) {
                            MiniPlayerBar(
                                playback = playback,
                                skipSeconds = prefs.skipSeconds,
                                onOpen = {
                                    playback.currentBook?.id?.let { id ->
                                        openInitialAudioMode = true
                                        viewModel.openBookExperience(id, autoPlay = false)
                                    }
                                },
                                onTogglePlay = { PlaybackCommandClient.togglePlay(activity) },
                                onSkipBack = { PlaybackCommandClient.skipBack(activity) },
                                onSkipForward = { PlaybackCommandClient.skipForward(activity) }
                            )
                        }
                        NavigationBar(containerColor = palette.surface) {
                            val items = listOf(
                                Triple(0, "Biblioteca", Icons.AutoMirrored.Rounded.LibraryBooks),
                                Triple(1, "Explorar", Icons.Rounded.Search),
                                Triple(2, "Comunidad", Icons.Rounded.AutoAwesome),
                                Triple(3, "Ajustes", Icons.Rounded.Settings)
                            )
                            items.forEach { (idx, label, icon) ->
                                NavigationBarItem(
                                    selected = currentTab == idx,
                                    onClick = {
                                        currentTab = idx
                                        if (idx == 1) viewModel.refreshAllChaptersCache()
                                        if (idx == 3) PlaybackCommandClient.refreshVoices(activity)
                                    },
                                    icon = { Icon(icon, label) },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = palette.accent,
                                        selectedTextColor = palette.textPrimary,
                                        indicatorColor = palette.navIndicator,
                                        unselectedIconColor = palette.textSecondary,
                                        unselectedTextColor = palette.textSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    when (currentTab) {
                        0 -> LibraryScreen(
                            books = books,
                            shelves = shelves,
                            memberships = memberships,
                            prefs = prefs,
                            scanState = scanState,
                            currentPlayingBookId = playback.currentBook?.id,
                            isPlaying = playback.isPlaying,
                            onPickFolder = { folderPicker.launch(null) },
                            onRescanFolder = { viewModel.rescanCurrentFolder() },
                            onImportFiles = { filesPicker.launch(arrayOf("*/*")) },
                            onLoadSample = { viewModel.loadSampleBook() },
                            onOpenBook = { book, autoPlay ->
                                if (autoPlay) {
                                    openInitialAudioMode = true
                                    viewModel.openBookExperience(book.id, autoPlay = true)
                                } else {
                                    viewModel.openBookDetail(book.id)
                                }
                            },
                            onTogglePlayBook = { viewModel.toggleBookPlayback(it) },
                            onDeleteBook = { viewModel.deleteBook(it) },
                            onGridColumnsChange = { cols -> viewModel.updatePreferences(false) { it.copy(gridColumns = cols) } },
                            onCreateShelf = { viewModel.createShelf(it) },
                            onDeleteShelf = { viewModel.deleteShelf(it) },
                            onToggleBookInShelf = { bId, sId, add -> viewModel.toggleBookInShelf(bId, sId, add) },
                            onQuickBackup = { backupExportPicker.launch(viewModel.backupManager.defaultBackupFileName()) },
                            onOpenHistory = { showHistoryOverlay = true },
                            onShareDedicateBook = { bk ->
                                shareSheetRequest = ShareSheetRequest(bk, dedicationOnly = false)
                            }
                        )
                        1 -> SearchScreen(
                            books = books,
                            chapters = allChapters,
                            bookmarks = bookmarks,
                            textHits = textSearchHits,
                            isSearchingText = isSearchingText,
                            speechRate = prefs.speechRate,
                            onSearchTextQuery = { viewModel.runDeepTextSearch(it) },
                            onEnsureBookChaptersLoaded = { bookId -> viewModel.ensureBookParsedNow(bookId) },
                            onOpenBookDetail = { book -> viewModel.openBookDetail(book.id) },
                            onOpenChapter = { book, chIdx, sIdx, autoPlay ->
                                openInitialAudioMode = autoPlay || book.format == "AUDIO"
                                viewModel.openBookExperience(book.id, chIdx, sIdx, autoPlay = autoPlay)
                            }
                        )
                        2 -> CommunityScreen(
                            books = books,
                            exchanges = communityExchanges,
                            dedications = dedications,
                            prefs = prefs,
                            onUpdateReaderProfile = { alias, contact ->
                                viewModel.updatePreferences(false) {
                                    it.copy(readerAlias = alias, readerContact = contact)
                                }
                            },
                            onImportPackageOrCard = {
                                sharedPackagePicker.launch(arrayOf("*/*"))
                            },
                            onImportCardText = { viewModel.importCommunityCardFromText(it) },
                            onCreateExchange = { kind, title, author, format, rating, note, linkedId ->
                                viewModel.createCommunityExchange(kind, title, author, format, rating, note, linkedId)
                            },
                            onToggleFulfilled = { id, done -> viewModel.toggleExchangeFulfilled(id, done) },
                            onDeleteExchange = { id -> viewModel.deleteCommunityExchange(id) },
                            onOpenShareForBook = { bk, recipient ->
                                shareSheetRequest = ShareSheetRequest(bk, dedicationOnly = false, recipientPreset = recipient)
                            },
                            onOpenBookDetail = { id -> viewModel.openBookDetail(id) }
                        )
                        3 -> SettingsScreen(
                            prefs = prefs,
                            customFonts = customFonts,
                            voices = playback.availableVoices,
                            engines = playback.availableEngines,
                            activeEnginePackage = playback.activeEnginePackage,
                            onUpdatePrefs = { syncTts, transform -> viewModel.updatePreferences(syncTts, transform) },
                            onPickFolder = { folderPicker.launch(null) },
                            onRescanFolder = { viewModel.rescanCurrentFolder() },
                            onImportCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                            onDeleteCustomFont = { viewModel.deleteCustomFont(it) },
                            onPreviewVoice = { PlaybackCommandClient.previewVoice(activity, it) },
                            onSelectTtsEngine = { pkg -> PlaybackCommandClient.selectTtsEngine(activity, pkg) },
                            onExportBackupZip = { backupExportPicker.launch(viewModel.backupManager.defaultBackupFileName()) },
                            onShareBackupZip = { viewModel.shareBackupZip() },
                            onRestoreBackup = { backupRestorePicker.launch(arrayOf("application/zip", "application/json", "*/*")) }
                        )
                    }
                }
            }
        }
    }

    // Global Reusable Ex Libris Dedication & 3-Mode Sharing Sheet
    shareSheetRequest?.let { req ->
        val hlCount = remember(bookmarks, req.book.id) { bookmarks.count { it.bookId == req.book.id } }
        ShareDedicationSheet(
            book = req.book,
            defaultSenderAlias = prefs.readerAlias,
            initialRecipient = req.recipientPreset,
            highlightsCount = hlCount,
            dedicationOnlyMode = req.dedicationOnly,
            onDismiss = { shareSheetRequest = null },
            onSaveDedicationOnly = { sender, recipient, message, rating ->
                viewModel.saveLocalDedication(req.book.id, sender, recipient, message, rating)
            },
            onBuildBundle = { sender, recipient, message, rating, includeHl ->
                viewModel.buildShareBundle(req.book, sender, recipient, message, rating, includeHl)
            },
            onError = { msg -> viewModel.showMessage(msg) }
        )
    }

    // Editorial Ex Libris Gift Reveal Dialog upon importing a shared .alexbook package
    giftReveal?.let { gift ->
        val latest = gift.latestDedication
        AlertDialog(
            onDismissRequest = { viewModel.dismissGiftReveal() },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_alexandrina_seal),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color(0xFF9F1239)),
                        modifier = Modifier.size(54.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "EX LIBRIS · LIBRO RECIBIDO",
                        fontSize = 11.sp,
                        letterSpacing = 1.4.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF9F1239)
                    )
                }
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        gift.book.title,
                        fontFamily = FontRegistry.LiterataFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(gift.book.author, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    if (gift.book.rating > 0) {
                        TreeStageGraphic(stage = gift.book.rating, modifier = Modifier.size(34.dp))
                    }
                    if (latest != null) {
                        Text(
                            "De ${latest.senderAlias} para ${latest.recipientAlias}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF9F1239),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "«${latest.message}»",
                            fontFamily = FontRegistry.LiterataFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (gift.dedicationsCount > 1 || gift.importedHighlights > 0) {
                        Text(
                            buildString {
                                if (gift.dedicationsCount > 1) append("Cadena Ex Libris: ${gift.dedicationsCount} lectores")
                                if (gift.dedicationsCount > 1 && gift.importedHighlights > 0) append(" · ")
                                if (gift.importedHighlights > 0) append("${gift.importedHighlights} notas incluidas")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = gift.book.id
                    viewModel.dismissGiftReveal()
                    viewModel.openBookDetail(id)
                }) { Text("Abrir libro") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissGiftReveal() }) { Text("Guardar en biblioteca") }
            }
        )
    }

    pendingBackupPromptUri?.let { treeUri ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissBackupPrompt() },
            title = { Text("Respaldo encontrado") },
            text = { Text("Se encontró un archivo alexandrina_respaldo.json en tu carpeta. ¿Quieres restaurar tu progreso, estanterías, marcadores e historial?") },
            confirmButton = {
                TextButton(onClick = { viewModel.restoreFolderBackupNow(treeUri) }) { Text("Restaurar") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissBackupPrompt() }) { Text("Ahora no") }
            }
        )
    }
}
