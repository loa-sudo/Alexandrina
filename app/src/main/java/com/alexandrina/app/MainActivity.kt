package com.alexandrina.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.alexandrina.app.service.PlaybackCommandClient
import com.alexandrina.app.service.PlaybackStateHolder
import com.alexandrina.app.ui.MainViewModel
import com.alexandrina.app.ui.components.MiniPlayerBar
import com.alexandrina.app.ui.screens.BookExperienceScreen
import com.alexandrina.app.ui.screens.HistoryScreen
import com.alexandrina.app.ui.screens.LibraryScreen
import com.alexandrina.app.ui.screens.SearchScreen
import com.alexandrina.app.ui.screens.SettingsScreen
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.AlexandrinaTheme
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette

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

        setContent {
            val prefs by viewModel.preferences.collectAsState()
            val palette = remember(prefs.paletteId) { AlexandrinaPalettes.byId(prefs.paletteId) }
            AlexandrinaTheme(palette = palette) {
                AlexandrinaRoot(viewModel = viewModel, activity = this)
            }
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
    val scanState by viewModel.scanState.collectAsState()
    val playback by viewModel.playbackState.collectAsState()
    val activeBookId by viewModel.activeBookId.collectAsState()
    val activeBookChapters by viewModel.activeBookChapters.collectAsState()
    val allChapters by viewModel.allChaptersList.collectAsState()
    val textSearchHits by viewModel.textSearchHits.collectAsState()
    val isSearchingText by viewModel.isSearchingText.collectAsState()
    val uiMessage by viewModel.uiMessage.collectAsState()
    val pendingBackupPromptUri by viewModel.pendingBackupPromptUri.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) }
    var openInitialAudioMode by remember { mutableStateOf(false) }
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

    val activeBook = books.firstOrNull { it.id == activeBookId }

    if (activeBook != null) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = palette.background
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                BookExperienceScreen(
                    book = activeBook,
                    chapters = if (playback.currentBook?.id == activeBook.id && playback.chapters.isNotEmpty()) playback.chapters else activeBookChapters,
                    bookmarks = bookmarks,
                    customFonts = customFonts,
                    prefs = prefs,
                    playback = playback,
                    initialAudioMode = openInitialAudioMode,
                    onBack = { viewModel.closeBookExperience() },
                    onTogglePlay = { PlaybackCommandClient.togglePlay(activity) },
                    onSkipBack = { PlaybackCommandClient.skipBack(activity) },
                    onSkipForward = { PlaybackCommandClient.skipForward(activity) },
                    onPrevChapter = { PlaybackCommandClient.prevChapter(activity) },
                    onNextChapter = { PlaybackCommandClient.nextChapter(activity) },
                    onSeekSentence = { chIdx, sIdx ->
                        PlaybackCommandClient.seekSentence(activity, chIdx, sIdx, autoPlay = true)
                    },
                    onSeekPercent = { pct -> PlaybackCommandClient.seekPercent(activity, pct) },
                    onSetSleepTimer = { mode, mins -> PlaybackCommandClient.setSleepTimer(activity, mode, mins) },
                    onPreviewVoice = { voiceName -> PlaybackCommandClient.previewVoice(activity, voiceName) },
                    onUpdatePrefs = { viewModel.updatePreferences(it) },
                    onImportCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                    onSaveBookmark = { chIdx, chTitle, sIdx, posMs, quote, note, color ->
                        viewModel.saveBookmark(activeBook, chIdx, chTitle, sIdx, posMs, quote, note, color)
                    },
                    onDeleteBookmark = { viewModel.deleteBookmark(it) },
                    onExportBookmarksMd = { b, list -> viewModel.exportBookmarksMarkdown(b, list) }
                )
            }
        }
    } else {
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
                            Triple(0, "Biblioteca", Icons.Rounded.LibraryBooks),
                            Triple(1, "Buscar", Icons.Rounded.Search),
                            Triple(2, "Historial", Icons.Rounded.History),
                            Triple(3, "Ajustes", Icons.Rounded.Settings)
                        )
                        items.forEach { (idx, label, icon) ->
                            NavigationBarItem(
                                selected = currentTab == idx,
                                onClick = {
                                    currentTab = idx
                                    if (idx == 1) viewModel.refreshAllChaptersCache()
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
                            openInitialAudioMode = autoPlay || book.format == "AUDIO"
                            viewModel.openBookExperience(book.id, autoPlay = autoPlay)
                        },
                        onTogglePlayBook = { viewModel.toggleBookPlayback(it) },
                        onDeleteBook = { viewModel.deleteBook(it) },
                        onGridColumnsChange = { cols -> viewModel.updatePreferences { it.copy(gridColumns = cols) } },
                        onCreateShelf = { viewModel.createShelf(it) },
                        onDeleteShelf = { viewModel.deleteShelf(it) },
                        onToggleBookInShelf = { bId, sId, add -> viewModel.toggleBookInShelf(bId, sId, add) },
                        onQuickBackup = { backupExportPicker.launch(viewModel.backupManager.defaultBackupFileName()) }
                    )
                    1 -> SearchScreen(
                        books = books,
                        chapters = allChapters,
                        bookmarks = bookmarks,
                        textHits = textSearchHits,
                        isSearchingText = isSearchingText,
                        speechRate = prefs.speechRate,
                        onSearchTextQuery = { viewModel.runDeepTextSearch(it) },
                        onOpenBook = { book, chIdx, sIdx, autoPlay ->
                            openInitialAudioMode = autoPlay || book.format == "AUDIO"
                            viewModel.openBookExperience(book.id, chIdx, sIdx, autoPlay = autoPlay)
                        }
                    )
                    2 -> HistoryScreen(
                        books = books,
                        history = history,
                        onResumeEntry = { book, chIdx, sIdx ->
                            openInitialAudioMode = true
                            viewModel.openBookExperience(book.id, chIdx, sIdx, autoPlay = true)
                        },
                        onClearHistory = { viewModel.clearHistory() }
                    )
                    3 -> SettingsScreen(
                        prefs = prefs,
                        customFonts = customFonts,
                        voices = playback.availableVoices,
                        onUpdatePrefs = { viewModel.updatePreferences(it) },
                        onPickFolder = { folderPicker.launch(null) },
                        onRescanFolder = { viewModel.rescanCurrentFolder() },
                        onImportCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                        onDeleteCustomFont = { viewModel.deleteCustomFont(it) },
                        onPreviewVoice = { PlaybackCommandClient.previewVoice(activity, it) },
                        onExportBackupZip = { backupExportPicker.launch(viewModel.backupManager.defaultBackupFileName()) },
                        onShareBackupZip = { viewModel.shareBackupZip() },
                        onRestoreBackup = { backupRestorePicker.launch(arrayOf("application/zip", "application/json", "*/*")) }
                    )
                }
            }
        }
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
