package com.alexandrina.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.data.FolderScanner
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookShelfCrossRef
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.db.ListeningHistoryEntity
import com.alexandrina.app.data.db.ShelfEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.data.prefs.AppPreferencesRepository
import com.alexandrina.app.parsers.BookImportEngine
import com.alexandrina.app.parsers.SampleBookGenerator
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.service.PlaybackCommandClient
import com.alexandrina.app.service.PlaybackStateHolder
import com.alexandrina.app.ui.theme.FontRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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

    private val json = Json { ignoreUnknownKeys = true }

    val preferences: StateFlow<AppPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val books: StateFlow<List<BookEntity>> = db.bookDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val shelves: StateFlow<List<ShelfEntity>> = db.shelfDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val memberships: StateFlow<List<BookShelfCrossRef>> = db.shelfDao().observeAllMemberships()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = db.bookmarkDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val history: StateFlow<List<ListeningHistoryEntity>> = db.historyDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val customFonts: StateFlow<List<CustomFontEntity>> = db.customFontDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playbackState = PlaybackStateHolder.state

    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    private val _pendingBackupPromptUri = MutableStateFlow<Uri?>(null)
    val pendingBackupPromptUri: StateFlow<Uri?> = _pendingBackupPromptUri.asStateFlow()

    private val _activeBookId = MutableStateFlow<String?>(null)
    val activeBookId: StateFlow<String?> = _activeBookId.asStateFlow()

    private val _activeBookChapters = MutableStateFlow<List<ChapterEntity>>(emptyList())
    val activeBookChapters: StateFlow<List<ChapterEntity>> = _activeBookChapters.asStateFlow()

    private val _textSearchHits = MutableStateFlow<List<TextSearchHit>>(emptyList())
    val textSearchHits: StateFlow<List<TextSearchHit>> = _textSearchHits.asStateFlow()

    private val _isSearchingText = MutableStateFlow(false)
    val isSearchingText: StateFlow<Boolean> = _isSearchingText.asStateFlow()

    private val _allChaptersCache = MutableStateFlow<List<ChapterEntity>>(emptyList())
    val allChaptersList: StateFlow<List<ChapterEntity>> = _allChaptersCache.asStateFlow()

    init {
        viewModelScope.launch {
            ensureDefaultShelf()
            refreshAllChaptersCache()
            val prefs = prefsRepo.current()
            if (prefs.autoScanOnLaunch && !prefs.libraryFolderUri.isNullOrBlank()) {
                val uri = Uri.parse(prefs.libraryFolderUri)
                runCatching { scanFolderUri(uri, silentIfEmpty = true) }
            }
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

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            prefsRepo.update(transform)
            PlaybackCommandClient.applyTtsConfig(app)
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
        }
    }

    fun rescanCurrentFolder() {
        val uriStr = preferences.value.libraryFolderUri
        if (uriStr.isNullOrBlank()) {
            showMessage("Primero selecciona la carpeta donde guardas tus libros.")
            return
        }
        viewModelScope.launch { scanFolderUri(Uri.parse(uriStr), silentIfEmpty = false) }
    }

    private suspend fun scanFolderUri(treeUri: Uri, silentIfEmpty: Boolean) {
        _scanState.value = ScanProgressState(isScanning = true, label = "Explorando carpeta…")
        try {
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
                val (book, chapters) = SampleBookGenerator.createSample()
                db.bookDao().upsert(book)
                db.chapterDao().deleteForBook(book.id)
                db.chapterDao().upsertAll(chapters)
            }
            refreshAllChaptersCache()
            showMessage("Relato de muestra añadido.")
        }
    }

    fun openBookExperience(
        bookId: String,
        chapterIndex: Int? = null,
        sentenceIndex: Int? = null,
        autoPlay: Boolean = false
    ) {
        _activeBookId.value = bookId
        PlaybackCommandClient.openBook(
            context = app,
            bookId = bookId,
            chapterIndex = chapterIndex,
            sentenceIndex = sentenceIndex,
            autoPlay = autoPlay
        )
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { db.chapterDao().getForBook(bookId) }
            _activeBookChapters.value = loaded
            // Reload after service finishes initial parse if book was unparsed
            db.chapterDao().observeForBook(bookId).collect { list ->
                if (_activeBookId.value == bookId) _activeBookChapters.value = list
            }
        }
    }

    fun closeBookExperience() {
        _activeBookId.value = null
    }

    fun toggleBookPlayback(book: BookEntity) {
        val current = playbackState.value.currentBook
        if (current?.id == book.id) {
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
            withContext(Dispatchers.IO) {
                book.coverPath?.let { runCatching { File(it).delete() } }
                db.bookDao().deleteById(book.id)
            }
            refreshAllChaptersCache()
            showMessage("Libro quitado de la biblioteca.")
        }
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

    fun saveBookmark(
        book: BookEntity,
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        audioPositionMs: Long,
        quote: String,
        note: String,
        colorTag: String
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
                    quote = quote,
                    note = note.trim(),
                    colorTag = colorTag,
                    progressPercent = book.progressPercent,
                    createdAt = System.currentTimeMillis()
                )
            )
            backupManager.autoBackupToFolderIfEnabled()
        }
        showMessage("Marcador guardado.")
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.bookmarkDao().deleteById(id)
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
                    appendLine("## ${bm.chapterTitle} (${SentenceSegmenter.formatPercent(bm.progressPercent)})")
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
            _allChaptersCache.value = db.chapterDao().getAll()
        }
    }

    fun runDeepTextSearch(query: String) {
        val q = query.trim().lowercase()
        if (q.length < 3) {
            _textSearchHits.value = emptyList()
            _isSearchingText.value = false
            return
        }
        viewModelScope.launch {
            _isSearchingText.value = true
            val hits = withContext(Dispatchers.IO) {
                val bookMap = db.bookDao().getAll().associateBy { it.id }
                val allCh = db.chapterDao().getAll()
                val found = mutableListOf<TextSearchHit>()
                for (ch in allCh) {
                    val book = bookMap[ch.bookId] ?: continue
                    val paras = runCatching { json.decodeFromString<List<String>>(ch.paragraphsJson) }
                        .getOrDefault(emptyList())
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
