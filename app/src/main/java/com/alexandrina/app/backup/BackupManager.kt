package com.alexandrina.app.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.alexandrina.app.data.FolderScanner
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookDedicationEntity
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookShelfCrossRef
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.db.ListeningHistoryEntity
import com.alexandrina.app.data.db.ShelfEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.data.prefs.AppPreferencesRepository
import com.alexandrina.app.ui.theme.FontRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class ChapterProgressBackup(
    val chapterIndex: Int,
    val lastSentenceIndex: Int,
    val progress: Float,
    val completed: Boolean
)

@Serializable
data class BookProgressBackup(
    val id: String,
    val fileName: String,
    val fileSize: Long,
    val title: String,
    val currentChapterIndex: Int,
    val currentSentenceIndex: Int,
    val currentAudioPositionMs: Long,
    val progressPercent: Float,
    val listenedSeconds: Long,
    val lastOpenedAt: Long,
    val chapters: List<ChapterProgressBackup> = emptyList(),
    val rating: Int = 0
)

@Serializable
data class ShelfBackup(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val createdAt: Long
)

@Serializable
data class ShelfMembershipBackup(
    val bookId: String,
    val fileName: String,
    val fileSize: Long,
    val title: String,
    val shelfId: String
)

@Serializable
data class BookmarkBackup(
    val id: String,
    val bookId: String,
    val bookTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val audioPositionMs: Long,
    val quote: String,
    val note: String,
    val colorTag: String,
    val progressPercent: Float,
    val createdAt: Long,
    val paragraphIndex: Int = -1,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    val entryType: String = "BOOKMARK"
)

@Serializable
data class HistoryBackup(
    val id: String,
    val bookId: String,
    val bookTitle: String,
    val bookAuthor: String,
    val bookFormat: String,
    val coverSeed: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val audioPositionMs: Long,
    val progressPercent: Float,
    val durationSec: Long,
    val completedChapter: Boolean,
    val timestamp: Long
)

@Serializable
data class CustomFontBackup(
    val id: String,
    val displayName: String,
    val zipEntryName: String,
    val addedAt: Long
)

@Serializable
data class DedicationBackup(
    val id: String,
    val bookId: String,
    val senderAlias: String,
    val recipientAlias: String,
    val message: String,
    val treeRating: Int = 0,
    val createdAt: Long = 0L,
    val orderIndex: Int = 0
)

@Serializable
data class CommunityExchangeBackup(
    val id: String,
    val kind: String,
    val bookTitle: String,
    val bookAuthor: String = "",
    val preferredFormat: String = "EPUB",
    val treeRating: Int = 0,
    val offerOrSeekNote: String = "",
    val dedicationPreview: String = "",
    val readerAlias: String = "",
    val contactInfo: String = "",
    val linkedBookId: String? = null,
    val isMine: Boolean = false,
    val isFulfilled: Boolean = false,
    val createdAt: Long = 0L
)

@Serializable
data class AlexandrinaBackupPayload(
    val version: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: AppPreferences = AppPreferences(),
    val books: List<BookProgressBackup> = emptyList(),
    val shelves: List<ShelfBackup> = emptyList(),
    val memberships: List<ShelfMembershipBackup> = emptyList(),
    val bookmarks: List<BookmarkBackup> = emptyList(),
    val history: List<HistoryBackup> = emptyList(),
    val customFonts: List<CustomFontBackup> = emptyList(),
    val dedications: List<DedicationBackup> = emptyList(),
    val communityExchanges: List<CommunityExchangeBackup> = emptyList()
)

data class RestoreSummary(
    val matchedBooks: Int,
    val pendingBooks: Int,
    val restoredShelves: Int,
    val restoredBookmarks: Int,
    val restoredHistory: Int,
    val restoredFonts: Int
)

