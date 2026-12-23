package com.alexandrina.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.AudioAttributes as M3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.alexandrina.app.MainActivity
import com.alexandrina.app.R
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.data.db.AlexandrinaDatabase
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.data.db.ListeningHistoryEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.data.prefs.AppPreferencesRepository
import com.alexandrina.app.parsers.BookImportEngine
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.parsers.SentenceSpan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class AlexandrinaPlaybackService : Service(), TextToSpeech.OnInitListener {

    companion object {
        private const val CHANNEL_ID = "alexandrina_playback_channel"
        private const val NOTIFICATION_ID = 4041
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var db: AlexandrinaDatabase
    private lateinit var prefsRepo: AppPreferencesRepository
    private lateinit var backupManager: BackupManager
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSessionCompat

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var exoPlayer: ExoPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    private val json = Json { ignoreUnknownKeys = true }
    private val utteranceToken = AtomicLong(0L)
    private var advanceJob: Job? = null
    private var audioTickerJob: Job? = null
    private var sleepTickerJob: Job? = null
    private var lastBackupAtMs = 0L

    private var currentPrefs: AppPreferences = AppPreferences()
    private var currentBook: BookEntity? = null
    private var currentChapters: List<ChapterEntity> = emptyList()
    private var currentSpans: List<SentenceSpan> = emptyList()
    private var currentChapterIdx = 0
    private var currentSentenceIdx = 0
    private var isPlaying = false
    private var pendingAutoPlayAfterTts = false
    private var sessionStartMs: Long? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pausePlayback(recordHistory = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPlaying) {
                    resumeOnFocusGain = true
                    pausePlayback(recordHistory = false)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePlayback()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = AlexandrinaDatabase.getInstance(applicationContext)
        prefsRepo = AppPreferencesRepository(applicationContext)
        backupManager = BackupManager(applicationContext, db, prefsRepo)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        createNotificationChannel()
        initMediaSession()
        initWakeLock()
        initTts()

        serviceScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                currentPrefs = prefs
                exoPlayer?.playbackParameters = PlaybackParameters(prefs.speechRate, prefs.speechPitch)
            }
        }
    }

    private fun initWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alexandrina::PlaybackWakeLock").apply {
            setReferenceCounted(false)
        }
    }

    private fun initTts() {
        tts = TextToSpeech(applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    val tokenStr = utteranceToken.get().toString()
                    if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                        serviceScope.launch { handleSentenceFinished() }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    val tokenStr = utteranceToken.get().toString()
                    if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                        serviceScope.launch { handleSentenceFinished() }
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    val tokenStr = utteranceToken.get().toString()
                    if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                        serviceScope.launch { handleSentenceFinished() }
                    }
                }
            })
            refreshDeviceVoices()
            if (pendingAutoPlayAfterTts && isPlaying) {
                pendingAutoPlayAfterTts = false
                speakCurrentSentence()
            }
        } else {
            ttsReady = false
            PlaybackStateHolder.update {
                it.copy(statusMessage = "No se pudo inicializar el motor de voz del teléfono.")
            }
        }
    }

    private fun refreshDeviceVoices() {
        val engine = tts ?: return
        val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val mapped = voices.map { v ->
            val locale = v.locale ?: Locale.getDefault()
            val isSpanish = locale.language.equals("es", ignoreCase = true)
            val prettyLocale = locale.getDisplayName(Locale("es")).replaceFirstChar { it.uppercase() }
            DeviceVoiceInfo(
                name = v.name,
                label = "${prettyLocale}${if (!v.isNetworkConnectionRequired) " · local" else " · red"}",
                localeTag = locale.toLanguageTag(),
                isSpanish = isSpanish,
                isOffline = !v.isNetworkConnectionRequired
            )
        }.sortedWith(
            compareByDescending<DeviceVoiceInfo> { it.isSpanish }
                .thenByDescending { it.isOffline }
                .thenBy { it.label }
                .thenBy { it.name }
        )
        PlaybackStateHolder.update { it.copy(availableVoices = mapped) }
    }

    private fun selectVoice(preferredName: String, bookLang: String): Voice? {
        val engine = tts ?: return null
        val list = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (list.isEmpty()) return null
        if (preferredName.isNotBlank()) {
            list.firstOrNull { it.name == preferredName }?.let { return it }
        }
        val langPrefix = bookLang.lowercase().take(2)
        list.firstOrNull { it.locale.language.equals(langPrefix, true) && !it.isNetworkConnectionRequired }
            ?.let { return it }
        list.firstOrNull { it.locale.language.equals(langPrefix, true) }?.let { return it }
        list.firstOrNull { it.locale.language.equals("es", true) }?.let { return it }
        return list.firstOrNull()
    }

    private fun initMediaSession() {
        val launchIntent = Intent(this, MainActivity::class.java)
        val contentPending = PendingIntent.getActivity(
            this, 0, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSessionCompat(this, "AlexandrinaSession").apply {
            setSessionActivity(contentPending)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback(recordHistory = true)
                override fun onStop() = stopAndClear()
                override fun onRewind() = skipBySeconds(-currentPrefs.skipSeconds)
                override fun onFastForward() = skipBySeconds(currentPrefs.skipSeconds)
                override fun onSkipToPrevious() = switchChapter(-1)
                override fun onSkipToNext() = switchChapter(1)
                override fun onSeekTo(pos: Long) {
                    val book = currentBook ?: return
                    if (book.format == "AUDIO") {
                        exoPlayer?.seekTo(pos.coerceAtLeast(0L))
                    }
                }
            })
            isActive = true
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_playback),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_playback_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        val action = intent?.action ?: return START_STICKY

        when (action) {
            PlaybackCommandClient.ACTION_PLAY_BOOK -> {
                val bookId = intent.getStringExtra(PlaybackCommandClient.EXTRA_BOOK_ID) ?: return START_STICKY
                val chOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX))
                    intent.getIntExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX, 0) else null
                val sentOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX))
                    intent.getIntExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX, 0) else null
                val audioOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_AUDIO_POS_MS))
                    intent.getLongExtra(PlaybackCommandClient.EXTRA_AUDIO_POS_MS, 0L) else null
                val autoPlay = intent.getBooleanExtra(PlaybackCommandClient.EXTRA_AUTO_PLAY, false)
                serviceScope.launch {
                    loadAndPrepareBook(bookId, chOverride, sentOverride, audioOverride, autoPlay)
                }
            }
            PlaybackCommandClient.ACTION_TOGGLE_PLAY -> {
                if (isPlaying) pausePlayback(true) else resumePlayback()
            }
            PlaybackCommandClient.ACTION_PAUSE -> pausePlayback(true)
            PlaybackCommandClient.ACTION_SKIP_BACK -> skipBySeconds(-currentPrefs.skipSeconds)
            PlaybackCommandClient.ACTION_SKIP_FORWARD -> skipBySeconds(currentPrefs.skipSeconds)
            PlaybackCommandClient.ACTION_PREV_CHAPTER -> switchChapter(-1)
            PlaybackCommandClient.ACTION_NEXT_CHAPTER -> switchChapter(1)
            PlaybackCommandClient.ACTION_SEEK_SENTENCE -> {
                val chIdx = intent.getIntExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX, currentChapterIdx)
                val sIdx = intent.getIntExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX, currentSentenceIdx)
                val autoPlay = intent.getBooleanExtra(PlaybackCommandClient.EXTRA_AUTO_PLAY, true)
                serviceScope.launch { seekToChapterAndSentence(chIdx, sIdx, autoPlay) }
            }
            PlaybackCommandClient.ACTION_SEEK_PERCENT -> {
                val pct = intent.getFloatExtra(PlaybackCommandClient.EXTRA_PERCENT, 0f)
                serviceScope.launch { seekByPercent(pct) }
            }
            PlaybackCommandClient.ACTION_SET_SLEEP -> {
                val mode = intent.getStringExtra(PlaybackCommandClient.EXTRA_SLEEP_MODE) ?: "OFF"
                val minutes = intent.getIntExtra(PlaybackCommandClient.EXTRA_SLEEP_MINUTES, 0)
                applySleepTimer(mode, minutes)
            }
            PlaybackCommandClient.ACTION_PREVIEW_VOICE -> {
                val voiceName = intent.getStringExtra(PlaybackCommandClient.EXTRA_VOICE_NAME).orEmpty()
                previewVoice(voiceName)
            }
            PlaybackCommandClient.ACTION_APPLY_TTS_CONFIG -> {
                if (isPlaying && currentBook?.format != "AUDIO") {
                    speakCurrentSentence()
                }
            }
            PlaybackCommandClient.ACTION_REFRESH_VOICES -> refreshDeviceVoices()
            PlaybackCommandClient.ACTION_STOP -> stopAndClear()
        }
        return START_STICKY
    }

    private suspend fun loadAndPrepareBook(
        bookId: String,
        chOverride: Int?,
        sentOverride: Int?,
        audioOverride: Long?,
        autoPlay: Boolean
    ) {
        val prevBook = currentBook
        if (isPlaying && prevBook?.id != bookId) {
            pausePlayback(recordHistory = true)
        }

        PlaybackStateHolder.update { it.copy(isLoading = true, statusMessage = null) }
        var book = withContext(Dispatchers.IO) { db.bookDao().getById(bookId) }
        if (book == null) {
            PlaybackStateHolder.update { it.copy(isLoading = false, statusMessage = "Libro no encontrado.") }
            return
        }

        if (!book.isParsed) {
            PlaybackStateHolder.update { it.copy(statusMessage = "Preparando capítulos…") }
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val (updated, chs) = BookImportEngine.parseFullBook(applicationContext, book!!) { msg ->
                        PlaybackStateHolder.update { st -> st.copy(statusMessage = msg) }
                    }
                    db.bookDao().upsert(updated)
                    db.chapterDao().deleteForBook(updated.id)
                    db.chapterDao().upsertAll(chs)
                    updated to chs
                }
            }
            if (parsed.isFailure) {
                val err = parsed.exceptionOrNull()?.message ?: "Error al abrir el libro"
                PlaybackStateHolder.update { it.copy(isLoading = false, statusMessage = err) }
                return
            }
            book = parsed.getOrThrow().first
        }

        val chapters = withContext(Dispatchers.IO) { db.chapterDao().getForBook(book.id) }
        currentBook = book
        currentChapters = chapters

        val targetCh = (chOverride ?: book.currentChapterIndex).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val targetSent = sentOverride ?: if (chOverride != null) 0 else book.currentSentenceIndex
        val targetAudio = audioOverride ?: book.currentAudioPositionMs

        currentChapterIdx = targetCh
        currentSentenceIdx = targetSent

        if (book.format == "AUDIO") {
            currentSpans = emptyList()
            prepareExoPlayer(book, targetAudio, autoPlay)
        } else {
            exoPlayer?.pause()
            audioTickerJob?.cancel()
            loadChapterSpans(targetCh)
            currentSentenceIdx = targetSent.coerceIn(0, (currentSpans.size - 1).coerceAtLeast(0))
            emitState(isLoading = false)
            if (autoPlay) resumePlayback() else persistProgress(extraSec = 0L)
        }
    }

    private fun prepareExoPlayer(book: BookEntity, positionMs: Long, autoPlay: Boolean) {
        if (exoPlayer == null) {
            val attrs = M3AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build()
            exoPlayer = ExoPlayer.Builder(applicationContext)
                .setAudioAttributes(attrs, true)
                .build().apply {
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) {
                                serviceScope.launch {
                                    this@AlexandrinaPlaybackService.isPlaying = false
                                    persistProgress(completedChapter = true)
                                    commitHistory(completedChapter = true)
                                    releaseWakeLock()
                                    emitState(isLoading = false)
                                    updateNotificationAndSession()
                                }
                            } else if (state == Player.STATE_READY) {
                                val dur = duration.coerceAtLeast(0L)
                                currentBook = currentBook?.copy(audioDurationMs = dur)
                                emitState(isLoading = false)
                            }
                        }

                        override fun onIsPlayingChanged(playing: Boolean) {
                            this@AlexandrinaPlaybackService.isPlaying = playing
                            if (playing) {
                                acquireWakeLock()
                                startAudioTicker()
                            } else {
                                releaseWakeLock()
                                audioTickerJob?.cancel()
                            }
                            emitState(isLoading = false)
                            updateNotificationAndSession()
                        }
                    })
                }
        }
        val player = exoPlayer!!
        player.setMediaItem(MediaItem.fromUri(Uri.parse(book.sourceUri)))
        player.playbackParameters = PlaybackParameters(currentPrefs.speechRate, currentPrefs.speechPitch)
        player.prepare()
        if (positionMs > 0L) player.seekTo(positionMs)
        emitState(isLoading = false)
        if (autoPlay) {
            requestFocus()
            sessionStartMs = System.currentTimeMillis()
            player.play()
            promoteForeground()
        }
    }

    private fun startAudioTicker() {
        audioTickerJob?.cancel()
        audioTickerJob = serviceScope.launch {
            var tick = 0
            while (isPlaying && currentBook?.format == "AUDIO") {
                val player = exoPlayer ?: break
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(currentBook?.audioDurationMs ?: 0L)
                val chIdx = currentChapters.indexOfLast { pos >= it.audioStartMs }.coerceAtLeast(0)
                currentChapterIdx = chIdx
                val pct = if (dur > 0) ((pos.toFloat() / dur) * 100f).coerceIn(0f, 100f) else 0f
                currentBook = currentBook?.copy(
                    currentAudioPositionMs = pos,
                    audioDurationMs = dur,
                    currentChapterIndex = chIdx,
                    progressPercent = pct
                )
                emitState(isLoading = false)
                updateNotificationAndSession()
                if (++tick % 5 == 0) {
                    persistProgress()
                }
                delay(1000L)
            }
        }
    }

    private fun loadChapterSpans(chapterIndex: Int) {
        val ch = currentChapters.getOrNull(chapterIndex) ?: run {
            currentSpans = emptyList()
            return
        }
        val paragraphs = runCatching { json.decodeFromString<List<String>>(ch.paragraphsJson) }
            .getOrDefault(emptyList())
        currentSpans = SentenceSegmenter.buildChapterSpans(paragraphs)
    }

    private fun resumePlayback() {
        val book = currentBook ?: return
        requestFocus()
        if (sessionStartMs == null) sessionStartMs = System.currentTimeMillis()
        isPlaying = true
        acquireWakeLock()
        promoteForeground()

        if (book.format == "AUDIO") {
            exoPlayer?.playbackParameters = PlaybackParameters(currentPrefs.speechRate, currentPrefs.speechPitch)
            exoPlayer?.play()
        } else {
            if (!ttsReady) {
                pendingAutoPlayAfterTts = true
                emitState(statusMessage = "Iniciando motor de voz…")
            } else {
                speakCurrentSentence()
            }
        }
        emitState(isLoading = false)
        updateNotificationAndSession()
    }

    private fun speakCurrentSentence() {
        val engine = tts ?: return
        val book = currentBook ?: return
        if (currentSpans.isEmpty()) return

        currentSentenceIdx = currentSentenceIdx.coerceIn(0, currentSpans.lastIndex)
        val span = currentSpans[currentSentenceIdx]
        val token = utteranceToken.incrementAndGet()
        val uttId = "$token:${currentChapterIdx}:${currentSentenceIdx}"

        val voice = selectVoice(currentPrefs.ttsVoiceName, book.language)
        if (voice != null) {
            runCatching { engine.voice = voice }
        } else {
            runCatching { engine.language = Locale("es", "ES") }
        }
        engine.setSpeechRate(currentPrefs.speechRate)
        engine.setPitch(currentPrefs.speechPitch)
        engine.speak(span.text, TextToSpeech.QUEUE_FLUSH, null, uttId)

        if (currentSentenceIdx % 3 == 0 || currentSentenceIdx == 0 || currentSentenceIdx == currentSpans.lastIndex) {
            serviceScope.launch { persistProgress() }
        }
        emitState(isLoading = false)
        updateNotificationAndSession()
    }

    private suspend fun handleSentenceFinished() {
        if (!isPlaying || currentBook?.format == "AUDIO") return
        val prevSpan = currentSpans.getOrNull(currentSentenceIdx)
        val nextIdx = currentSentenceIdx + 1

        if (nextIdx < currentSpans.size) {
            val nextSpan = currentSpans[nextIdx]
            val sameParagraph = prevSpan?.paragraphIndex == nextSpan.paragraphIndex
            val pauseMs = if (sameParagraph) 20L else currentPrefs.paragraphPauseMs.toLong()
            currentSentenceIdx = nextIdx
            advanceJob?.cancel()
            advanceJob = serviceScope.launch {
                if (pauseMs > 0) delay(pauseMs)
                if (isPlaying) speakCurrentSentence()
            }
        } else {
            // Chapter completed!
            persistProgress(completedChapter = true)
            commitHistory(completedChapter = true)

            if (PlaybackStateHolder.state.value.sleepTimer is SleepTimerState.EndOfChapter) {
                PlaybackStateHolder.update {
                    it.copy(
                        sleepTimer = SleepTimerState.Off,
                        sleepRemainingSec = null,
                        statusMessage = "Pausa al terminar el capítulo."
                    )
                }
                pausePlayback(recordHistory = false)
                return
            }

            if (currentPrefs.autoAdvanceChapter && currentChapterIdx + 1 < currentChapters.size) {
                currentChapterIdx += 1
                currentSentenceIdx = 0
                loadChapterSpans(currentChapterIdx)
                persistProgress()
                emitState(statusMessage = "Siguiente: ${currentChapters.getOrNull(currentChapterIdx)?.title.orEmpty()}")
                speakCurrentSentence()
            } else {
                pausePlayback(recordHistory = false)
                PlaybackStateHolder.update { it.copy(statusMessage = "¡Has terminado este libro!") }
            }
        }
    }

    private fun pausePlayback(recordHistory: Boolean) {
        utteranceToken.incrementAndGet()
        advanceJob?.cancel()
        audioTickerJob?.cancel()
        runCatching { tts?.stop() }
        exoPlayer?.pause()
        isPlaying = false
        releaseWakeLock()
        abandonFocus()
        serviceScope.launch {
            persistProgress()
            if (recordHistory) commitHistory(completedChapter = false)
            maybeAutoBackup()
        }
        emitState(isLoading = false)
        updateNotificationAndSession()
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    private fun stopAndClear() {
        pausePlayback(recordHistory = true)
        sleepTickerJob?.cancel()
        PlaybackStateHolder.update {
            PlaybackUiState(availableVoices = it.availableVoices)
        }
        currentBook = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun skipBySeconds(deltaSec: Int) {
        val book = currentBook ?: return
        if (book.format == "AUDIO") {
            val player = exoPlayer ?: return
            val next = (player.currentPosition + deltaSec * 1000L).coerceIn(0L, player.duration.coerceAtLeast(0L))
            player.seekTo(next)
            currentBook = book.copy(currentAudioPositionMs = next)
            emitState(isLoading = false)
            serviceScope.launch { persistProgress() }
            return
        }

        if (currentSpans.isEmpty()) return
        val wordsPerSec = (152f * currentPrefs.speechRate.coerceAtLeast(0.5f)) / 60f
        val targetWords = kotlin.math.abs(deltaSec) * wordsPerSec
        var idx = currentSentenceIdx
        var acc = 0
        if (deltaSec > 0) {
            while (idx < currentSpans.lastIndex && acc < targetWords) {
                acc += SentenceSegmenter.countWords(currentSpans[idx].text).coerceAtLeast(4)
                idx++
            }
        } else {
            while (idx > 0 && acc < targetWords) {
                idx--
                acc += SentenceSegmenter.countWords(currentSpans[idx].text).coerceAtLeast(4)
            }
        }
        currentSentenceIdx = idx
        if (isPlaying) speakCurrentSentence() else {
            serviceScope.launch { persistProgress() }
            emitState(isLoading = false)
        }
    }

    private fun switchChapter(delta: Int) {
        val book = currentBook ?: return
        val target = (currentChapterIdx + delta).coerceIn(0, (currentChapters.size - 1).coerceAtLeast(0))
        if (target == currentChapterIdx && delta != 0) return
        if (book.format == "AUDIO") {
            val ch = currentChapters.getOrNull(target) ?: return
            exoPlayer?.seekTo(ch.audioStartMs)
            currentChapterIdx = target
            emitState(isLoading = false)
            return
        }
        serviceScope.launch {
            seekToChapterAndSentence(target, 0, autoPlay = isPlaying)
        }
    }

    private suspend fun seekToChapterAndSentence(chapterIdx: Int, sentenceIdx: Int, autoPlay: Boolean) {
        if (currentChapters.isEmpty()) return
        val targetCh = chapterIdx.coerceIn(0, currentChapters.lastIndex)
        if (targetCh != currentChapterIdx || currentSpans.isEmpty()) {
            currentChapterIdx = targetCh
            loadChapterSpans(targetCh)
        }
        currentSentenceIdx = sentenceIdx.coerceIn(0, (currentSpans.size - 1).coerceAtLeast(0))
        persistProgress()
        emitState(isLoading = false)
        if (autoPlay) {
            resumePlayback()
        } else {
            updateNotificationAndSession()
        }
    }

    private suspend fun seekByPercent(percent: Float) {
        val book = currentBook ?: return
        val clamped = percent.coerceIn(0f, 99.9f)
        if (book.format == "AUDIO") {
            val dur = exoPlayer?.duration?.takeIf { it > 0L } ?: book.audioDurationMs
            if (dur > 0L) {
                val targetPos = ((clamped / 100f) * dur).toLong()
                exoPlayer?.seekTo(targetPos)
                currentBook = book.copy(currentAudioPositionMs = targetPos, progressPercent = clamped)
                persistProgress()
                emitState(isLoading = false)
            }
            return
        }
        if (currentChapters.isEmpty()) return
        val totalWords = currentChapters.sumOf { it.wordCount.coerceAtLeast(1) }.toFloat()
        val targetWord = (clamped / 100f) * totalWords
        var acc = 0f
        var tCh = 0
        var tSent = 0
        for (i in currentChapters.indices) {
            val w = currentChapters[i].wordCount.coerceAtLeast(1).toFloat()
            if (acc + w >= targetWord || i == currentChapters.lastIndex) {
                tCh = i
                val frac = ((targetWord - acc) / w).coerceIn(0f, 0.99f)
                tSent = (frac * currentChapters[i].sentenceCount.coerceAtLeast(1)).toInt()
                break
            }
            acc += w
        }
        seekToChapterAndSentence(tCh, tSent, autoPlay = isPlaying)
    }

    private fun applySleepTimer(mode: String, minutes: Int) {
        sleepTickerJob?.cancel()
        when (mode) {
            "END_OF_CHAPTER" -> {
                PlaybackStateHolder.update {
                    it.copy(
                        sleepTimer = SleepTimerState.EndOfChapter,
                        sleepRemainingSec = null,
                        statusMessage = "Se pausará al terminar este capítulo."
                    )
                }
            }
            "MINUTES" -> {
                val endsAt = System.currentTimeMillis() + minutes * 60_000L
                PlaybackStateHolder.update {
                    it.copy(
                        sleepTimer = SleepTimerState.Countdown(minutes, endsAt),
                        sleepRemainingSec = (minutes * 60).toLong(),
                        statusMessage = "Temporizador activo: $minutes min."
                    )
                }
                sleepTickerJob = serviceScope.launch {
                    while (true) {
                        val rem = ((endsAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                        PlaybackStateHolder.update { it.copy(sleepRemainingSec = rem) }
                        if (rem <= 0L) {
                            PlaybackStateHolder.update {
                                it.copy(
                                    sleepTimer = SleepTimerState.Off,
                                    sleepRemainingSec = null,
                                    statusMessage = "Temporizador finalizado."
                                )
                            }
                            pausePlayback(recordHistory = true)
                            break
                        }
                        delay(1000L)
                    }
                }
            }
            else -> {
                PlaybackStateHolder.update {
                    it.copy(sleepTimer = SleepTimerState.Off, sleepRemainingSec = null)
                }
            }
        }
    }

    private fun previewVoice(voiceName: String) {
        if (!ttsReady) return
        val engine = tts ?: return
        val v = selectVoice(voiceName, "es")
        if (v != null) runCatching { engine.voice = v }
        engine.setSpeechRate(currentPrefs.speechRate)
        engine.setPitch(currentPrefs.speechPitch)
        engine.speak(
            "Hola. Así suena esta voz al leer tus libros en Alexandrina.",
            TextToSpeech.QUEUE_FLUSH,
            null,
            "preview_${System.currentTimeMillis()}"
        )
    }

    private suspend fun persistProgress(completedChapter: Boolean = false, extraSec: Long = 0L) {
        val book = currentBook ?: return
        val chWordCounts = currentChapters.map { it.wordCount }
        val chSentCounts = currentChapters.map { it.sentenceCount }
        val audioPos = if (book.format == "AUDIO") exoPlayer?.currentPosition ?: book.currentAudioPositionMs else 0L
        val audioDur = if (book.format == "AUDIO") exoPlayer?.duration?.takeIf { it > 0 } ?: book.audioDurationMs else 0L

        val pct = SentenceSegmenter.computeBookProgressPercent(
            chapterWordCounts = chWordCounts,
            chapterSentenceCounts = chSentCounts,
            currentChapterIndex = currentChapterIdx,
            currentSentenceIndex = currentSentenceIdx,
            audioDurationMs = audioDur,
            audioPositionMs = audioPos
        )
        val now = System.currentTimeMillis()
        currentBook = book.copy(
            currentChapterIndex = currentChapterIdx,
            currentSentenceIndex = currentSentenceIdx,
            currentAudioPositionMs = audioPos,
            audioDurationMs = audioDur,
            progressPercent = pct,
            listenedSeconds = book.listenedSeconds + extraSec,
            lastOpenedAt = now
        )

        withContext(Dispatchers.IO) {
            db.bookDao().updateProgress(
                bookId = book.id,
                chapterIndex = currentChapterIdx,
                sentenceIndex = currentSentenceIdx,
                audioPositionMs = audioPos,
                progressPercent = pct,
                extraSec = extraSec,
                lastOpenedAt = now
            )
            currentChapters.getOrNull(currentChapterIdx)?.let { ch ->
                val chProgress = when {
                    completedChapter -> 1f
                    book.format == "AUDIO" && audioDur > 0L -> (audioPos.toFloat() / audioDur).coerceIn(0f, 1f)
                    else -> (currentSentenceIdx.toFloat() / ch.sentenceCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                }
                db.chapterDao().updateChapterProgress(
                    bookId = book.id,
                    chapterIndex = currentChapterIdx,
                    sentenceIndex = currentSentenceIdx,
                    progress = chProgress,
                    completed = completedChapter || chProgress >= 0.985f
                )
            }
            currentChapters = db.chapterDao().getForBook(book.id)
        }
    }

    private suspend fun commitHistory(completedChapter: Boolean) {
        val book = currentBook ?: return
        val start = sessionStartMs
        val elapsed = if (start != null) ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L) else 0L
        sessionStartMs = null
        if (elapsed < 4L && !completedChapter) return

        val ch = currentChapters.getOrNull(currentChapterIdx)
        val entry = ListeningHistoryEntity(
            id = "hist_${UUID.randomUUID()}",
            bookId = book.id,
            bookTitle = book.title,
            bookAuthor = book.author,
            bookFormat = book.format,
            coverPath = book.coverPath,
            coverSeed = book.coverSeed,
            chapterIndex = currentChapterIdx,
            chapterTitle = ch?.title ?: "Capítulo ${currentChapterIdx + 1}",
            sentenceIndex = currentSentenceIdx,
            audioPositionMs = book.currentAudioPositionMs,
            progressPercent = book.progressPercent,
            durationSec = elapsed,
            completedChapter = completedChapter,
            timestamp = System.currentTimeMillis()
        )
        withContext(Dispatchers.IO) {
            db.historyDao().upsert(entry)
        }
        persistProgress(completedChapter = completedChapter, extraSec = elapsed)
    }

    private suspend fun maybeAutoBackup() {
        val now = System.currentTimeMillis()
        if (now - lastBackupAtMs < 60_000L) return
        lastBackupAtMs = now
        runCatching { backupManager.autoBackupToFolderIfEnabled() }
    }

    private fun emitState(isLoading: Boolean = false, statusMessage: String? = null) {
        val book = currentBook
        val chWordCounts = currentChapters.map { it.wordCount }
        val chSentCounts = currentChapters.map { it.sentenceCount }
        val audioPos = if (book?.format == "AUDIO") exoPlayer?.currentPosition ?: book.currentAudioPositionMs else 0L
        val audioDur = if (book?.format == "AUDIO") exoPlayer?.duration?.takeIf { it > 0 } ?: book.audioDurationMs else 0L
        val pct = if (book != null) {
            SentenceSegmenter.computeBookProgressPercent(
                chWordCounts, chSentCounts, currentChapterIdx, currentSentenceIdx, audioDur, audioPos
            )
        } else 0f

        PlaybackStateHolder.update { prev ->
            prev.copy(
                currentBook = book?.copy(progressPercent = pct, currentChapterIndex = currentChapterIdx, currentSentenceIndex = currentSentenceIdx),
                chapters = currentChapters,
                currentChapterIndex = currentChapterIdx,
                currentSentenceIndex = currentSentenceIdx,
                currentSentenceText = currentSpans.getOrNull(currentSentenceIdx)?.text.orEmpty(),
                currentAudioPositionMs = audioPos,
                audioDurationMs = audioDur,
                progressPercent = pct,
                isPlaying = isPlaying,
                isLoading = isLoading,
                statusMessage = statusMessage ?: prev.statusMessage
            )
        }
    }

    private fun promoteForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotificationAndSession() {
        val book = currentBook ?: return
        val chTitle = currentChapters.getOrNull(currentChapterIdx)?.title ?: book.title
        val coverBmp = book.coverPath?.let { path ->
            runCatching { if (File(path).exists()) BitmapFactory.decodeFile(path) else null }.getOrNull()
        }

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, chTitle)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, book.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, book.author)
            .apply {
                if (coverBmp != null) putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, coverBmp)
                if (book.audioDurationMs > 0L) putLong(MediaMetadataCompat.METADATA_KEY_DURATION, book.audioDurationMs)
            }
            .build()
        mediaSession.setMetadata(metadata)

        val pbState = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_REWIND or
                    PlaybackStateCompat.ACTION_FAST_FORWARD or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_STOP
            )
            .setState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                if (book.format == "AUDIO") book.currentAudioPositionMs else currentSentenceIdx.toLong(),
                currentPrefs.speechRate
            )
            .build()
        mediaSession.setPlaybackState(pbState)

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val book = currentBook
        val chTitle = currentChapters.getOrNull(currentChapterIdx)?.title ?: book?.title ?: "Alexandrina"
        val pctLabel = SentenceSegmenter.formatPercent(book?.progressPercent ?: 0f)
        val contentIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionPi(reqCode: Int, action: String): PendingIntent =
            PendingIntent.getService(
                this,
                reqCode,
                Intent(this, AlexandrinaPlaybackService::class.java).apply { this.action = action },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        val coverBmp = book?.coverPath?.let { path ->
            runCatching { if (File(path).exists()) BitmapFactory.decodeFile(path) else null }.getOrNull()
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alexandrina)
            .setContentTitle(book?.title ?: "Alexandrina")
            .setContentText("$chTitle · $pctLabel")
            .setLargeIcon(coverBmp)
            .setContentIntent(contentIntent)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                android.R.drawable.ic_media_rew,
                "-${currentPrefs.skipSeconds}s",
                actionPi(2, PlaybackCommandClient.ACTION_SKIP_BACK)
            )
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) "Pausar" else "Reproducir",
                actionPi(3, PlaybackCommandClient.ACTION_TOGGLE_PLAY)
            )
            .addAction(
                android.R.drawable.ic_media_ff,
                "+${currentPrefs.skipSeconds}s",
                actionPi(4, PlaybackCommandClient.ACTION_SKIP_FORWARD)
            )
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun requestFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        audioFocusRequest = req
        audioManager.requestAudioFocus(req)
    }

    private fun abandonFocus() {
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        serviceScope.launch {
            persistProgress()
            maybeAutoBackup()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        utteranceToken.incrementAndGet()
        advanceJob?.cancel()
        audioTickerJob?.cancel()
        sleepTickerJob?.cancel()
        runCatching { tts?.stop(); tts?.shutdown() }
        exoPlayer?.release()
        mediaSession.release()
        releaseWakeLock()
        abandonFocus()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
