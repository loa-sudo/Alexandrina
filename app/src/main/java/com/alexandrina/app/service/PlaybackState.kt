package com.alexandrina.app.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.ChapterEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class SleepTimerState {
    data object Off : SleepTimerState()
    data object EndOfChapter : SleepTimerState()
    data class Countdown(val totalMinutes: Int, val endsAtMs: Long) : SleepTimerState()
}

data class DeviceVoiceInfo(
    val name: String,
    val label: String,
    val localeTag: String,
    val isSpanish: Boolean,
    val isOffline: Boolean,
    val displayName: String = name
)

data class TtsEngineOption(
    val packageName: String,
    val label: String,
    val isRecommended: Boolean = false
)

data class PlaybackUiState(
    val currentBook: BookEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val currentChapterIndex: Int = 0,
    val currentSentenceIndex: Int = 0,
    val currentSentenceText: String = "",
    val currentAudioPositionMs: Long = 0L,
    val audioDurationMs: Long = 0L,
    val progressPercent: Float = 0f,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isServiceActive: Boolean = false,
    val statusMessage: String? = null,
    val availableVoices: List<DeviceVoiceInfo> = emptyList(),
    val availableEngines: List<TtsEngineOption> = emptyList(),
    val activeEnginePackage: String = "",
    val isOnline: Boolean = false,
    val usingNetworkVoice: Boolean = false,
    val isDownloadingChapterAudio: Boolean = false,
    val chapterDownloadProgress: Float = 0f,
    val isCurrentChapterCached: Boolean = false,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val sleepRemainingSec: Long? = null
)

object PlaybackStateHolder {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    fun update(transform: (PlaybackUiState) -> PlaybackUiState) {
        _state.value = transform(_state.value)
    }

    fun clearMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }
}

object PlaybackCommandClient {
    const val ACTION_PLAY_BOOK = "com.alexandrina.app.action.PLAY_BOOK"
    const val ACTION_PLAY = "com.alexandrina.app.action.PLAY"
    const val ACTION_TOGGLE_PLAY = "com.alexandrina.app.action.TOGGLE_PLAY"
    const val ACTION_PAUSE = "com.alexandrina.app.action.PAUSE"
    const val ACTION_SKIP_BACK = "com.alexandrina.app.action.SKIP_BACK"
    const val ACTION_SKIP_FORWARD = "com.alexandrina.app.action.SKIP_FORWARD"
    const val ACTION_PREV_CHAPTER = "com.alexandrina.app.action.PREV_CHAPTER"
    const val ACTION_NEXT_CHAPTER = "com.alexandrina.app.action.NEXT_CHAPTER"
    const val ACTION_SEEK_SENTENCE = "com.alexandrina.app.action.SEEK_SENTENCE"
    const val ACTION_SEEK_PERCENT = "com.alexandrina.app.action.SEEK_PERCENT"
    const val ACTION_SET_SLEEP = "com.alexandrina.app.action.SET_SLEEP"
    const val ACTION_PREVIEW_VOICE = "com.alexandrina.app.action.PREVIEW_VOICE"
    const val ACTION_APPLY_TTS_CONFIG = "com.alexandrina.app.action.APPLY_TTS_CONFIG"
    const val ACTION_REFRESH_VOICES = "com.alexandrina.app.action.REFRESH_VOICES"
    const val ACTION_SELECT_ENGINE = "com.alexandrina.app.action.SELECT_ENGINE"
    const val ACTION_CACHE_CURRENT_CHAPTER = "com.alexandrina.app.action.CACHE_CURRENT_CHAPTER"
    const val ACTION_STOP = "com.alexandrina.app.action.STOP"

    const val EXTRA_BOOK_ID = "book_id"
    const val EXTRA_CHAPTER_INDEX = "chapter_index"
    const val EXTRA_SENTENCE_INDEX = "sentence_index"
    const val EXTRA_AUDIO_POS_MS = "audio_pos_ms"
    const val EXTRA_AUTO_PLAY = "auto_play"
    const val EXTRA_PERCENT = "percent"
    const val EXTRA_SLEEP_MODE = "sleep_mode" // OFF, END_OF_CHAPTER, MINUTES
    const val EXTRA_SLEEP_MINUTES = "sleep_minutes"
    const val EXTRA_VOICE_NAME = "voice_name"
    const val EXTRA_ENGINE_PACKAGE = "engine_package"

    private fun dispatch(
        context: Context,
        action: String,
        useForeground: Boolean = false,
        requireActiveService: Boolean = false,
        extras: Intent.() -> Unit = {}
    ) {
        if (requireActiveService && !PlaybackStateHolder.state.value.isServiceActive) {
            return
        }
        val intent = Intent(context, AlexandrinaPlaybackService::class.java).apply {
            this.action = action
            extras()
        }
        try {
            if (useForeground) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        } catch (_: Exception) {
            if (!useForeground) {
                // Only fall back to regular start if caller isn't expecting foreground promise
                runCatching { context.startService(intent) }
            }
        }
    }

