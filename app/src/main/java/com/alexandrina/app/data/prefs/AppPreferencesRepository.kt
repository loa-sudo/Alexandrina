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
    val textAlignMode: String = "LEFT", // LEFT, CENTER, JUSTIFY
    val readerBold: Boolean = false,
    val readerItalic: Boolean = false,
    val highlightStyle: String = "SOFT", // SOFT, UNDERLINE, BORDER
    val autoScrollActiveSentence: Boolean = true,
    val ttsVoiceName: String = "",
    val showAllVoiceLocales: Boolean = false,
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val paragraphPauseMs: Int = 380,
    val prosodyMode: String = "EXPRESSIVE", // EXPRESSIVE, NATURAL, FLAT
    val voiceTimbrePreset: String = "WARM", // WARM, NIGHT, CLEAR, DIRECT
    val ttsEnginePackage: String = "",
    val dialogueVoiceStyle: Boolean = true,
    val ttsDialogueVoiceName: String = "",
    val useNetworkVoices: Boolean = true,
    val soundWarmth: Float = 0.62f,
    val soundAntiMetallic: Float = 0.65f,
    val soundRoomAmbience: Float = 0.25f,
    val cloudTtsProvider: String = "NONE", // NONE, GOOGLE, OPENAI
    val cloudTtsApiKey: String = "",
    val readerAlias: String = "",
    val readerContact: String = "",
    val skipSeconds: Int = 15,
    val autoAdvanceChapter: Boolean = true,
    val autoBackupToFolder: Boolean = true,
    val showFileFormatBadge: Boolean = false,
)

