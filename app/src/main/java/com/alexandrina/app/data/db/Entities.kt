package com.alexandrina.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val sourceUri: String,
    val fileName: String,
    val relativePath: String,
    val fileSize: Long,
    val title: String,
    val author: String,
    val format: String, // PDF, EPUB, DOCX, FB2, TXT, MD, HTML, AUDIO
    val coverPath: String? = null,
    val coverSeed: Int = 0,
    val language: String = "es",
    val totalChapters: Int = 1,
    val totalWords: Int = 0,
    val audioDurationMs: Long = 0L,
    val currentChapterIndex: Int = 0,
    val currentSentenceIndex: Int = 0,
    val currentAudioPositionMs: Long = 0L,
    val progressPercent: Float = 0f,
    val listenedSeconds: Long = 0L,
    val isParsed: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = 0L,
    val isMissingFile: Boolean = false,
    val isSample: Boolean = false,
    val description: String = "",
    val rating: Int = 0, // 0 = sin calificar, 1..5 = árbol evolutivo (1 rama seca .. 5 frondoso)
    val ratingPromptShown: Boolean = false
)

@Entity(
    tableName = "chapters",
    primaryKeys = ["bookId", "chapterIndex"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class ChapterEntity(
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val paragraphsJson: String,
    val wordCount: Int = 0,
    val sentenceCount: Int = 1,
    val lastSentenceIndex: Int = 0,
    val progress: Float = 0f,
    val completed: Boolean = false,
    val audioStartMs: Long = 0L,
    val audioEndMs: Long = 0L
)

/**
 * Lightweight projection omitting paragraphsJson so Room never hits CursorWindow limits
 * or loads megabytes of book text during list/search/playback operations.
 */
data class ChapterSummaryRow(
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val wordCount: Int,
    val sentenceCount: Int,
    val lastSentenceIndex: Int,
    val progress: Float,
    val completed: Boolean,
    val audioStartMs: Long,
    val audioEndMs: Long
) {
    fun toChapterEntity(): ChapterEntity = ChapterEntity(
        bookId = bookId,
        chapterIndex = chapterIndex,
        title = title,
        paragraphsJson = "",
        wordCount = wordCount,
        sentenceCount = sentenceCount,
        lastSentenceIndex = lastSentenceIndex,
        progress = progress,
        completed = completed,
        audioStartMs = audioStartMs,
        audioEndMs = audioEndMs
    )
}

@Entity(tableName = "shelves")
data class ShelfEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_shelf_cross_ref",
    primaryKeys = ["bookId", "shelfId"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ShelfEntity::class,
            parentColumns = ["id"],
            childColumns = ["shelfId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId"), Index("shelfId")]
)
data class BookShelfCrossRef(
    val bookId: String,
    val shelfId: String
)

@Entity(
    tableName = "bookmarks",
    indices = [Index("bookId")]
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val bookTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val audioPositionMs: Long = 0L,
    val quote: String,
    val note: String = "",
    val colorTag: String = "WINE", // WINE, AMBER, FOREST, SLATE
    val progressPercent: Float = 0f,
    val createdAt: Long = System.currentTimeMillis(),
    val paragraphIndex: Int = -1,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    val entryType: String = "BOOKMARK" // BOOKMARK, HIGHLIGHT, WORD
)

@Entity(
    tableName = "listening_history",
    indices = [Index("timestamp"), Index("bookId")]
)
data class ListeningHistoryEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val bookTitle: String,
    val bookAuthor: String,
    val bookFormat: String,
    val coverPath: String? = null,
    val coverSeed: Int = 0,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val audioPositionMs: Long = 0L,
    val progressPercent: Float = 0f,
    val durationSec: Long = 0L,
    val completedChapter: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_fonts")
data class CustomFontEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val filePath: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_dedications",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class BookDedicationEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val senderAlias: String,
    val recipientAlias: String,
    val message: String,
    val treeRating: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val orderIndex: Int = 0
)

@Entity(tableName = "community_exchanges")
data class CommunityExchangeEntity(
    @PrimaryKey val id: String,
    val kind: String, // "REQUEST" | "OFFER"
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
    val createdAt: Long = System.currentTimeMillis()
)
