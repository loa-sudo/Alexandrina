package com.alexandrina.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.parsers.BookImportEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class DiscoveredFile(
    val uri: Uri,
    val name: String,
    val relativePath: String,
    val size: Long,
    val format: String
)

data class FolderScanResult(
    val totalFound: Int,
    val newlyAdded: Int,
    val hasBackupFile: Boolean
)

class FolderScanner(
    private val context: Context,
    private val db: AlexandrinaDatabase
) {
    companion object {
        const val BACKUP_FILE_NAME = "alexandrina_respaldo.json"
        private const val MAX_DEPTH = 4
    }

    fun takePersistablePermission(treeUri: Uri): Boolean {
        val resolver = context.contentResolver
        return try {
            resolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun getFolderDisplayName(treeUri: Uri): String {
        return runCatching {
            DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: treeUri.lastPathSegment?.substringAfterLast(':')
                ?: "Carpeta de libros"
        }.getOrDefault("Carpeta de libros")
    }

    suspend fun scanFolder(
        treeUri: Uri,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }
    ): FolderScanResult = withContext(Dispatchers.IO) {
        val discovered = mutableListOf<DiscoveredFile>()
        var foundBackup = false

        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        walkTree(treeUri, rootDocId, "", 0, discovered) { name ->
            if (name.equals(BACKUP_FILE_NAME, ignoreCase = true)) {
                foundBackup = true
            }
        }

        val existingBooks = db.bookDao().getAll()
        val existingById = existingBooks.associateBy { it.id }
        val discoveredIds = mutableSetOf<String>()
        var newlyAdded = 0

        discovered.forEachIndexed { idx, file ->
            onProgress(idx + 1, discovered.size, file.name)
            val id = BookImportEngine.deterministicBookId(file.relativePath, file.size)
            discoveredIds.add(id)
            val existing = existingById[id]
            if (existing != null) {
                if (existing.sourceUri != file.uri.toString() || existing.isMissingFile) {
                    db.bookDao().update(
                        existing.copy(sourceUri = file.uri.toString(), isMissingFile = false)
                    )
                }
                if (existing.description.isBlank()) {
                    val meta = BookImportEngine.extractLightMetadata(
                        context = context,
                        uri = file.uri,
                        fileName = file.name,
                        format = file.format,
                        bookId = id
                    )
                    if (meta.description.isNotBlank()) {
                        db.bookDao().updateDescription(existing.id, meta.description)
                    }
                }
            } else {
                val meta = BookImportEngine.extractLightMetadata(
                    context = context,
                    uri = file.uri,
                    fileName = file.name,
                    format = file.format,
                    bookId = id
                )
                val entity = BookEntity(
                    id = id,
                    sourceUri = file.uri.toString(),
                    fileName = file.name,
                    relativePath = file.relativePath,
                    fileSize = file.size,
                    title = meta.title,
                    author = meta.author,
                    format = file.format,
                    coverPath = meta.coverPath,
                    coverSeed = abs(meta.title.hashCode()) % 6,
                    description = meta.description,
                    isParsed = false,
                    addedAt = System.currentTimeMillis(),
                    lastOpenedAt = 0L
                )
                db.bookDao().upsert(entity)
                newlyAdded++
            }
        }

        // Mark previously folder-scanned non-sample books as missing if removed from folder
        existingBooks.filter { !it.isSample && it.sourceUri.startsWith(treeUri.toString().substringBefore("/document/")) }
            .forEach { b ->
                if (!discoveredIds.contains(b.id) && !b.isMissingFile) {
                    db.bookDao().setMissing(b.id, true)
                }
            }

        FolderScanResult(
            totalFound = discovered.size,
            newlyAdded = newlyAdded,
            hasBackupFile = foundBackup
        )
    }

    private fun walkTree(
        treeUri: Uri,
        parentDocId: String,
        prefix: String,
        depth: Int,
        out: MutableList<DiscoveredFile>,
        onSpecialFile: (String) -> Unit
    ) {
        if (depth > MAX_DEPTH) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    if (name.startsWith(".")) continue
                    val mime = cursor.getString(mimeIdx).orEmpty()
                    val size = if (!cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walkTree(treeUri, docId, rel, depth + 1, out, onSpecialFile)
                    } else {
                        if (name.equals(BACKUP_FILE_NAME, ignoreCase = true)) {
                            onSpecialFile(name)
                            continue
                        }
                        val format = BookImportEngine.detectFormat(name) ?: continue
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        out.add(DiscoveredFile(docUri, name, rel, size, format))
                    }
                }
            }
        }
    }
}
