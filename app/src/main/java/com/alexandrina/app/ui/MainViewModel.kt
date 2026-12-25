package com.alexandrina.app.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.data.ChapterTextStore
import com.alexandrina.app.data.FolderScanner
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookDedicationEntity
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookShelfCrossRef
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.data.db.ChapterSummaryRow
import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.db.ListeningHistoryEntity
import com.alexandrina.app.data.db.ShelfEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.data.prefs.AppPreferencesRepository
import com.alexandrina.app.parsers.BookImportEngine
import com.alexandrina.app.parsers.SampleBookGenerator
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.service.ChapterAudioCache
import com.alexandrina.app.service.PlaybackCommandClient
import com.alexandrina.app.service.PlaybackStateHolder
import com.alexandrina.app.sharing.BookShareManager
import com.alexandrina.app.sharing.SharedBookBundle
import com.alexandrina.app.sharing.SharedImportResult
import com.alexandrina.app.ui.theme.FontRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs

data class ScanProgressState(
    val isScanning: Boolean = false,
    val current: Int = 0,
    val total: Int = 0,
    val label: String = ""
)

data class TextSearchHit(
    val book: BookEntity,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val snippet: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    val db = AlexandrinaDatabase.getInstance(app)
    val prefsRepo = AppPreferencesRepository(app)
    val scanner = FolderScanner(app, db)
    val backupManager = BackupManager(app, db, prefsRepo)

    private val scanMutex = Mutex()
    private val parseMutex = Mutex()
    private var hasAutoScannedThisSession = false
    private var indexingJob: Job? = null
    private var activeChaptersJob: Job? = null
    private var detailChaptersJob: Job? = null
    private var activeParagraphsJob: Job? = null
    private var deepSearchJob: Job? = null

    val preferences: StateFlow<AppPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppPreferences())

    val books: StateFlow<List<BookEntity>> = db.bookDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shelves: StateFlow<List<ShelfEntity>> = db.shelfDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memberships: StateFlow<List<BookShelfCrossRef>> = db.shelfDao().observeAllMemberships()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = db.bookmarkDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val history: StateFlow<List<ListeningHistoryEntity>> = db.historyDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customFonts: StateFlow<List<CustomFontEntity>> = db.customFontDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dedications: StateFlow<List<BookDedicationEntity>> = db.dedicationDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val communityExchanges: StateFlow<List<CommunityExchangeEntity>> = db.communityExchangeDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _giftRevealState = MutableStateFlow<SharedImportResult.BookImported?>(null)
    val giftRevealState: StateFlow<SharedImportResult.BookImported?> = _giftRevealState.asStateFlow()

    val playbackState = PlaybackStateHolder.state

    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    private val _pendingBackupPromptUri = MutableStateFlow<Uri?>(null)
    val pendingBackupPromptUri: StateFlow<Uri?> = _pendingBackupPromptUri.asStateFlow()

    // Book Detail screen state (cover, synopsis, Move/Delete, chapters)
    private val _detailBookId = MutableStateFlow<String?>(null)
    val detailBookId: StateFlow<String?> = _detailBookId.asStateFlow()

    private val _detailChapters = MutableStateFlow<List<ChapterSummaryRow>>(emptyList())
    val detailChapters: StateFlow<List<ChapterSummaryRow>> = _detailChapters.asStateFlow()

    private val _isParsingDetail = MutableStateFlow(false)
    val isParsingDetail: StateFlow<Boolean> = _isParsingDetail.asStateFlow()

    // Reader / Player experience state
    private val _readerBookId = MutableStateFlow<String?>(null)
    val readerBookId: StateFlow<String?> = _readerBookId.asStateFlow()

    private val _activeBookChapters = MutableStateFlow<List<ChapterEntity>>(emptyList())
    val activeBookChapters: StateFlow<List<ChapterEntity>> = _activeBookChapters.asStateFlow()

    private val _activeBookParagraphs = MutableStateFlow<List<String>>(emptyList())
    val activeBookParagraphs: StateFlow<List<String>> = _activeBookParagraphs.asStateFlow()

    private val _readerChapterIndex = MutableStateFlow(0)
    val readerChapterIndex: StateFlow<Int> = _readerChapterIndex.asStateFlow()

    private val _readerSentenceIndex = MutableStateFlow(0)
    val readerSentenceIndex: StateFlow<Int> = _readerSentenceIndex.asStateFlow()

    private val _isLoadingReader = MutableStateFlow(false)
    val isLoadingReader: StateFlow<Boolean> = _isLoadingReader.asStateFlow()

    private val _textSearchHits = MutableStateFlow<List<TextSearchHit>>(emptyList())
    val textSearchHits: StateFlow<List<TextSearchHit>> = _textSearchHits.asStateFlow()

    private val _isSearchingText = MutableStateFlow(false)
    val isSearchingText: StateFlow<Boolean> = _isSearchingText.asStateFlow()

    private val _allChaptersCache = MutableStateFlow<List<ChapterSummaryRow>>(emptyList())
    val allChaptersList: StateFlow<List<ChapterSummaryRow>> = _allChaptersCache.asStateFlow()

    init {
        viewModelScope.launch {
            ensureDefaultShelf()
            refreshAllChaptersCache()
            val prefs = prefsRepo.current()
            if (!hasAutoScannedThisSession && prefs.autoScanOnLaunch && !prefs.libraryFolderUri.isNullOrBlank()) {
                hasAutoScannedThisSession = true
                val uri = Uri.parse(prefs.libraryFolderUri)
                runCatching { scanFolderUri(uri, silentIfEmpty = true) }
            }
            startBackgroundChapterIndexing()
        }
    }

    private suspend fun ensureDefaultShelf() = withContext(Dispatchers.IO) {
        if (db.shelfDao().getAll().isEmpty()) {
            db.shelfDao().upsert(ShelfEntity(id = "shelf_favorites", name = "Favoritos", sortOrder = 0))
        }
    }

    fun showMessage(msg: String) {
        _uiMessage.value = msg
    }

    fun consumeMessage() {
        _uiMessage.value = null
    }

    fun dismissBackupPrompt() {
        _pendingBackupPromptUri.value = null
    }

    fun updatePreferences(syncTts: Boolean = true, transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            prefsRepo.update(transform)
            if (syncTts) {
                PlaybackCommandClient.applyTtsConfig(app)
            }
        }
    }

    fun onFolderSelected(treeUri: Uri) {
        viewModelScope.launch {
            scanner.takePersistablePermission(treeUri)
            val name = scanner.getFolderDisplayName(treeUri)
            prefsRepo.update {
                it.copy(libraryFolderUri = treeUri.toString(), libraryFolderName = name)
            }
            scanFolderUri(treeUri, silentIfEmpty = false)
            startBackgroundChapterIndexing()
        }
    }

    fun rescanCurrentFolder() {
        val uriStr = preferences.value.libraryFolderUri
        if (uriStr.isNullOrBlank()) {
            showMessage("Primero selecciona la carpeta donde guardas tus libros.")
            return
        }
        viewModelScope.launch {
            scanFolderUri(Uri.parse(uriStr), silentIfEmpty = false)
            startBackgroundChapterIndexing()
        }
    }

    private suspend fun scanFolderUri(treeUri: Uri, silentIfEmpty: Boolean) {
        if (!scanMutex.tryLock()) return
        try {
            _scanState.value = ScanProgressState(isScanning = true, label = "Explorando carpeta…")
            val result = scanner.scanFolder(treeUri) { cur, total, fileName ->
                _scanState.value = ScanProgressState(
                    isScanning = true,
                    current = cur,
                    total = total,
                    label = fileName
                )
            }
            val reconnected = backupManager.reconcilePendingProgressAfterScan()
            if (result.hasBackupFile && db.bookDao().getAll().all { it.progressPercent == 0f }) {
                _pendingBackupPromptUri.value = treeUri
            }
            refreshAllChaptersCache()
            if (!silentIfEmpty || result.newlyAdded > 0) {
                val base = "Encontrados ${result.totalFound} libros (${result.newlyAdded} nuevos)."
                val extra = if (reconnected > 0) " Progreso restaurado en $reconnected." else ""
                showMessage(base + extra)
            }
        } catch (e: Exception) {
            showMessage("No se pudo leer la carpeta: ${e.message ?: "error desconocido"}")
        } finally {
            _scanState.value = ScanProgressState(isScanning = false)
            scanMutex.unlock()
        }
    }

    /**
     * Gentle low-priority background indexer so Search shows chapters across ALL books
     * without making the UI sluggish or burning battery.
     */
    private fun startBackgroundChapterIndexing() {
        if (indexingJob?.isActive == true) return
        indexingJob = viewModelScope.launch(Dispatchers.IO) {
            delay(1_200L) // Wait until initial UI frame settles
            val pending = db.bookDao().getAll().filter { !it.isParsed && !it.isMissingFile && !it.isSample }
            var changedAny = false
            for (book in pending) {
                delay(180L)
                val parsedOk = runCatching {
                    val result = ensureBookParsedNow(book.id)
                    result.isNotEmpty()
                }.getOrDefault(false)
                if (parsedOk) {
                    changedAny = true
                    _allChaptersCache.value = db.chapterDao().getAllSummaries()
                }
            }
            if (changedAny) {
                _allChaptersCache.value = db.chapterDao().getAllSummaries()
            }
        }
    }

    suspend fun ensureBookParsedNow(bookId: String): List<ChapterSummaryRow> = withContext(Dispatchers.IO) {
        parseMutex.withLock {
            val existingSummaries = db.chapterDao().getSummariesForBook(bookId)
            val book = db.bookDao().getById(bookId) ?: return@withLock emptyList()
            if (book.isParsed && existingSummaries.isNotEmpty()) {
                return@withLock existingSummaries
            }
            val parsedResult = runCatching {
                val (updated, chs) = BookImportEngine.parseFullBook(app, book)
                db.bookDao().upsert(updated)
                db.chapterDao().deleteForBook(updated.id)
                db.chapterDao().upsertAll(chs)
                db.chapterDao().getSummariesForBook(updated.id)
            }
            val summaries = parsedResult.getOrDefault(existingSummaries)
            if (summaries.isNotEmpty()) {
                _allChaptersCache.value = db.chapterDao().getAllSummaries()
            }
            summaries
        }
    }

    fun importIndividualFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _scanState.value = ScanProgressState(isScanning = true, total = uris.size, label = "Importando archivos…")
            var imported = 0
            withContext(Dispatchers.IO) {
                uris.forEachIndexed { idx, uri ->
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    val doc = DocumentFile.fromSingleUri(app, uri)
                    val fileName = doc?.name ?: "libro_${System.currentTimeMillis()}"
                    val size = doc?.length() ?: 0L
                    val format = BookImportEngine.detectFormat(fileName) ?: return@forEachIndexed
                    val id = BookImportEngine.deterministicBookId(fileName, size)
                    _scanState.value = ScanProgressState(true, idx + 1, uris.size, fileName)

                    val placeholder = BookEntity(
                        id = id,
                        sourceUri = uri.toString(),
                        fileName = fileName,
                        relativePath = fileName,
                        fileSize = size,
                        title = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim(),
                        author = "Documento local",
                        format = format,
                        coverSeed = abs(fileName.hashCode()) % 6,
                        isParsed = false,
                        addedAt = System.currentTimeMillis()
                    )
                    runCatching {
                        val (parsed, chs) = BookImportEngine.parseFullBook(app, placeholder)
                        db.bookDao().upsert(parsed)
                        db.chapterDao().deleteForBook(parsed.id)
                        db.chapterDao().upsertAll(chs)
                        imported++
                    }
                }
            }
            refreshAllChaptersCache()
            _scanState.value = ScanProgressState(isScanning = false)
            showMessage(if (imported == 1) "Libro importado." else "$imported libros importados.")
        }
    }

    fun loadSampleBook() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val (book, chapters) = SampleBookGenerator.createSample(app)
                db.bookDao().upsert(book)
                db.chapterDao().deleteForBook(book.id)
                db.chapterDao().upsertAll(chapters)
            }
            refreshAllChaptersCache()
            showMessage("Relato de muestra añadido.")
        }
    }

    fun openBookDetail(bookId: String) {
        _detailBookId.value = bookId
        detailChaptersJob?.cancel()
        detailChaptersJob = viewModelScope.launch {
            _isParsingDetail.value = false
            val initial = withContext(Dispatchers.IO) { db.chapterDao().getSummariesForBook(bookId) }
            _detailChapters.value = initial

            val book = withContext(Dispatchers.IO) { db.bookDao().getById(bookId) }
            if (book != null && (!book.isParsed || initial.isEmpty())) {
                _isParsingDetail.value = true
                val parsed = ensureBookParsedNow(bookId)
                if (_detailBookId.value == bookId) {
                    _detailChapters.value = parsed
                }
                _isParsingDetail.value = false
            }

            db.chapterDao().observeSummariesForBook(bookId).collect { list ->
                if (_detailBookId.value == bookId) {
                    _detailChapters.value = list
                }
            }
        }
    }

    fun closeBookDetail() {
        detailChaptersJob?.cancel()
        _detailBookId.value = null
        _detailChapters.value = emptyList()
        _isParsingDetail.value = false
    }

    fun openBookExperience(
        bookId: String,
        chapterIndex: Int? = null,
        sentenceIndex: Int? = null,
        autoPlay: Boolean = false
    ) {
        _readerBookId.value = bookId
        activeChaptersJob?.cancel()
        activeParagraphsJob?.cancel()
        _isLoadingReader.value = true

        if (autoPlay) {
            PlaybackCommandClient.openBook(
                context = app,
                bookId = bookId,
                chapterIndex = chapterIndex,
                sentenceIndex = sentenceIndex,
                autoPlay = true
            )
        }

        activeChaptersJob = viewModelScope.launch {
            val book = withContext(Dispatchers.IO) { db.bookDao().getById(bookId) }
            var summaries = withContext(Dispatchers.IO) { db.chapterDao().getSummariesForBook(bookId) }
            if (book != null && (!book.isParsed || summaries.isEmpty())) {
                summaries = ensureBookParsedNow(bookId)
            }
            if (_readerBookId.value != bookId) return@launch

            val entities = summaries.map { it.toChapterEntity() }
            _activeBookChapters.value = entities

            val targetCh = (chapterIndex ?: book?.currentChapterIndex ?: 0)
                .coerceIn(0, (entities.size - 1).coerceAtLeast(0))
            val targetSent = (sentenceIndex ?: if (chapterIndex != null) 0 else book?.currentSentenceIndex ?: 0)
                .coerceAtLeast(0)

            _readerChapterIndex.value = targetCh
            _readerSentenceIndex.value = targetSent

            if (book?.format != "AUDIO") {
                loadReaderChapterParagraphs(bookId, targetCh)
            } else {
                _activeBookParagraphs.value = emptyList()
            }
            _isLoadingReader.value = false

            db.chapterDao().observeSummariesForBook(bookId).collect { list ->
                if (_readerBookId.value == bookId) {
                    _activeBookChapters.value = list.map { it.toChapterEntity() }
                }
            }
        }
    }

    fun loadReaderChapterParagraphs(bookId: String, chapterIndex: Int) {
        activeParagraphsJob?.cancel()
        activeParagraphsJob = viewModelScope.launch {
            val paras = ChapterTextStore.readChapterParagraphs(app, db, bookId, chapterIndex)
            if (_readerBookId.value == bookId && _readerChapterIndex.value == chapterIndex) {
                _activeBookParagraphs.value = paras
            } else if (_readerBookId.value == bookId) {
                _activeBookParagraphs.value = paras
            }
        }
    }

    fun closeBookExperience() {
        activeChaptersJob?.cancel()
        activeParagraphsJob?.cancel()
        _readerBookId.value = null
        _activeBookParagraphs.value = emptyList()
        _isLoadingReader.value = false
    }

    /**
     * Moves the reading position / bookmark silently WITHOUT starting or resuming audio playback.
     */
    fun moveReadingBookmarkQuietly(
        book: BookEntity,
        chapterIndex: Int,
        sentenceIndex: Int,
        chapters: List<ChapterEntity>
    ) {
        val clampedCh = chapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val clampedSent = sentenceIndex.coerceAtLeast(0)
        val chChanged = clampedCh != _readerChapterIndex.value

        _readerChapterIndex.value = clampedCh
        _readerSentenceIndex.value = clampedSent
        if (chChanged && book.format != "AUDIO") {
            loadReaderChapterParagraphs(book.id, clampedCh)
        }

        viewModelScope.launch(Dispatchers.IO) {
            val pct = SentenceSegmenter.computeBookProgressPercent(
                chapterWordCounts = chapters.map { it.wordCount },
                chapterSentenceCounts = chapters.map { it.sentenceCount },
                currentChapterIndex = clampedCh,
                currentSentenceIndex = clampedSent,
                audioDurationMs = book.audioDurationMs,
                audioPositionMs = book.currentAudioPositionMs
            )
            val now = System.currentTimeMillis()
            db.bookDao().updateProgress(
                bookId = book.id,
                chapterIndex = clampedCh,
                sentenceIndex = clampedSent,
                audioPositionMs = book.currentAudioPositionMs,
                progressPercent = pct,
                extraSec = 0L,
                lastOpenedAt = now
            )
            chapters.getOrNull(clampedCh)?.let { ch ->
                val chProg = (clampedSent.toFloat() / ch.sentenceCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                db.chapterDao().updateChapterProgress(
                    bookId = book.id,
                    chapterIndex = clampedCh,
                    sentenceIndex = clampedSent,
                    progress = chProg,
                    completed = chProg >= 0.985f
                )
            }
        }

        // Only update the playback service cursor if it's already active for this book — NEVER autoPlay!
        val pb = playbackState.value
        if (pb.currentBook?.id == book.id && pb.isServiceActive) {
            PlaybackCommandClient.seekSentence(app, clampedCh, clampedSent, autoPlay = false)
        }
    }

    fun toggleBookPlayback(book: BookEntity) {
        val current = playbackState.value.currentBook
        if (current?.id == book.id && playbackState.value.isServiceActive) {
            PlaybackCommandClient.togglePlay(app)
        } else {
            PlaybackCommandClient.openBook(app, book.id, autoPlay = true)
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            if (playbackState.value.currentBook?.id == book.id) {
                PlaybackCommandClient.stop(app)
            }
            if (_readerBookId.value == book.id) closeBookExperience()
            if (_detailBookId.value == book.id) closeBookDetail()
            withContext(Dispatchers.IO) {
                book.coverPath?.let { runCatching { File(it).delete() } }
                ChapterTextStore.deleteBookChapters(app, book.id)
                ChapterAudioCache.clearBookCache(app, book.id)
                db.bookDao().deleteById(book.id)
            }
            refreshAllChaptersCache()
            showMessage("Libro quitado de la biblioteca.")
        }
    }

    fun updateBookMetadata(bookId: String, title: String, author: String, description: String) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val cleanAuthor = author.trim().ifEmpty { "Autor desconocido" }
        val cleanDesc = description.trim()
        viewModelScope.launch(Dispatchers.IO) {
            db.bookDao().updateMetadata(bookId, cleanTitle, cleanAuthor, cleanDesc)
        }
        showMessage("Información del libro actualizada.")
    }

    fun createShelf(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val order = (shelves.value.maxOfOrNull { it.sortOrder } ?: 0) + 1
            db.shelfDao().upsert(ShelfEntity("shelf_${UUID.randomUUID()}", trimmed, order))
        }
    }

    fun deleteShelf(shelf: ShelfEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            db.shelfDao().deleteById(shelf.id)
        }
    }

    fun toggleBookInShelf(bookId: String, shelfId: String, add: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (add) db.shelfDao().addBookToShelf(BookShelfCrossRef(bookId, shelfId))
            else db.shelfDao().removeBookFromShelf(bookId, shelfId)
        }
    }

    fun saveHighlightOrNote(
        book: BookEntity,
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        audioPositionMs: Long,
        quote: String,
        note: String,
        colorTag: String,
        paragraphIndex: Int = -1,
        startOffset: Int = -1,
        endOffset: Int = -1,
        entryType: String = "BOOKMARK"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            db.bookmarkDao().upsert(
                BookmarkEntity(
                    id = "bm_${UUID.randomUUID()}",
                    bookId = book.id,
                    bookTitle = book.title,
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    sentenceIndex = sentenceIndex,
                    audioPositionMs = audioPositionMs,
                    quote = quote.trim(),
                    note = note.trim(),
                    colorTag = colorTag,
                    progressPercent = book.progressPercent,
                    createdAt = System.currentTimeMillis(),
                    paragraphIndex = paragraphIndex,
                    startOffset = startOffset,
                    endOffset = endOffset,
                    entryType = entryType
                )
            )
            backupManager.autoBackupToFolderIfEnabled()
        }
        val msg = when (entryType) {
            "WORD" -> "Palabra guardada en tu vocabulario."
            "HIGHLIGHT" -> "Frase remarcada y guardada."
            else -> "Marcador guardado."
        }
        showMessage(msg)
    }

    fun updateBookmarkNote(id: String, newNote: String, newColorTag: String) {
        val existing = bookmarks.value.firstOrNull { it.id == id } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            db.bookmarkDao().upsert(
                existing.copy(note = newNote.trim(), colorTag = newColorTag)
            )
            backupManager.autoBackupToFolderIfEnabled()
        }
        showMessage("Nota actualizada.")
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.bookmarkDao().deleteById(id)
        }
    }

    fun lookupWordInDictionary(rawWord: String) {
        val cleaned = rawWord.trim()
            .trim { !it.isLetterOrDigit() }
            .replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) {
            showMessage("Selecciona una palabra válida para buscar.")
            return
        }

        // First try any installed offline/system dictionary supporting ACTION_PROCESS_TEXT
        val processTextIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, cleaned)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val handlers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.packageManager.queryIntentActivities(
                    processTextIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                app.packageManager.queryIntentActivities(processTextIntent, 0)
            }
        }.getOrDefault(emptyList())

        if (handlers.isNotEmpty()) {
            val chooser = Intent.createChooser(processTextIntent, "Buscar «$cleaned» en diccionario")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching { app.startActivity(chooser) }.isSuccess
            if (launched) return
        }

        // Fallback: open Real Academia Española (DLE) entry
        val url = "https://dle.rae.es/${Uri.encode(cleaned.lowercase())}"
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            app.startActivity(webIntent)
        }.onFailure {
            showMessage("No hay un diccionario ni navegador disponible en este dispositivo.")
        }
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            db.historyDao().clearAll()
        }
        showMessage("Historial limpiado.")
    }

    fun exportBookmarksMarkdown(book: BookEntity, list: List<BookmarkEntity>) {
        viewModelScope.launch {
            val md = buildString {
                appendLine("# ${book.title}")
                appendLine("*${book.author}*")
                appendLine()
                list.forEach { bm ->
                    val prefix = when (bm.entryType) {
                        "WORD" -> "[Vocabulario] "
                        "HIGHLIGHT" -> "[Remarcado] "
                        else -> ""
                    }
                    appendLine("## ${prefix}${bm.chapterTitle} (${SentenceSegmenter.formatPercent(bm.progressPercent)})")
                    appendLine("> ${bm.quote}")
                    if (bm.note.isNotBlank()) appendLine("\n**Nota:** ${bm.note}")
                    appendLine()
                }
            }
            val file = withContext(Dispatchers.IO) {
                val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                File(dir, "${book.title.replace(Regex("[^\\w\\s-]"), "").trim().ifEmpty { "notas" }}.md").also {
                    it.writeText(md, Charsets.UTF_8)
                }
            }
            shareFile(file, "text/markdown", "Exportar notas de ${book.title}")
        }
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val doc = DocumentFile.fromSingleUri(app, uri)
                    val origName = doc?.name ?: "fuente.ttf"
                    val lower = origName.lowercase()
                    if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) {
                        throw IllegalArgumentException("Solo se admiten archivos .ttf o .otf")
                    }
                    val id = UUID.randomUUID().toString().take(8)
                    val ext = if (lower.endsWith(".otf")) "otf" else "ttf"
                    val safeName = origName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    val dir = File(app.filesDir, "custom_fonts").apply { mkdirs() }
                    val dest = File(dir, "${id}_${safeName}.$ext")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output -> input.copyTo(output) }
                    } ?: throw IllegalArgumentException("No se pudo leer el archivo de fuente")

                    val display = origName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
                    val entity = CustomFontEntity(id, display, dest.absolutePath)
                    db.customFontDao().upsert(entity)
                    FontRegistry.clearCustomCache(id)
                    entity
                }
            }
            result.onSuccess { font ->
                prefsRepo.update { it.copy(readerFontId = "custom:${font.id}") }
                showMessage("Fuente «${font.displayName}» instalada y aplicada.")
            }.onFailure { err ->
                showMessage(err.message ?: "No se pudo importar la fuente.")
            }
        }
    }

    fun deleteCustomFont(font: CustomFontEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(font.filePath).delete() }
            db.customFontDao().deleteById(font.id)
            FontRegistry.clearCustomCache(font.id)
            if (preferences.value.readerFontId == "custom:${font.id}") {
                prefsRepo.update { it.copy(readerFontId = FontRegistry.DEFAULT_READER_FONT_ID) }
            }
        }
    }

    fun exportBackupToUri(destUri: Uri) {
        viewModelScope.launch {
            runCatching { backupManager.exportZipToUri(destUri) }
                .onSuccess { showMessage("Respaldo ZIP guardado correctamente.") }
                .onFailure { showMessage("Error al guardar respaldo: ${it.message}") }
        }
    }

    fun shareBackupZip() {
        viewModelScope.launch {
            runCatching { backupManager.exportZipToCacheFile() }
                .onSuccess { file -> shareFile(file, "application/zip", "Compartir respaldo Alexandrina") }
                .onFailure { showMessage("Error al generar respaldo: ${it.message}") }
        }
    }

    fun restoreBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching { backupManager.restoreFromUri(uri) }
                .onSuccess { s ->
                    showMessage(
                        "Respaldo restaurado: ${s.matchedBooks} libros actualizados, ${s.restoredBookmarks} notas, ${s.restoredHistory} sesiones."
                    )
                }
                .onFailure { showMessage("No se pudo restaurar: ${it.message}") }
        }
    }

    fun restoreFolderBackupNow(treeUri: Uri) {
        _pendingBackupPromptUri.value = null
        viewModelScope.launch {
            runCatching { backupManager.restoreFromFolderBackup(treeUri) }
                .onSuccess { s ->
                    if (s != null) {
                        showMessage("Progreso previo restaurado (${s.matchedBooks} libros).")
                    }
                }
                .onFailure { showMessage("No se pudo restaurar respaldo de la carpeta.") }
        }
    }

    fun refreshAllChaptersCache() {
        viewModelScope.launch(Dispatchers.IO) {
            _allChaptersCache.value = db.chapterDao().getAllSummaries()
        }
    }

    fun runDeepTextSearch(query: String) {
        deepSearchJob?.cancel()
        val q = query.trim().lowercase()
        if (q.length < 3) {
            _textSearchHits.value = emptyList()
            _isSearchingText.value = false
            return
        }
        deepSearchJob = viewModelScope.launch {
            _isSearchingText.value = true
            val hits = withContext(Dispatchers.IO) {
                val bookMap = db.bookDao().getAll().associateBy { it.id }
                val allCh = db.chapterDao().getAllSummaries()
                val found = mutableListOf<TextSearchHit>()
                for (ch in allCh) {
                    val book = bookMap[ch.bookId] ?: continue
                    val paras = ChapterTextStore.readChapterParagraphs(app, db, ch.bookId, ch.chapterIndex)
                    if (paras.isEmpty()) continue
                    val spans = SentenceSegmenter.buildChapterSpans(paras)
                    for (span in spans) {
                        if (span.text.lowercase().contains(q)) {
                            found.add(TextSearchHit(book, ch.chapterIndex, ch.title, span.index, span.text))
                            if (found.size >= 40) return@withContext found
                        }
                    }
                }
                found
            }
            _textSearchHits.value = hits
            _isSearchingText.value = false
        }
    }

    fun dismissGiftReveal() {
        _giftRevealState.value = null
    }

    fun rateBook(bookId: String, rating: Int) {
        val clamped = rating.coerceIn(0, 5)
        viewModelScope.launch(Dispatchers.IO) {
            db.bookDao().updateRating(bookId, clamped)
            backupManager.autoBackupToFolderIfEnabled()
        }
    }

    fun markRatingPromptShown(bookId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.bookDao().markRatingPromptShown(bookId)
        }
    }

    fun saveLocalDedication(
        bookId: String,
        senderAlias: String,
        recipientAlias: String,
        message: String,
        treeRating: Int
    ) {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) {
            showMessage("Escribe una dedicatoria antes de guardar.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val existing = db.dedicationDao().getForBook(bookId)
            val nextOrder = (existing.maxOfOrNull { it.orderIndex } ?: -1) + 1
            val entity = BookDedicationEntity(
                id = UUID.randomUUID().toString(),
                bookId = bookId,
                senderAlias = senderAlias.trim().ifBlank { preferences.value.readerAlias.ifBlank { "Un lector" } },
                recipientAlias = recipientAlias.trim().ifBlank { "Quien lea esto" },
                message = cleanMsg,
                treeRating = treeRating.coerceIn(0, 5),
                createdAt = System.currentTimeMillis(),
                orderIndex = nextOrder
            )
            db.dedicationDao().upsert(entity)
            if (treeRating in 1..5) db.bookDao().updateRating(bookId, treeRating)
            backupManager.autoBackupToFolderIfEnabled()
        }
        showMessage("Dedicatoria Ex Libris guardada.")
    }

    suspend fun buildShareBundle(
        book: BookEntity,
        senderAlias: String,
        recipientAlias: String,
        message: String,
        treeRating: Int,
        includeHighlights: Boolean
    ): SharedBookBundle? {
        return runCatching {
            val cleanSender = senderAlias.trim().ifBlank { preferences.value.readerAlias.ifBlank { "Un lector" } }
            if (senderAlias.isNotBlank() && preferences.value.readerAlias.isBlank()) {
                prefsRepo.update { it.copy(readerAlias = senderAlias.trim()) }
            }
            if (treeRating in 1..5 && book.rating == 0) {
                db.bookDao().updateRating(book.id, treeRating)
            }
            BookShareManager.createSharedBookBundle(
                context = app,
                db = db,
                book = book,
                senderAlias = cleanSender,
                recipientAlias = recipientAlias,
                message = message,
                treeRating = treeRating,
                includeHighlights = includeHighlights,
                saveDedicationLocally = true
            )
        }.onFailure { err ->
            showMessage("No se pudo preparar el libro para compartir: ${err.message ?: "error"}")
        }.getOrNull()
    }

    fun importSharedPackageOrCard(uri: Uri) {
        viewModelScope.launch {
            showMessage("Abriendo archivo recibido…")
            when (val res = BookShareManager.importAlexBookOrCardUri(app, db, uri)) {
                is SharedImportResult.BookImported -> {
                    refreshAllChaptersCache()
                    _giftRevealState.value = res
                }
                is SharedImportResult.CardImported -> {
                    showMessage("Ficha recibida añadida a Comunidad: «${res.card.bookTitle}».")
                }
                is SharedImportResult.Failed -> {
                    showMessage(res.reason)
                }
            }
        }
    }

    fun importCommunityCardFromText(text: String) {
        val card = BookShareManager.decodeCommunityCardText(text)
        if (card == null) {
            showMessage("No se reconoció un código ALEXCARD válido.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            db.communityExchangeDao().upsert(card)
        }
        showMessage("Ficha añadida a Comunidad: «${card.bookTitle}».")
    }

    fun createCommunityExchange(
        kind: String,
        title: String,
        author: String,
        format: String,
        rating: Int,
        note: String,
        linkedBookId: String?
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val prefs = prefsRepo.current()
            val entity = CommunityExchangeEntity(
                id = UUID.randomUUID().toString(),
                kind = if (kind == "OFFER") "OFFER" else "REQUEST",
                bookTitle = cleanTitle,
                bookAuthor = author.trim(),
                preferredFormat = format.trim().ifBlank { "EPUB" },
                treeRating = rating.coerceIn(0, 5),
                offerOrSeekNote = note.trim(),
                readerAlias = prefs.readerAlias.ifBlank { "Lector" },
                contactInfo = prefs.readerContact,
                linkedBookId = linkedBookId,
                isMine = true,
                isFulfilled = false,
                createdAt = System.currentTimeMillis()
            )
            db.communityExchangeDao().upsert(entity)
        }
        showMessage("Ficha publicada en tu tablero de Comunidad.")
    }

    fun toggleExchangeFulfilled(id: String, done: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.communityExchangeDao().setFulfilled(id, done)
        }
    }

    fun deleteCommunityExchange(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.communityExchangeDao().deleteById(id)
        }
    }

    private fun shareFile(file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
