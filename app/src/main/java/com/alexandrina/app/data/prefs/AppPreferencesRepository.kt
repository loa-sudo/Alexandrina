package com.alexandrina.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.FontRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.alexandrinaDataStore: DataStore<Preferences> by preferencesDataStore(name = "alexandrina_prefs")

@Serializable
data class AppPreferences(
    val libraryFolderUri: String? = null,
    val libraryFolderName: String? = null,
    val autoScanOnLaunch: Boolean = true,
    val paletteId: String = AlexandrinaPalettes.DEFAULT_ID,
    val gridColumns: Int = 3,
    val readerFontId: String = FontRegistry.DEFAULT_READER_FONT_ID,
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.65f,
    val justifyText: Boolean = false,
    val highlightStyle: String = "SOFT", // SOFT, UNDERLINE, BORDER
    val autoScrollActiveSentence: Boolean = true,
    val ttsVoiceName: String = "",
    val showAllVoiceLocales: Boolean = false,
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val paragraphPauseMs: Int = 300,
    val skipSeconds: Int = 15,
    val autoAdvanceChapter: Boolean = true,
    val autoBackupToFolder: Boolean = true,
    val showFileFormatBadge: Boolean = false,
)

class AppPreferencesRepository(private val context: Context) {
    private object Keys {
        val FOLDER_URI = stringPreferencesKey("library_folder_uri")
        val FOLDER_NAME = stringPreferencesKey("library_folder_name")
        val AUTO_SCAN = booleanPreferencesKey("auto_scan_on_launch")
        val PALETTE_ID = stringPreferencesKey("palette_id")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val READER_FONT_ID = stringPreferencesKey("reader_font_id")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_multiplier")
        val JUSTIFY_TEXT = booleanPreferencesKey("justify_text")
        val HIGHLIGHT_STYLE = stringPreferencesKey("highlight_style")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll_active_sentence")
        val TTS_VOICE = stringPreferencesKey("tts_voice_name")
        val SHOW_ALL_VOICES = booleanPreferencesKey("show_all_voice_locales")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val PARAGRAPH_PAUSE = intPreferencesKey("paragraph_pause_ms")
        val SKIP_SECONDS = intPreferencesKey("skip_seconds")
        val AUTO_ADVANCE = booleanPreferencesKey("auto_advance_chapter")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup_to_folder")
        val SHOW_FORMAT_BADGE = booleanPreferencesKey("show_format_badge")
    }

