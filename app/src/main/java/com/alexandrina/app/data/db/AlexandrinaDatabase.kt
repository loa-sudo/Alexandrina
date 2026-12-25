package com.alexandrina.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastOpenedAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY lastOpenedAt DESC, addedAt DESC")
    suspend fun getAll(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<BookEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(books: List<BookEntity>)

    @Update
    suspend fun update(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE books SET isMissingFile = :missing WHERE id = :id")
    suspend fun setMissing(id: String, missing: Boolean)

    @Query("UPDATE books SET description = :description WHERE id = :bookId")
    suspend fun updateDescription(bookId: String, description: String)

    @Query("UPDATE books SET title = :title, author = :author, description = :description WHERE id = :bookId")
    suspend fun updateMetadata(bookId: String, title: String, author: String, description: String)

    @Query("UPDATE books SET rating = :rating WHERE id = :bookId")
    suspend fun updateRating(bookId: String, rating: Int)

    @Query("UPDATE books SET ratingPromptShown = 1 WHERE id = :bookId")
    suspend fun markRatingPromptShown(bookId: String)

    @Query(
        """
        UPDATE books SET
            currentChapterIndex = :chapterIndex,
            currentSentenceIndex = :sentenceIndex,
            currentAudioPositionMs = :audioPositionMs,
            progressPercent = :progressPercent,
            listenedSeconds = listenedSeconds + :extraSec,
            lastOpenedAt = :lastOpenedAt
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        audioPositionMs: Long,
        progressPercent: Float,
        extraSec: Long,
        lastOpenedAt: Long
    )
}

@Dao
interface ChapterDao {
    @Query(
        """
        SELECT bookId, chapterIndex, title, wordCount, sentenceCount, lastSentenceIndex, progress, completed, audioStartMs, audioEndMs
        FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC
        """
    )
    fun observeSummariesForBook(bookId: String): Flow<List<ChapterSummaryRow>>

    @Query(
        """
        SELECT bookId, chapterIndex, title, wordCount, sentenceCount, lastSentenceIndex, progress, completed, audioStartMs, audioEndMs
        FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC
        """
    )
    suspend fun getSummariesForBook(bookId: String): List<ChapterSummaryRow>

    @Query(
        """
        SELECT bookId, chapterIndex, title, wordCount, sentenceCount, lastSentenceIndex, progress, completed, audioStartMs, audioEndMs
        FROM chapters ORDER BY bookId, chapterIndex ASC
        """
    )
    suspend fun getAllSummaries(): List<ChapterSummaryRow>

    @Query("SELECT paragraphsJson FROM chapters WHERE bookId = :bookId AND chapterIndex = :index LIMIT 1")
    suspend fun getParagraphsJson(bookId: String, index: Int): String?

    @Query("UPDATE chapters SET paragraphsJson = '' WHERE bookId = :bookId AND chapterIndex = :index")
    suspend fun clearParagraphsJson(bookId: String, index: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query(
        """
        UPDATE chapters SET
            lastSentenceIndex = :sentenceIndex,
            progress = MAX(progress, :progress),
            completed = completed OR :completed
        WHERE bookId = :bookId AND chapterIndex = :chapterIndex
        """
    )
    suspend fun updateChapterProgress(
        bookId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        progress: Float,
        completed: Boolean
    )
}

@Dao
interface ShelfDao {
    @Query("SELECT * FROM shelves ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelves ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getAll(): List<ShelfEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shelf: ShelfEntity)

    @Query("DELETE FROM shelves WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM book_shelf_cross_ref")
    fun observeAllMemberships(): Flow<List<BookShelfCrossRef>>

    @Query("SELECT * FROM book_shelf_cross_ref")
    suspend fun getAllMemberships(): List<BookShelfCrossRef>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addBookToShelf(ref: BookShelfCrossRef)

    @Query("DELETE FROM book_shelf_cross_ref WHERE bookId = :bookId AND shelfId = :shelfId")
    suspend fun removeBookFromShelf(bookId: String, shelfId: String)

    @Query("DELETE FROM book_shelf_cross_ref WHERE bookId = :bookId")
    suspend fun clearBookMemberships(bookId: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAll(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, sentenceIndex ASC")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bookmarks")
    suspend fun clearAll()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM listening_history ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ListeningHistoryEntity>>

    @Query("SELECT * FROM listening_history ORDER BY timestamp DESC LIMIT 400")
    suspend fun getAll(): List<ListeningHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ListeningHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ListeningHistoryEntity>)

    @Query("DELETE FROM listening_history")
    suspend fun clearAll()
}

@Dao
interface CustomFontDao {
    @Query("SELECT * FROM custom_fonts ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<CustomFontEntity>>

    @Query("SELECT * FROM custom_fonts ORDER BY addedAt DESC")
    suspend fun getAll(): List<CustomFontEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(font: CustomFontEntity)

    @Query("DELETE FROM custom_fonts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DedicationDao {
    @Query("SELECT * FROM book_dedications ORDER BY createdAt DESC, orderIndex DESC")
    fun observeAll(): Flow<List<BookDedicationEntity>>

    @Query("SELECT * FROM book_dedications WHERE bookId = :bookId ORDER BY orderIndex ASC, createdAt ASC")
    fun observeForBook(bookId: String): Flow<List<BookDedicationEntity>>

    @Query("SELECT * FROM book_dedications WHERE bookId = :bookId ORDER BY orderIndex ASC, createdAt ASC")
    suspend fun getForBook(bookId: String): List<BookDedicationEntity>

    @Query("SELECT * FROM book_dedications ORDER BY orderIndex ASC, createdAt ASC")
    suspend fun getAll(): List<BookDedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(dedication: BookDedicationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(dedications: List<BookDedicationEntity>)

    @Query("DELETE FROM book_dedications WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CommunityExchangeDao {
    @Query("SELECT * FROM community_exchanges ORDER BY isFulfilled ASC, createdAt DESC")
    fun observeAll(): Flow<List<CommunityExchangeEntity>>

    @Query("SELECT * FROM community_exchanges ORDER BY createdAt DESC")
    suspend fun getAll(): List<CommunityExchangeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(exchange: CommunityExchangeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(exchanges: List<CommunityExchangeEntity>)

    @Query("UPDATE community_exchanges SET isFulfilled = :fulfilled WHERE id = :id")
    suspend fun setFulfilled(id: String, fulfilled: Boolean)

    @Query("DELETE FROM community_exchanges WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        ShelfEntity::class,
        BookShelfCrossRef::class,
        BookmarkEntity::class,
        ListeningHistoryEntity::class,
        CustomFontEntity::class,
        BookDedicationEntity::class,
        CommunityExchangeEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AlexandrinaDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun shelfDao(): ShelfDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun customFontDao(): CustomFontDao
    abstract fun dedicationDao(): DedicationDao
    abstract fun communityExchangeDao(): CommunityExchangeDao

    companion object {
        @Volatile
        private var INSTANCE: AlexandrinaDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN description TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN paragraphIndex INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN startOffset INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN endOffset INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN entryType TEXT NOT NULL DEFAULT 'BOOKMARK'")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN rating INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN ratingPromptShown INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_dedications` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `senderAlias` TEXT NOT NULL,
                        `recipientAlias` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `treeRating` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_dedications_bookId` ON `book_dedications` (`bookId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `community_exchanges` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `bookTitle` TEXT NOT NULL,
                        `bookAuthor` TEXT NOT NULL,
                        `preferredFormat` TEXT NOT NULL,
                        `treeRating` INTEGER NOT NULL,
                        `offerOrSeekNote` TEXT NOT NULL,
                        `dedicationPreview` TEXT NOT NULL,
                        `readerAlias` TEXT NOT NULL,
                        `contactInfo` TEXT NOT NULL,
                        `linkedBookId` TEXT,
                        `isMine` INTEGER NOT NULL,
                        `isFulfilled` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AlexandrinaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AlexandrinaDatabase::class.java,
                    "alexandrina.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