    fun openBook(
        context: Context,
        bookId: String,
        chapterIndex: Int? = null,
        sentenceIndex: Int? = null,
        audioPosMs: Long? = null,
        autoPlay: Boolean = false
    ) {
        // Silent reading (autoPlay == false) must NEVER promote or start a foreground service.
        if (!autoPlay) {
            if (!PlaybackStateHolder.state.value.isServiceActive) return
            dispatch(context, ACTION_PLAY_BOOK, useForeground = false, requireActiveService = true) {
                putExtra(EXTRA_BOOK_ID, bookId)
                chapterIndex?.let { putExtra(EXTRA_CHAPTER_INDEX, it) }
                sentenceIndex?.let { putExtra(EXTRA_SENTENCE_INDEX, it) }
                audioPosMs?.let { putExtra(EXTRA_AUDIO_POS_MS, it) }
                putExtra(EXTRA_AUTO_PLAY, false)
            }
            return
        }
        dispatch(context, ACTION_PLAY_BOOK, useForeground = true) {
            putExtra(EXTRA_BOOK_ID, bookId)
            chapterIndex?.let { putExtra(EXTRA_CHAPTER_INDEX, it) }
            sentenceIndex?.let { putExtra(EXTRA_SENTENCE_INDEX, it) }
            audioPosMs?.let { putExtra(EXTRA_AUDIO_POS_MS, it) }
            putExtra(EXTRA_AUTO_PLAY, true)
        }
    }

    fun play(context: Context) {
        val currentBookId = PlaybackStateHolder.state.value.currentBook?.id
        if (PlaybackStateHolder.state.value.isServiceActive) {
            dispatch(context, ACTION_PLAY, useForeground = true)
        } else if (currentBookId != null) {
            openBook(context, currentBookId, autoPlay = true)
        }
    }

    fun togglePlay(context: Context) {
        val st = PlaybackStateHolder.state.value
        if (st.isPlaying) {
            dispatch(context, ACTION_PAUSE, useForeground = false, requireActiveService = true)
        } else {
            play(context)
        }
    }

    fun pause(context: Context) =
        dispatch(context, ACTION_PAUSE, useForeground = false, requireActiveService = true)

    fun skipBack(context: Context) =
        dispatch(context, ACTION_SKIP_BACK, useForeground = false, requireActiveService = true)

    fun skipForward(context: Context) =
        dispatch(context, ACTION_SKIP_FORWARD, useForeground = false, requireActiveService = true)

    fun prevChapter(context: Context) =
        dispatch(context, ACTION_PREV_CHAPTER, useForeground = false, requireActiveService = true)

    fun nextChapter(context: Context) =
        dispatch(context, ACTION_NEXT_CHAPTER, useForeground = false, requireActiveService = true)

    fun seekSentence(
        context: Context,
        chapterIndex: Int,
        sentenceIndex: Int,
        autoPlay: Boolean = false
    ) {
        if (!autoPlay && !PlaybackStateHolder.state.value.isServiceActive) return
        dispatch(
            context,
            ACTION_SEEK_SENTENCE,
            useForeground = autoPlay && !PlaybackStateHolder.state.value.isPlaying,
            requireActiveService = !autoPlay
        ) {
            putExtra(EXTRA_CHAPTER_INDEX, chapterIndex)
            putExtra(EXTRA_SENTENCE_INDEX, sentenceIndex)
            putExtra(EXTRA_AUTO_PLAY, autoPlay)
        }
    }

    fun seekPercent(context: Context, percent: Float) {
        dispatch(context, ACTION_SEEK_PERCENT, useForeground = false, requireActiveService = true) {
            putExtra(EXTRA_PERCENT, percent)
        }
    }

    fun setSleepTimer(context: Context, mode: String, minutes: Int = 0) {
        dispatch(context, ACTION_SET_SLEEP, useForeground = false, requireActiveService = true) {
            putExtra(EXTRA_SLEEP_MODE, mode)
            putExtra(EXTRA_SLEEP_MINUTES, minutes)
        }
    }

    fun previewVoice(context: Context, voiceName: String) {
        // App is always in the foreground when tapping preview; avoid foreground service crash!
        dispatch(context, ACTION_PREVIEW_VOICE, useForeground = false) {
            putExtra(EXTRA_VOICE_NAME, voiceName)
        }
    }

    fun applyTtsConfig(context: Context) =
        dispatch(context, ACTION_APPLY_TTS_CONFIG, useForeground = false, requireActiveService = true)

    fun refreshVoices(context: Context) =
        dispatch(context, ACTION_REFRESH_VOICES, useForeground = false)

    fun selectTtsEngine(context: Context, packageName: String) =
        dispatch(context, ACTION_SELECT_ENGINE, useForeground = false) {
            putExtra(EXTRA_ENGINE_PACKAGE, packageName)
        }

    fun cacheCurrentChapter(context: Context, bookId: String, chapterIndex: Int) =
        dispatch(context, ACTION_CACHE_CURRENT_CHAPTER, useForeground = false) {
            putExtra(EXTRA_BOOK_ID, bookId)
            putExtra(EXTRA_CHAPTER_INDEX, chapterIndex)
        }

    fun stop(context: Context) =
        dispatch(context, ACTION_STOP, useForeground = false, requireActiveService = true)
}