class AppPreferencesRepository(context: Context) {
    private val appContext: Context = context.applicationContext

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
        val TEXT_ALIGN_MODE = stringPreferencesKey("text_align_mode")
        val READER_BOLD = booleanPreferencesKey("reader_bold")
        val READER_ITALIC = booleanPreferencesKey("reader_italic")
        val HIGHLIGHT_STYLE = stringPreferencesKey("highlight_style")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll_active_sentence")
        val TTS_VOICE = stringPreferencesKey("tts_voice_name")
        val SHOW_ALL_VOICES = booleanPreferencesKey("show_all_voice_locales")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val PARAGRAPH_PAUSE = intPreferencesKey("paragraph_pause_ms")
        val PROSODY_MODE = stringPreferencesKey("prosody_mode")
        val VOICE_TIMBRE_PRESET = stringPreferencesKey("voice_timbre_preset")
        val TTS_ENGINE_PACKAGE = stringPreferencesKey("tts_engine_package")
        val DIALOGUE_VOICE_STYLE = booleanPreferencesKey("dialogue_voice_style")
        val TTS_DIALOGUE_VOICE = stringPreferencesKey("tts_dialogue_voice_name")
        val USE_NETWORK_VOICES = booleanPreferencesKey("use_network_voices")
        val SOUND_WARMTH = floatPreferencesKey("sound_warmth")
        val SOUND_ANTI_METALLIC = floatPreferencesKey("sound_anti_metallic")
        val SOUND_ROOM_AMBIENCE = floatPreferencesKey("sound_room_ambience")
        val CLOUD_TTS_PROVIDER = stringPreferencesKey("cloud_tts_provider")
        val CLOUD_TTS_API_KEY = stringPreferencesKey("cloud_tts_api_key")
        val READER_ALIAS = stringPreferencesKey("reader_alias")
        val READER_CONTACT = stringPreferencesKey("reader_contact")
        val SKIP_SECONDS = intPreferencesKey("skip_seconds")
        val AUTO_ADVANCE = booleanPreferencesKey("auto_advance_chapter")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup_to_folder")
        val SHOW_FORMAT_BADGE = booleanPreferencesKey("show_format_badge")
    }

    private fun readPrefs(p: Preferences): AppPreferences {
        val legacyJustify = p[Keys.JUSTIFY_TEXT] ?: false
        val alignMode = p[Keys.TEXT_ALIGN_MODE] ?: if (legacyJustify) "JUSTIFY" else "LEFT"
        return AppPreferences(
            libraryFolderUri = p[Keys.FOLDER_URI],
            libraryFolderName = p[Keys.FOLDER_NAME],
            autoScanOnLaunch = p[Keys.AUTO_SCAN] ?: true,
            paletteId = p[Keys.PALETTE_ID] ?: AlexandrinaPalettes.DEFAULT_ID,
            gridColumns = (p[Keys.GRID_COLUMNS] ?: 3).coerceIn(2, 4),
            readerFontId = p[Keys.READER_FONT_ID] ?: FontRegistry.DEFAULT_READER_FONT_ID,
            fontSizeSp = (p[Keys.FONT_SIZE_SP] ?: 19f).coerceIn(12f, 34f),
            lineHeightMultiplier = (p[Keys.LINE_HEIGHT] ?: 1.65f).coerceIn(1.3f, 2.2f),
            justifyText = alignMode == "JUSTIFY",
            textAlignMode = alignMode,
            readerBold = p[Keys.READER_BOLD] ?: false,
            readerItalic = p[Keys.READER_ITALIC] ?: false,
            highlightStyle = p[Keys.HIGHLIGHT_STYLE] ?: "SOFT",
            autoScrollActiveSentence = p[Keys.AUTO_SCROLL] ?: true,
            ttsVoiceName = p[Keys.TTS_VOICE] ?: "",
            showAllVoiceLocales = false,
            speechRate = (p[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.5f),
            speechPitch = (p[Keys.SPEECH_PITCH] ?: 1.0f).coerceIn(0.6f, 1.4f),
            paragraphPauseMs = (p[Keys.PARAGRAPH_PAUSE] ?: 380).coerceIn(0, 1500),
            prosodyMode = p[Keys.PROSODY_MODE] ?: "EXPRESSIVE",
            voiceTimbrePreset = p[Keys.VOICE_TIMBRE_PRESET] ?: "WARM",
            ttsEnginePackage = p[Keys.TTS_ENGINE_PACKAGE] ?: "",
            dialogueVoiceStyle = p[Keys.DIALOGUE_VOICE_STYLE] ?: true,
            ttsDialogueVoiceName = p[Keys.TTS_DIALOGUE_VOICE] ?: "",
            useNetworkVoices = p[Keys.USE_NETWORK_VOICES] ?: true,
            soundWarmth = (p[Keys.SOUND_WARMTH] ?: 0.62f).coerceIn(0f, 1f),
            soundAntiMetallic = (p[Keys.SOUND_ANTI_METALLIC] ?: 0.65f).coerceIn(0f, 1f),
            soundRoomAmbience = (p[Keys.SOUND_ROOM_AMBIENCE] ?: 0.25f).coerceIn(0f, 1f),
            cloudTtsProvider = p[Keys.CLOUD_TTS_PROVIDER] ?: "NONE",
            cloudTtsApiKey = p[Keys.CLOUD_TTS_API_KEY] ?: "",
            readerAlias = p[Keys.READER_ALIAS] ?: "",
            readerContact = p[Keys.READER_CONTACT] ?: "",
            skipSeconds = (p[Keys.SKIP_SECONDS] ?: 15).coerceIn(5, 60),
            autoAdvanceChapter = p[Keys.AUTO_ADVANCE] ?: true,
            autoBackupToFolder = p[Keys.AUTO_BACKUP] ?: true,
            showFileFormatBadge = p[Keys.SHOW_FORMAT_BADGE] ?: false
        )
    }

    val preferencesFlow: Flow<AppPreferences> = appContext.alexandrinaDataStore.data.map(::readPrefs)

    suspend fun current(): AppPreferences = preferencesFlow.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        appContext.alexandrinaDataStore.edit { prefs ->
            val current = readPrefs(prefs)
            val next = transform(current)
            if (next.libraryFolderUri == null) prefs.remove(Keys.FOLDER_URI) else prefs[Keys.FOLDER_URI] = next.libraryFolderUri
            if (next.libraryFolderName == null) prefs.remove(Keys.FOLDER_NAME) else prefs[Keys.FOLDER_NAME] = next.libraryFolderName
            prefs[Keys.AUTO_SCAN] = next.autoScanOnLaunch
            prefs[Keys.PALETTE_ID] = next.paletteId
            prefs[Keys.GRID_COLUMNS] = next.gridColumns.coerceIn(2, 4)
            prefs[Keys.READER_FONT_ID] = next.readerFontId
            prefs[Keys.FONT_SIZE_SP] = next.fontSizeSp.coerceIn(12f, 34f)
            prefs[Keys.LINE_HEIGHT] = next.lineHeightMultiplier.coerceIn(1.3f, 2.2f)
            prefs[Keys.TEXT_ALIGN_MODE] = next.textAlignMode
            prefs[Keys.JUSTIFY_TEXT] = next.textAlignMode == "JUSTIFY"
            prefs[Keys.READER_BOLD] = next.readerBold
            prefs[Keys.READER_ITALIC] = next.readerItalic
            prefs[Keys.HIGHLIGHT_STYLE] = next.highlightStyle
            prefs[Keys.AUTO_SCROLL] = next.autoScrollActiveSentence
            prefs[Keys.TTS_VOICE] = next.ttsVoiceName
            prefs[Keys.SHOW_ALL_VOICES] = false
            prefs[Keys.SPEECH_RATE] = next.speechRate.coerceIn(0.5f, 2.5f)
            prefs[Keys.SPEECH_PITCH] = next.speechPitch.coerceIn(0.6f, 1.4f)
            prefs[Keys.PARAGRAPH_PAUSE] = next.paragraphPauseMs.coerceIn(0, 1500)
            prefs[Keys.PROSODY_MODE] = next.prosodyMode
            prefs[Keys.VOICE_TIMBRE_PRESET] = next.voiceTimbrePreset
            prefs[Keys.TTS_ENGINE_PACKAGE] = next.ttsEnginePackage
            prefs[Keys.DIALOGUE_VOICE_STYLE] = next.dialogueVoiceStyle
            prefs[Keys.TTS_DIALOGUE_VOICE] = next.ttsDialogueVoiceName
            prefs[Keys.USE_NETWORK_VOICES] = next.useNetworkVoices
            prefs[Keys.SOUND_WARMTH] = next.soundWarmth.coerceIn(0f, 1f)
            prefs[Keys.SOUND_ANTI_METALLIC] = next.soundAntiMetallic.coerceIn(0f, 1f)
            prefs[Keys.SOUND_ROOM_AMBIENCE] = next.soundRoomAmbience.coerceIn(0f, 1f)
            prefs[Keys.CLOUD_TTS_PROVIDER] = next.cloudTtsProvider
            prefs[Keys.CLOUD_TTS_API_KEY] = next.cloudTtsApiKey
            prefs[Keys.READER_ALIAS] = next.readerAlias
            prefs[Keys.READER_CONTACT] = next.readerContact
            prefs[Keys.SKIP_SECONDS] = next.skipSeconds.coerceIn(5, 60)
            prefs[Keys.AUTO_ADVANCE] = next.autoAdvanceChapter
            prefs[Keys.AUTO_BACKUP] = next.autoBackupToFolder
            prefs[Keys.SHOW_FORMAT_BADGE] = next.showFileFormatBadge
        }
    }
}