class BackupManager(
    private val context: Context,
    private val db: AlexandrinaDatabase,
    private val prefsRepo: AppPreferencesRepository
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun pendingFile(): File = File(context.filesDir, "pending_progress_backup.json")

    fun defaultBackupFileName(): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "alexandrina-respaldo-$date.zip"
    }

    suspend fun buildPayload(): AlexandrinaBackupPayload = withContext(Dispatchers.IO) {
        val settings = prefsRepo.current()
        val books = db.bookDao().getAll()
        val booksById = books.associateBy { it.id }
        val chaptersByBook = db.chapterDao().getAllSummaries().groupBy { it.bookId }

        val bookBackups = books.map { b ->
            val chs = chaptersByBook[b.id].orEmpty().map {
                ChapterProgressBackup(
                    chapterIndex = it.chapterIndex,
                    lastSentenceIndex = it.lastSentenceIndex,
                    progress = it.progress,
                    completed = it.completed
                )
            }
            BookProgressBackup(
                id = b.id,
                fileName = b.fileName,
                fileSize = b.fileSize,
                title = b.title,
                currentChapterIndex = b.currentChapterIndex,
                currentSentenceIndex = b.currentSentenceIndex,
                currentAudioPositionMs = b.currentAudioPositionMs,
                progressPercent = b.progressPercent,
                listenedSeconds = b.listenedSeconds,
                lastOpenedAt = b.lastOpenedAt,
                chapters = chs,
                rating = b.rating
            )
        }

        val shelves = db.shelfDao().getAll().map { ShelfBackup(it.id, it.name, it.sortOrder, it.createdAt) }
        val memberships = db.shelfDao().getAllMemberships().mapNotNull { ref ->
            val b = booksById[ref.bookId] ?: return@mapNotNull null
            ShelfMembershipBackup(b.id, b.fileName, b.fileSize, b.title, ref.shelfId)
        }
        val bookmarks = db.bookmarkDao().getAll().map {
            BookmarkBackup(
                it.id, it.bookId, it.bookTitle, it.chapterIndex, it.chapterTitle,
                it.sentenceIndex, it.audioPositionMs, it.quote, it.note,
                it.colorTag, it.progressPercent, it.createdAt,
                it.paragraphIndex, it.startOffset, it.endOffset, it.entryType
            )
        }
        val history = db.historyDao().getAll().map {
            HistoryBackup(
                it.id, it.bookId, it.bookTitle, it.bookAuthor, it.bookFormat,
                it.coverSeed, it.chapterIndex, it.chapterTitle, it.sentenceIndex,
                it.audioPositionMs, it.progressPercent, it.durationSec,
                it.completedChapter, it.timestamp
            )
        }
        val fonts = db.customFontDao().getAll().map { f ->
            CustomFontBackup(f.id, f.displayName, "custom_fonts/${File(f.filePath).name}", f.addedAt)
        }
        val dedications = db.dedicationDao().getAll().map { d ->
            DedicationBackup(
                d.id, d.bookId, d.senderAlias, d.recipientAlias,
                d.message, d.treeRating, d.createdAt, d.orderIndex
            )
        }
        val exchanges = db.communityExchangeDao().getAll().map { e ->
            CommunityExchangeBackup(
                e.id, e.kind, e.bookTitle, e.bookAuthor, e.preferredFormat,
                e.treeRating, e.offerOrSeekNote, e.dedicationPreview,
                e.readerAlias, e.contactInfo, e.linkedBookId, e.isMine,
                e.isFulfilled, e.createdAt
            )
        }

        AlexandrinaBackupPayload(
            version = 2,
            exportedAt = System.currentTimeMillis(),
            settings = settings,
            books = bookBackups,
            shelves = shelves,
            memberships = memberships,
            bookmarks = bookmarks,
            history = history,
            customFonts = fonts,
            dedications = dedications,
            communityExchanges = exchanges
        )
    }

    suspend fun exportZipToUri(destUri: Uri): Unit = withContext(Dispatchers.IO) {
        val tempFile = exportZipToCacheFile()
        try {
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                FileInputStream(tempFile).use { it.copyTo(out) }
            } ?: throw IllegalStateException("No se pudo abrir el destino para guardar el respaldo")
        } finally {
            tempFile.delete()
        }
    }

    suspend fun exportZipToCacheFile(): File = withContext(Dispatchers.IO) {
        val payload = buildPayload()
        val jsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val zipFile = File(outDir, defaultBackupFileName())

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("backup.json"))
            zos.write(jsonBytes)
            zos.closeEntry()

            for (font in db.customFontDao().getAll()) {
                val f = File(font.filePath)
                if (f.exists() && f.length() > 0) {
                    zos.putNextEntry(ZipEntry("custom_fonts/${f.name}"))
                    FileInputStream(f).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        zipFile
    }

    suspend fun autoBackupToFolderIfEnabled(): Boolean = withContext(Dispatchers.IO) {
        val prefs = prefsRepo.current()
        if (!prefs.autoBackupToFolder) return@withContext false
        val uriStr = prefs.libraryFolderUri ?: return@withContext false
        runCatching {
            val treeUri = Uri.parse(uriStr)
            val rootDir = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
            if (!rootDir.canWrite()) return@withContext false
            val payload = buildPayload()
            val bytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val existing = rootDir.findFile(FolderScanner.BACKUP_FILE_NAME)
            val target = existing ?: rootDir.createFile("application/json", FolderScanner.BACKUP_FILE_NAME)
                ?: return@withContext false
            context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                out.write(bytes)
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

    suspend fun restoreFromFolderBackup(treeUri: Uri): RestoreSummary? = withContext(Dispatchers.IO) {
        val rootDir = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext null
        val backupDoc = rootDir.findFile(FolderScanner.BACKUP_FILE_NAME) ?: return@withContext null
        restoreFromUri(backupDoc.uri)
    }

    suspend fun restoreFromUri(sourceUri: Uri): RestoreSummary = withContext(Dispatchers.IO) {
        val rawBytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("No se pudo leer el archivo de respaldo")

        val isZip = rawBytes.size >= 2 && rawBytes[0] == 'P'.code.toByte() && rawBytes[1] == 'K'.code.toByte()
        var jsonText: String? = null
        val extractedFonts = mutableMapOf<String, ByteArray>()

        if (isZip) {
            ZipInputStream(rawBytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val out = ByteArrayOutputStream()
                    zis.copyTo(out)
                    val data = out.toByteArray()
                    when {
                        entry.name == "backup.json" -> jsonText = data.toString(Charsets.UTF_8)
                        entry.name.startsWith("custom_fonts/") && data.isNotEmpty() -> {
                            extractedFonts[entry.name] = data
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } else {
            jsonText = rawBytes.toString(Charsets.UTF_8)
        }

        val payloadText = jsonText
            ?: throw IllegalArgumentException("El respaldo no contiene un archivo backup.json válido")
        val payload = json.decodeFromString<AlexandrinaBackupPayload>(payloadText)
        applyPayload(payload, extractedFonts)
    }

    suspend fun applyPayload(
        payload: AlexandrinaBackupPayload,
        extractedFonts: Map<String, ByteArray> = emptyMap()
    ): RestoreSummary = withContext(Dispatchers.IO) {
        // Restore preferences (keep current folderUri if already selected)
        val currentPrefs = prefsRepo.current()
        prefsRepo.update {
            payload.settings.copy(
                libraryFolderUri = currentPrefs.libraryFolderUri ?: payload.settings.libraryFolderUri,
                libraryFolderName = currentPrefs.libraryFolderName ?: payload.settings.libraryFolderName
            )
        }

        // Restore custom fonts
        var restoredFonts = 0
        val fontsDir = File(context.filesDir, "custom_fonts").apply { mkdirs() }
        for (fb in payload.customFonts) {
            val bytes = extractedFonts[fb.zipEntryName] ?: continue
            val dest = File(fontsDir, fb.zipEntryName.substringAfterLast('/'))
            FileOutputStream(dest).use { it.write(bytes) }
            db.customFontDao().upsert(
                CustomFontEntity(fb.id, fb.displayName, dest.absolutePath, fb.addedAt)
            )
            FontRegistry.clearCustomCache(fb.id)
            restoredFonts++
        }

        // Restore shelves
        var restoredShelves = 0
        for (sh in payload.shelves) {
            db.shelfDao().upsert(ShelfEntity(sh.id, sh.name, sh.sortOrder, sh.createdAt))
            restoredShelves++
        }

        // Match progress against existing books
        val localBooks = db.bookDao().getAll()
        var matched = 0
        val unmatched = mutableListOf<BookProgressBackup>()

        for (bp in payload.books) {
            val target = matchBook(localBooks, bp.id, bp.fileName, bp.fileSize, bp.title)
            if (target != null) {
                db.bookDao().update(
                    target.copy(
                        currentChapterIndex = bp.currentChapterIndex,
                        currentSentenceIndex = bp.currentSentenceIndex,
                        currentAudioPositionMs = bp.currentAudioPositionMs,
                        progressPercent = bp.progressPercent,
                        listenedSeconds = maxOf(target.listenedSeconds, bp.listenedSeconds),
                        lastOpenedAt = maxOf(target.lastOpenedAt, bp.lastOpenedAt),
                        rating = if (bp.rating > 0) bp.rating else target.rating
                    )
                )
                for (ch in bp.chapters) {
                    db.chapterDao().updateChapterProgress(
                        bookId = target.id,
                        chapterIndex = ch.chapterIndex,
                        sentenceIndex = ch.lastSentenceIndex,
                        progress = ch.progress,
                        completed = ch.completed
                    )
                }
                matched++
            } else {
                unmatched.add(bp)
            }
        }

        if (unmatched.isNotEmpty()) {
            val pending = AlexandrinaBackupPayload(
                version = payload.version,
                exportedAt = payload.exportedAt,
                books = unmatched,
                memberships = payload.memberships
            )
            pendingFile().writeText(json.encodeToString(pending), Charsets.UTF_8)
        }

        // Restore shelf memberships for matched books
        for (m in payload.memberships) {
            val target = matchBook(localBooks, m.bookId, m.fileName, m.fileSize, m.title)
            if (target != null) {
                db.shelfDao().addBookToShelf(BookShelfCrossRef(target.id, m.shelfId))
            }
        }

        // Restore bookmarks & history
        if (payload.bookmarks.isNotEmpty()) {
            db.bookmarkDao().upsertAll(
                payload.bookmarks.map {
                    BookmarkEntity(
                        it.id, it.bookId, it.bookTitle, it.chapterIndex, it.chapterTitle,
                        it.sentenceIndex, it.audioPositionMs, it.quote, it.note,
                        it.colorTag, it.progressPercent, it.createdAt,
                        it.paragraphIndex, it.startOffset, it.endOffset, it.entryType
                    )
                }
            )
        }
        if (payload.history.isNotEmpty()) {
            db.historyDao().upsertAll(
                payload.history.map {
                    ListeningHistoryEntity(
                        it.id, it.bookId, it.bookTitle, it.bookAuthor, it.bookFormat,
                        null, it.coverSeed, it.chapterIndex, it.chapterTitle,
                        it.sentenceIndex, it.audioPositionMs, it.progressPercent,
                        it.durationSec, it.completedChapter, it.timestamp
                    )
                }
            )
        }
        // Restore dedications whose book exists locally
        val localBookIds = localBooks.map { it.id }.toSet()
        val validDedications = payload.dedications.filter { it.bookId in localBookIds }
        if (validDedications.isNotEmpty()) {
            db.dedicationDao().upsertAll(
                validDedications.map {
                    BookDedicationEntity(
                        id = it.id,
                        bookId = it.bookId,
                        senderAlias = it.senderAlias,
                        recipientAlias = it.recipientAlias,
                        message = it.message,
                        treeRating = it.treeRating,
                        createdAt = it.createdAt,
                        orderIndex = it.orderIndex
                    )
                }
            )
        }
        if (payload.communityExchanges.isNotEmpty()) {
            db.communityExchangeDao().upsertAll(
                payload.communityExchanges.map {
                    CommunityExchangeEntity(
                        id = it.id,
                        kind = it.kind,
                        bookTitle = it.bookTitle,
                        bookAuthor = it.bookAuthor,
                        preferredFormat = it.preferredFormat,
                        treeRating = it.treeRating,
                        offerOrSeekNote = it.offerOrSeekNote,
                        dedicationPreview = it.dedicationPreview,
                        readerAlias = it.readerAlias,
                        contactInfo = it.contactInfo,
                        linkedBookId = it.linkedBookId,
                        isMine = it.isMine,
                        isFulfilled = it.isFulfilled,
                        createdAt = it.createdAt
                    )
                }
            )
        }

        RestoreSummary(
            matchedBooks = matched,
            pendingBooks = unmatched.size,
            restoredShelves = restoredShelves,
            restoredBookmarks = payload.bookmarks.size,
            restoredHistory = payload.history.size,
            restoredFonts = restoredFonts
        )
    }

    /** Reconnects pending progress records after the user scans their folder later */
    suspend fun reconcilePendingProgressAfterScan(): Int = withContext(Dispatchers.IO) {
        val file = pendingFile()
        if (!file.exists()) return@withContext 0
        val pending = runCatching {
            json.decodeFromString<AlexandrinaBackupPayload>(file.readText(Charsets.UTF_8))
        }.getOrNull() ?: return@withContext 0

        val localBooks = db.bookDao().getAll()
        var matched = 0
        val stillUnmatched = mutableListOf<BookProgressBackup>()
        for (bp in pending.books) {
            val target = matchBook(localBooks, bp.id, bp.fileName, bp.fileSize, bp.title)
            if (target != null) {
                db.bookDao().update(
                    target.copy(
                        currentChapterIndex = bp.currentChapterIndex,
                        currentSentenceIndex = bp.currentSentenceIndex,
                        currentAudioPositionMs = bp.currentAudioPositionMs,
                        progressPercent = bp.progressPercent,
                        listenedSeconds = maxOf(target.listenedSeconds, bp.listenedSeconds),
                        lastOpenedAt = maxOf(target.lastOpenedAt, bp.lastOpenedAt)
                    )
                )
                matched++
            } else {
                stillUnmatched.add(bp)
            }
        }
        for (m in pending.memberships) {
            val target = matchBook(localBooks, m.bookId, m.fileName, m.fileSize, m.title)
            if (target != null) {
                db.shelfDao().addBookToShelf(BookShelfCrossRef(target.id, m.shelfId))
            }
        }
        if (stillUnmatched.isEmpty()) file.delete()
        else file.writeText(json.encodeToString(pending.copy(books = stillUnmatched)), Charsets.UTF_8)
        matched
    }

    companion object {
        fun matchBook(
            localBooks: List<BookEntity>,
            id: String,
            fileName: String,
            fileSize: Long,
            title: String
        ): BookEntity? {
            localBooks.firstOrNull { it.id == id }?.let { return it }
            localBooks.firstOrNull {
                it.fileName.equals(fileName, ignoreCase = true) && it.fileSize == fileSize && fileSize > 0
            }?.let { return it }
            val norm = title.trim().lowercase()
            return localBooks.firstOrNull { it.title.trim().lowercase() == norm && norm.isNotEmpty() }
        }
    }
}
