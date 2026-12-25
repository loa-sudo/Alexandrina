package com.alexandrina.app.sharing

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookDedicationEntity
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.parsers.BookImportEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class SharedDedicationDto(
    val id: String,
    val senderAlias: String,
    val recipientAlias: String,
    val message: String,
    val treeRating: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val orderIndex: Int = 0
)

@Serializable
data class SharedBookmarkDto(
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val quote: String,
    val note: String = "",
    val colorTag: String = "WINE",
    val progressPercent: Float = 0f,
    val paragraphIndex: Int = -1,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    val entryType: String = "HIGHLIGHT"
)

@Serializable
data class AlexBookManifest(
    val formatVersion: Int = 1,
    val title: String,
    val author: String,
    val description: String = "",
    val originalFileName: String,
    val bookFormat: String,
    val language: String = "es",
    val treeRating: Int = 0,
    val dedicationsChain: List<SharedDedicationDto> = emptyList(),
    val sharedBookmarks: List<SharedBookmarkDto> = emptyList(),
    val exportedAt: Long = System.currentTimeMillis()
)

@Serializable
data class AlexCommunityCardPayload(
    val version: Int = 1,
    val id: String,
    val kind: String, // "REQUEST" | "OFFER"
    val bookTitle: String,
    val bookAuthor: String = "",
    val preferredFormat: String = "EPUB",
    val treeRating: Int = 0,
    val offerOrSeekNote: String = "",
    val dedicationPreview: String = "",
    val readerAlias: String = "",
    val contactInfo: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class SharedBookBundle(
    val alexBookFile: File,
    val originalBookFile: File,
    val postcardFile: File,
    val manifest: AlexBookManifest,
    val newDedication: BookDedicationEntity
)

sealed class SharedImportResult {
    data class BookImported(
        val book: BookEntity,
        val dedicationsCount: Int,
        val latestDedication: BookDedicationEntity?,
        val importedHighlights: Int
    ) : SharedImportResult()

    data class CardImported(val card: CommunityExchangeEntity) : SharedImportResult()
    data class Failed(val reason: String) : SharedImportResult()
}

/**
 * Handles 100% decentralized book sharing:
 * 1) `.alexbook` ZIP bundle (book + Ex Libris dedication chain + optional highlights + postcard)
 * 2) Original file + Ex Libris visual postcard PNG (for friends using other reader apps)
 * 3) `ALEXCARD:` compact shareable request/offer cards for Community exchanges
 */
object BookShareManager {
    const val ALEXCARD_PREFIX = "ALEXCARD:"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun compactJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = false
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(48)
            .ifBlank { "libro" }
    }

    fun encodeCommunityCardText(card: CommunityExchangeEntity): String {
        val payload = AlexCommunityCardPayload(
            id = card.id,
            kind = card.kind,
            bookTitle = card.bookTitle,
            bookAuthor = card.bookAuthor,
            preferredFormat = card.preferredFormat,
            treeRating = card.treeRating,
            offerOrSeekNote = card.offerOrSeekNote,
            dedicationPreview = card.dedicationPreview,
            readerAlias = card.readerAlias,
            contactInfo = card.contactInfo,
            createdAt = card.createdAt
        )
        val raw = compactJson().encodeToString(payload).toByteArray(Charsets.UTF_8)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        return "$ALEXCARD_PREFIX$encoded"
    }

    fun decodeCommunityCardText(input: String): CommunityExchangeEntity? {
        val idx = input.indexOf(ALEXCARD_PREFIX)
        val trimmed = input.trim()
        val payload = runCatching {
            if (idx >= 0) {
                val token = input.substring(idx + ALEXCARD_PREFIX.length)
                    .trim()
                    .takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' || it == '=' }
                val decoded = Base64.getUrlDecoder().decode(token)
                compactJson().decodeFromString<AlexCommunityCardPayload>(decoded.toString(Charsets.UTF_8))
            } else if (trimmed.startsWith("{")) {
                json.decodeFromString<AlexCommunityCardPayload>(trimmed)
            } else {
                null
            }
        }.getOrNull() ?: return null

        if (payload.bookTitle.isBlank()) return null
        return CommunityExchangeEntity(
            id = payload.id.ifBlank { UUID.randomUUID().toString() },
            kind = if (payload.kind == "OFFER") "OFFER" else "REQUEST",
            bookTitle = payload.bookTitle.trim(),
            bookAuthor = payload.bookAuthor.trim(),
            preferredFormat = payload.preferredFormat.ifBlank { "EPUB" },
            treeRating = payload.treeRating.coerceIn(0, 5),
            offerOrSeekNote = payload.offerOrSeekNote.trim(),
            dedicationPreview = payload.dedicationPreview.trim(),
            readerAlias = payload.readerAlias.trim(),
            contactInfo = payload.contactInfo.trim(),
            isMine = false,
            isFulfilled = false,
            createdAt = payload.createdAt
        )
    }

    fun formatCommunityShareCaption(card: CommunityExchangeEntity): String {
        val header = if (card.kind == "REQUEST") "Busco este libro en Alexandrina" else "Comparto / intercambio este libro en Alexandrina"
        val authorLine = if (card.bookAuthor.isNotBlank()) " de ${card.bookAuthor}" else ""
        val noteLine = if (card.offerOrSeekNote.isNotBlank()) "\n${card.offerOrSeekNote}" else ""
        val contactLine = if (card.contactInfo.isNotBlank()) "\nContacto: ${card.contactInfo}" else ""
        val code = encodeCommunityCardText(card)
        return "$header:\n«${card.bookTitle}»$authorLine (${card.preferredFormat})$noteLine$contactLine\n\nPega este código en Alexandrina → Comunidad:\n$code"
    }

    suspend fun createSharedBookBundle(
        context: Context,
        db: AlexandrinaDatabase,
        book: BookEntity,
        senderAlias: String,
        recipientAlias: String,
        message: String,
        treeRating: Int,
        includeHighlights: Boolean,
        saveDedicationLocally: Boolean = true
    ): SharedBookBundle = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val safeTitle = sanitizeFileName(book.title)

        // 1. Copy original book file to cache so both .alexbook & direct/Wi-Fi sharing can read it safely
        val originalFile = File(exportDir, book.fileName.ifBlank { "$safeTitle.${book.format.lowercase()}" })
        val uri = Uri.parse(book.sourceUri)
        val inputStream = if (uri.scheme == "file") {
            File(uri.path ?: "").takeIf { it.exists() }?.inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        } ?: throw IllegalStateException("No se pudo acceder al archivo original del libro.")
        inputStream.use { inp ->
            FileOutputStream(originalFile).use { out -> inp.copyTo(out) }
        }

        // 2. Build dedication chain (existing history + new dedication)
        val existingChain = db.dedicationDao().getForBook(book.id)
        val nextOrder = (existingChain.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val newDed = BookDedicationEntity(
            id = UUID.randomUUID().toString(),
            bookId = book.id,
            senderAlias = senderAlias.trim().ifBlank { "Un lector" },
            recipientAlias = recipientAlias.trim().ifBlank { "Quien lea esto" },
            message = message.trim().ifBlank { "Comparto estas páginas contigo." },
            treeRating = treeRating.coerceIn(0, 5),
            createdAt = System.currentTimeMillis(),
            orderIndex = nextOrder
        )
        if (saveDedicationLocally && message.isNotBlank()) {
            db.dedicationDao().upsert(newDed)
        }
        val fullChain = (existingChain + newDed).map {
            SharedDedicationDto(
                id = it.id,
                senderAlias = it.senderAlias,
                recipientAlias = it.recipientAlias,
                message = it.message,
                treeRating = it.treeRating,
                createdAt = it.createdAt,
                orderIndex = it.orderIndex
            )
        }

        // 3. Optional highlights & notes
        val sharedBookmarks = if (includeHighlights) {
            db.bookmarkDao().getAll().filter { it.bookId == book.id }.map {
                SharedBookmarkDto(
                    chapterIndex = it.chapterIndex,
                    chapterTitle = it.chapterTitle,
                    sentenceIndex = it.sentenceIndex,
                    quote = it.quote,
                    note = it.note,
                    colorTag = it.colorTag,
                    progressPercent = it.progressPercent,
                    paragraphIndex = it.paragraphIndex,
                    startOffset = it.startOffset,
                    endOffset = it.endOffset,
                    entryType = it.entryType
                )
            }
        } else emptyList()

        // 4. Render Ex Libris visual postcard PNG
        val postcardBmp = ExLibrisCardRenderer.renderExLibrisPostcard(
            context = context,
            bookTitle = book.title,
            bookAuthor = book.author,
            senderAlias = newDed.senderAlias,
            recipientAlias = newDed.recipientAlias,
            message = newDed.message,
            treeRating = if (treeRating > 0) treeRating else book.rating,
            createdAtMs = newDed.createdAt,
            chainCount = fullChain.size
        )
        val postcardFile = ExLibrisCardRenderer.saveBitmapPng(
            postcardBmp, File(exportDir, "postal_${safeTitle}.png")
        )
        postcardBmp.recycle()

        // 5. Build manifest & .alexbook ZIP package
        val manifest = AlexBookManifest(
            formatVersion = 1,
            title = book.title,
            author = book.author,
            description = book.description,
            originalFileName = originalFile.name,
            bookFormat = book.format,
            language = book.language,
            treeRating = if (treeRating > 0) treeRating else book.rating,
            dedicationsChain = fullChain,
            sharedBookmarks = sharedBookmarks,
            exportedAt = System.currentTimeMillis()
        )
        val alexFile = File(exportDir, "$safeTitle.alexbook")
        ZipOutputStream(FileOutputStream(alexFile)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("book/${originalFile.name}"))
            originalFile.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()

            book.coverPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }?.let { cover ->
                zos.putNextEntry(ZipEntry("cover.jpg"))
                cover.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }

            zos.putNextEntry(ZipEntry("postal_ex_libris.png"))
            postcardFile.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
        }

        SharedBookBundle(
            alexBookFile = alexFile,
            originalBookFile = originalFile,
            postcardFile = postcardFile,
            manifest = manifest,
            newDedication = newDed
        )
    }

    suspend fun importAlexBookOrCardUri(
        context: Context,
        db: AlexandrinaDatabase,
        uri: Uri
    ): SharedImportResult = withContext(Dispatchers.IO) {
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext SharedImportResult.Failed("No se pudo abrir el archivo recibido.")
            val isZip = rawBytes.size >= 2 && rawBytes[0] == 'P'.code.toByte() && rawBytes[1] == 'K'.code.toByte()

            if (!isZip) {
                val txt = rawBytes.toString(Charsets.UTF_8)
                val card = decodeCommunityCardText(txt)
                    ?: return@withContext SharedImportResult.Failed("El archivo no es un paquete .alexbook ni una ficha .alexcard válida.")
                db.communityExchangeDao().upsert(card)
                return@withContext SharedImportResult.CardImported(card)
            }

            var manifestJson: String? = null
            var bookBytes: ByteArray? = null
            var bookEntryName: String? = null
            var coverBytes: ByteArray? = null

            ZipInputStream(rawBytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val out = ByteArrayOutputStream()
                    zis.copyTo(out)
                    val data = out.toByteArray()
                    when {
                        entry.name == "manifest.json" -> manifestJson = data.toString(Charsets.UTF_8)
                        entry.name.startsWith("book/") && data.isNotEmpty() -> {
                            bookEntryName = entry.name.removePrefix("book/")
                            bookBytes = data
                        }
                        entry.name == "cover.jpg" && data.isNotEmpty() -> coverBytes = data
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val mStr = manifestJson
                ?: return@withContext SharedImportResult.Failed("El paquete ZIP no contiene un manifest.json de Alexandrina.")
            val manifest = json.decodeFromString<AlexBookManifest>(mStr)
            val bData = bookBytes
                ?: return@withContext SharedImportResult.Failed("El paquete no incluye el archivo del libro.")

            val sharedBooksDir = File(context.filesDir, "shared_books").apply { mkdirs() }
            val safeName = (bookEntryName ?: manifest.originalFileName).ifBlank { "libro_recibido.epub" }
            val destFile = File(sharedBooksDir, "${System.currentTimeMillis()}_$safeName")
            destFile.writeBytes(bData)

            val id = BookImportEngine.deterministicBookId("shared/${manifest.title}|$safeName", destFile.length())
            val coverPath = if (coverBytes != null) {
                val cFile = File(BookImportEngine.coversDir(context), "$id.jpg")
                cFile.writeBytes(coverBytes!!)
                cFile.absolutePath
            } else null

            val placeholder = BookEntity(
                id = id,
                sourceUri = Uri.fromFile(destFile).toString(),
                fileName = safeName,
                relativePath = "Recibidos/$safeName",
                fileSize = destFile.length(),
                title = manifest.title.ifBlank { safeName.substringBeforeLast('.') },
                author = manifest.author.ifBlank { "Autor desconocido" },
                format = manifest.bookFormat.ifBlank { BookImportEngine.detectFormat(safeName) ?: "EPUB" },
                coverPath = coverPath,
                language = manifest.language,
                description = manifest.description,
                rating = manifest.treeRating.coerceIn(0, 5),
                isParsed = false,
                addedAt = System.currentTimeMillis()
            )
            val (parsedBook, chapters) = BookImportEngine.parseFullBook(context, placeholder)
            val finalBook = parsedBook.copy(
                title = manifest.title.ifBlank { parsedBook.title },
                author = manifest.author.ifBlank { parsedBook.author },
                description = manifest.description.ifBlank { parsedBook.description },
                rating = if (manifest.treeRating > 0) manifest.treeRating else parsedBook.rating
            )
            db.bookDao().upsert(finalBook)
            db.chapterDao().deleteForBook(finalBook.id)
            db.chapterDao().upsertAll(chapters)

            // Preserve the entire historical chain of Ex Libris dedications
            val dedEntities = manifest.dedicationsChain.mapIndexed { idx, d ->
                BookDedicationEntity(
                    id = d.id.ifBlank { UUID.randomUUID().toString() },
                    bookId = finalBook.id,
                    senderAlias = d.senderAlias,
                    recipientAlias = d.recipientAlias,
                    message = d.message,
                    treeRating = d.treeRating.coerceIn(0, 5),
                    createdAt = d.createdAt,
                    orderIndex = idx
                )
            }
            if (dedEntities.isNotEmpty()) {
                db.dedicationDao().upsertAll(dedEntities)
            }

            // Optional shared highlights/notes
            if (manifest.sharedBookmarks.isNotEmpty()) {
                db.bookmarkDao().upsertAll(
                    manifest.sharedBookmarks.map { sb ->
                        BookmarkEntity(
                            id = UUID.randomUUID().toString(),
                            bookId = finalBook.id,
                            bookTitle = finalBook.title,
                            chapterIndex = sb.chapterIndex,
                            chapterTitle = sb.chapterTitle,
                            sentenceIndex = sb.sentenceIndex,
                            quote = sb.quote,
                            note = sb.note,
                            colorTag = sb.colorTag,
                            progressPercent = sb.progressPercent,
                            createdAt = System.currentTimeMillis(),
                            paragraphIndex = sb.paragraphIndex,
                            startOffset = sb.startOffset,
                            endOffset = sb.endOffset,
                            entryType = sb.entryType
                        )
                    }
                )
            }

            SharedImportResult.BookImported(
                book = finalBook,
                dedicationsCount = dedEntities.size,
                latestDedication = dedEntities.lastOrNull(),
                importedHighlights = manifest.sharedBookmarks.size
            )
        } catch (e: Exception) {
            SharedImportResult.Failed("Error al importar: ${e.message ?: "archivo inválido"}")
        }
    }

    fun launchShareAlexBook(context: Context, bundle: SharedBookBundle) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", bundle.alexBookFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Te comparto «${bundle.manifest.title}» en Alexandrina")
            putExtra(Intent.EXTRA_TEXT, "De ${bundle.newDedication.senderAlias}: «${bundle.newDedication.message}»")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir paquete .alexbook"))
    }

    fun launchShareOriginalWithPostcard(context: Context, bundle: SharedBookBundle) {
        val bookUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", bundle.originalBookFile)
        val cardUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", bundle.postcardFile)
        val uris = arrayListOf(cardUri, bookUri)
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Libro dedicado: ${bundle.manifest.title}")
            putExtra(Intent.EXTRA_TEXT, "Te regalo «${bundle.manifest.title}» de ${bundle.manifest.author}.\nDe ${bundle.newDedication.senderAlias}: «${bundle.newDedication.message}»")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir archivo original + postal"))
    }

    fun launchShareCommunityCard(context: Context, card: CommunityExchangeEntity) {
        val bmp = ExLibrisCardRenderer.renderCommunityCard(context, card)
        val outDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val file = ExLibrisCardRenderer.saveBitmapPng(bmp, File(outDir, "ficha_${card.id.take(8)}.png"))
        bmp.recycle()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, formatCommunityShareCaption(card))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir ficha de Comunidad"))
    }
}