    val preferencesFlow: Flow<AppPreferences> = context.alexandrinaDataStore.data.map { p ->
        AppPreferences(
            libraryFolderUri = p[Keys.FOLDER_URI],
            libraryFolderName = p[Keys.FOLDER_NAME],
            autoScanOnLaunch = p[Keys.AUTO_SCAN] ?: true,
            paletteId = p[Keys.PALETTE_ID] ?: AlexandrinaPalettes.DEFAULT_ID,
            gridColumns = (p[Keys.GRID_COLUMNS] ?: 3).coerceIn(2, 4),
            readerFontId = p[Keys.READER_FONT_ID] ?: FontRegistry.DEFAULT_READER_FONT_ID,
            fontSizeSp = (p[Keys.FONT_SIZE_SP] ?: 19f).coerceIn(14f, 30f),
            lineHeightMultiplier = (p[Keys.LINE_HEIGHT] ?: 1.65f).coerceIn(1.3f, 2.2f),
            justifyText = p[Keys.JUSTIFY_TEXT] ?: false,
            highlightStyle = p[Keys.HIGHLIGHT_STYLE] ?: "SOFT",
            autoScrollActiveSentence = p[Keys.AUTO_SCROLL] ?: true,
            ttsVoiceName = p[Keys.TTS_VOICE] ?: "",
            showAllVoiceLocales = p[Keys.SHOW_ALL_VOICES] ?: false,
            speechRate = (p[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.5f),
            speechPitch = (p[Keys.SPEECH_PITCH] ?: 1.0f).coerceIn(0.6f, 1.4f),
            paragraphPauseMs = (p[Keys.PARAGRAPH_PAUSE] ?: 300).coerceIn(0, 1500),
            skipSeconds = (p[Keys.SKIP_SECONDS] ?: 15).coerceIn(5, 60),
            autoAdvanceChapter = p[Keys.AUTO_ADVANCE] ?: true,
            autoBackupToFolder = p[Keys.AUTO_BACKUP] ?: true,
            showFileFormatBadge = p[Keys.SHOW_FORMAT_BADGE] ?: false
        )
    }

    suspend fun current(): AppPreferences = preferencesFlow.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        context.alexandrinaDataStore.edit { prefs ->
            val current = AppPreferences(
                libraryFolderUri = prefs[Keys.FOLDER_URI],
                libraryFolderName = prefs[Keys.FOLDER_NAME],
                autoScanOnLaunch = prefs[Keys.AUTO_SCAN] ?: true,
                paletteId = prefs[Keys.PALETTE_ID] ?: AlexandrinaPalettes.DEFAULT_ID,
                gridColumns = prefs[Keys.GRID_COLUMNS] ?: 3,
                readerFontId = prefs[Keys.READER_FONT_ID] ?: FontRegistry.DEFAULT_READER_FONT_ID,
                fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 19f,
                lineHeightMultiplier = prefs[Keys.LINE_HEIGHT] ?: 1.65f,
                justifyText = prefs[Keys.JUSTIFY_TEXT] ?: false,
                highlightStyle = prefs[Keys.HIGHLIGHT_STYLE] ?: "SOFT",
                autoScrollActiveSentence = prefs[Keys.AUTO_SCROLL] ?: true,
                ttsVoiceName = prefs[Keys.TTS_VOICE] ?: "",
                showAllVoiceLocales = prefs[Keys.SHOW_ALL_VOICES] ?: false,
                speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
                speechPitch = prefs[Keys.SPEECH_PITCH] ?: 1.0f,
                paragraphPauseMs = prefs[Keys.PARAGRAPH_PAUSE] ?: 300,
                skipSeconds = prefs[Keys.SKIP_SECONDS] ?: 15,
                autoAdvanceChapter = prefs[Keys.AUTO_ADVANCE] ?: true,
                autoBackupToFolder = prefs[Keys.AUTO_BACKUP] ?: true,
                showFileFormatBadge = prefs[Keys.SHOW_FORMAT_BADGE] ?: false
            )
            val next = transform(current)
            if (next.libraryFolderUri == null) prefs.remove(Keys.FOLDER_URI) else prefs[Keys.FOLDER_URI] = next.libraryFolderUri
            if (next.libraryFolderName == null) prefs.remove(Keys.FOLDER_NAME) else prefs[Keys.FOLDER_NAME] = next.libraryFolderName
            prefs[Keys.AUTO_SCAN] = next.autoScanOnLaunch
            prefs[Keys.PALETTE_ID] = next.paletteId
            prefs[Keys.GRID_COLUMNS] = next.gridColumns.coerceIn(2, 4)
            prefs[Keys.READER_FONT_ID] = next.readerFontId
            prefs[Keys.FONT_SIZE_SP] = next.fontSizeSp.coerceIn(14f, 30f)
            prefs[Keys.LINE_HEIGHT] = next.lineHeightMultiplier.coerceIn(1.3f, 2.2f)
            prefs[Keys.JUSTIFY_TEXT] = next.justifyText
            prefs[Keys.HIGHLIGHT_STYLE] = next.highlightStyle
            prefs[Keys.AUTO_SCROLL] = next.autoScrollActiveSentence
            prefs[Keys.TTS_VOICE] = next.ttsVoiceName
            prefs[Keys.SHOW_ALL_VOICES] = next.showAllVoiceLocales
            prefs[Keys.SPEECH_RATE] = next.speechRate.coerceIn(0.5f, 2.5f)
            prefs[Keys.SPEECH_PITCH] = next.speechPitch.coerceIn(0.6f, 1.4f)
            prefs[Keys.PARAGRAPH_PAUSE] = next.paragraphPauseMs.coerceIn(0, 1500)
            prefs[Keys.SKIP_SECONDS] = next.skipSeconds.coerceIn(5, 60)
            prefs[Keys.AUTO_ADVANCE] = next.autoAdvanceChapter
            prefs[Keys.AUTO_BACKUP] = next.autoBackupToFolder
            prefs[Keys.SHOW_FORMAT_BADGE] = next.showFileFormatBadge
        }
    }
}
