package com.alexandrina.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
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
import com.alexandrina.app.data.ChapterTextStore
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
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class AlexandrinaPlaybackService : Service(), TextToSpeech.OnInitListener {

    companion object {
        private const val CHANNEL_ID = "alexandrina_playback_channel"
        private const val NOTIFICATION_ID = 4041
        private const val IDLE_SHUTDOWN_MS = 3L * 60L * 1000L
        private const val MAX_COVER_PX = 256
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var db: AlexandrinaDatabase
    private lateinit var prefsRepo: AppPreferencesRepository
    private lateinit var backupManager: BackupManager
    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSessionCompat

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var exoPlayer: ExoPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    private val utteranceToken = AtomicLong(0L)
    private var advanceJob: Job? = null
    private var audioTickerJob: Job? = null
    private var sleepTickerJob: Job? = null
    private var idleShutdownJob: Job? = null
    private var lastBackupAtMs = 0L

    private var currentPrefs: AppPreferences = AppPreferences()
    private var currentBook: BookEntity? = null
    private var currentChapters: List<ChapterEntity> = emptyList()
    private var currentSpans: List<SentenceSpan> = emptyList()
    private var currentChapterIdx = 0
    private var currentSentenceIdx = 0
    private var isPlaying = false
    private var pendingAutoPlayAfterTts = false
    private var pendingPreviewVoiceName: String? = null
    private var sessionStartMs: Long? = null
    private var lastPlannedPauseMs: Long = 220L

    // Voice & cover caches to avoid per-sentence Binder IPC / disk decoding
    private var cachedSpanishVoices: List<Voice> = emptyList()
    private var cachedVoiceName: String? = null
    private var cachedVoice: Voice? = null
    private var cachedCoverPath: String? = null
    private var cachedCoverBitmap: Bitmap? = null

    // Notification throttling keys
    private var lastNotifBookId: String? = null
    private var lastNotifChapterIdx: Int = -1
    private var lastNotifPlaying: Boolean? = null
    private var lastNotifPercentInt: Int = -1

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
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        PlaybackStateHolder.update { it.copy(isServiceActive = true) }

        createNotificationChannel()
        initMediaSession()
        initWakeLock()
        initTts()

        serviceScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                val prevVoice = currentPrefs.ttsVoiceName
                currentPrefs = prefs
                if (prevVoice != prefs.ttsVoiceName) {
                    cachedVoiceName = null
                    cachedVoice = null
                }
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
        runCatching {
            tts = TextToSpeech(applicationContext, this)
        }.onFailure {
            ttsReady = false
            PlaybackStateHolder.update {
                it.copy(statusMessage = "No se pudo inicializar el motor de voz del teléfono.")
            }
        }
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
            refreshDeviceVoicesAsync {
                pendingPreviewVoiceName?.let { pv ->
                    pendingPreviewVoiceName = null
                    previewVoice(pv)
                }
                if (pendingAutoPlayAfterTts && isPlaying) {
                    pendingAutoPlayAfterTts = false
                    speakCurrentSentence()
                }
            }
        } else {
            ttsReady = false
            PlaybackStateHolder.update {
                it.copy(statusMessage = "No se pudo inicializar el motor de voz del teléfono.")
            }
        }
    }

    private fun refreshDeviceVoicesAsync(onDone: (() -> Unit)? = null) {
        val engine = tts ?: run {
            onDone?.invoke()
            return
        }
        serviceScope.launch {
            val (spanishRaw, friendly) = withContext(Dispatchers.Default) {
                val rawVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
                val spanishOnly = rawVoices.filter { SpeechProsodyEngine.isSpanishVoice(it) }
                    .sortedWith(
                        compareByDescending<Voice> { SpeechProsodyEngine.qualityScore(it) }
                            .thenBy { SpeechProsodyEngine.regionLabel(it.locale ?: Locale("es")) }
                            .thenBy { it.name }
                    )
                val friendlyList = SpeechProsodyEngine.buildFriendlySpanishVoiceList(rawVoices)
                spanishOnly to friendlyList
            }
            cachedSpanishVoices = spanishRaw
            cachedVoiceName = null
            cachedVoice = null
            PlaybackStateHolder.update { it.copy(availableVoices = friendly) }
            onDone?.invoke()
        }
    }

    private fun getCachedSpanishVoice(preferredName: String): Voice? {
        if (preferredName == cachedVoiceName && cachedVoice != null) {
            return cachedVoice
        }
        val list = cachedSpanishVoices
        if (list.isEmpty()) return null
        val chosen = if (preferredName.isNotBlank()) {
            list.firstOrNull { it.name == preferredName }
        } else {
            null
        } ?: list.firstOrNull { !it.isNetworkConnectionRequired }
            ?: list.firstOrNull()
        cachedVoiceName = preferredName
        cachedVoice = chosen
        return chosen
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
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_playback),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_playback_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        val action = intent?.action ?: return START_NOT_STICKY

        when (action) {
            PlaybackCommandClient.ACTION_PLAY_BOOK -> {
                val bookId = intent.getStringExtra(PlaybackCommandClient.EXTRA_BOOK_ID) ?: return START_NOT_STICKY
                val chOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX))
                    intent.getIntExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX, 0) else null
                val sentOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX))
                    intent.getIntExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX, 0) else null
                val audioOverride = if (intent.hasExtra(PlaybackCommandClient.EXTRA_AUDIO_POS_MS))
                    intent.getLongExtra(PlaybackCommandClient.EXTRA_AUDIO_POS_MS, 0L) else null
                val autoPlay = intent.getBooleanExtra(PlaybackCommandClient.EXTRA_AUTO_PLAY, false)
                if (autoPlay) {
                    idleShutdownJob?.cancel()
                    // Promote synchronously on the very first line to prevent ForegroundServiceDidNotStartInTimeException
                    promoteForeground()
                }
                serviceScope.launch {
                    loadAndPrepareBook(bookId, chOverride, sentOverride, audioOverride, autoPlay)
                }
            }
            PlaybackCommandClient.ACTION_PLAY -> {
                idleShutdownJob?.cancel()
                promoteForeground()
                resumePlayback()
            }
            PlaybackCommandClient.ACTION_TOGGLE_PLAY -> {
                if (isPlaying) {
                    pausePlayback(true)
                } else {
                    idleShutdownJob?.cancel()
                    promoteForeground()
                    resumePlayback()
                }
            }
            PlaybackCommandClient.ACTION_PAUSE -> pausePlayback(true)
            PlaybackCommandClient.ACTION_SKIP_BACK -> skipBySeconds(-currentPrefs.skipSeconds)
            PlaybackCommandClient.ACTION_SKIP_FORWARD -> skipBySeconds(currentPrefs.skipSeconds)
            PlaybackCommandClient.ACTION_PREV_CHAPTER -> switchChapter(-1)
            PlaybackCommandClient.ACTION_NEXT_CHAPTER -> switchChapter(1)
            PlaybackCommandClient.ACTION_SEEK_SENTENCE -> {
                val chIdx = intent.getIntExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX, currentChapterIdx)
                val sIdx = intent.getIntExtra(PlaybackCommandClient.EXTRA_SENTENCE_INDEX, currentSentenceIdx)
                val autoPlay = intent.getBooleanExtra(PlaybackCommandClient.EXTRA_AUTO_PLAY, false)
                if (autoPlay && !isPlaying) {
                    idleShutdownJob?.cancel()
                    promoteForeground()
                }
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
                idleShutdownJob?.cancel()
                val voiceName = intent.getStringExtra(PlaybackCommandClient.EXTRA_VOICE_NAME).orEmpty()
                if (ttsReady && cachedSpanishVoices.isNotEmpty()) {
                    previewVoice(voiceName)
                } else {
                    pendingPreviewVoiceName = voiceName
                    if (ttsReady) refreshDeviceVoicesAsync {
                        pendingPreviewVoiceName?.let {
                            pendingPreviewVoiceName = null
                            previewVoice(it)
                        }
                    }
                }
            }
            PlaybackCommandClient.ACTION_APPLY_TTS_CONFIG -> {
                cachedVoiceName = null
                cachedVoice = null
                if (isPlaying && currentBook?.format != "AUDIO") {
                    speakCurrentSentence()
                }
            }
            PlaybackCommandClient.ACTION_REFRESH_VOICES -> {
                if (ttsReady) refreshDeviceVoicesAsync()
            }
            PlaybackCommandClient.ACTION_STOP -> stopAndClear()
        }
        return START_NOT_STICKY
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
            pausePlayback(recordHistory = true, detachOnly = true)
        }

        PlaybackStateHolder.update { it.copy(isLoading = true, statusMessage = null) }
        var book = withContext(Dispatchers.IO) { db.bookDao().getById(bookId) }
        if (book == null) {
            PlaybackStateHolder.update { it.copy(isLoading = false, statusMessage = "Libro no encontrado.") }
            if (!isPlaying) stopForeground(STOP_FOREGROUND_REMOVE)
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
                    updated
                }
            }
            if (parsed.isFailure) {
                val err = parsed.exceptionOrNull()?.message ?: "Error al abrir el libro"
                PlaybackStateHolder.update { it.copy(isLoading = false, statusMessage = err) }
                if (!isPlaying) stopForeground(STOP_FOREGROUND_REMOVE)
                return
            }
            book = parsed.getOrThrow()
        }

        val chapters = withContext(Dispatchers.IO) {
            db.chapterDao().getSummariesForBook(book.id).map { it.toChapterEntity() }
        }
        currentBook = book
        currentChapters = chapters
        loadCoverBitmapAsync(book.coverPath)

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
            loadChapterSpansAsync(book.id, targetCh)
            currentSentenceIdx = targetSent.coerceIn(0, (currentSpans.size - 1).coerceAtLeast(0))
            emitState(isLoading = false)
            if (autoPlay) {
                resumePlayback()
            } else {
                persistProgress(extraSec = 0L)
                updateNotificationAndSession(forceNotification = false)
            }
        }
    }

    private fun loadCoverBitmapAsync(coverPath: String?) {
        if (coverPath == cachedCoverPath) return
        cachedCoverPath = coverPath
        cachedCoverBitmap = null
        if (coverPath.isNullOrBlank()) return
        serviceScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                decodeSampledCover(coverPath)
            }
            if (cachedCoverPath == coverPath) {
                cachedCoverBitmap = bmp
                updateNotificationAndSession(forceNotification = true)
            }
        }
    }

    private fun decodeSampledCover(path: String): Bitmap? = runCatching {
        val file = File(path)
        if (!file.exists()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_COVER_PX * 2 || bounds.outHeight / sample > MAX_COVER_PX * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeFile(path, opts) ?: return@runCatching null
        if (raw.width <= MAX_COVER_PX && raw.height <= MAX_COVER_PX) {
            raw
        } else {
            val ratio = minOf(MAX_COVER_PX.toFloat() / raw.width, MAX_COVER_PX.toFloat() / raw.height)
            val w = (raw.width * ratio).toInt().coerceAtLeast(1)
            val h = (raw.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, w, h, true).also { if (it != raw) raw.recycle() }
        }
    }.getOrNull()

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
                                    updateNotificationAndSession(forceNotification = true)
                                    scheduleIdleShutdown()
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
                                idleShutdownJob?.cancel()
                                acquireWakeLock()
                                startAudioTicker()
                            } else {
                                releaseWakeLock()
                                audioTickerJob?.cancel()
                            }
                            emitState(isLoading = false)
                            updateNotificationAndSession(forceNotification = true)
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
            idleShutdownJob?.cancel()
            requestFocus()
            sessionStartMs = System.currentTimeMillis()
            promoteForeground()
            player.play()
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
                updateNotificationAndSession(forceNotification = false)
                if (++tick % 5 == 0) {
                    persistProgress()
                }
                delay(1000L)
            }
        }
    }

    private suspend fun loadChapterSpansAsync(bookId: String, chapterIndex: Int) {
        val paragraphs = ChapterTextStore.readChapterParagraphs(applicationContext, db, bookId, chapterIndex)
        currentSpans = withContext(Dispatchers.Default) {
            SentenceSegmenter.buildChapterSpans(paragraphs)
        }
    }

    private fun resumePlayback() {
        val book = currentBook ?: run {
            stopForeground(STOP_FOREGROUND_REMOVE)
            return
        }
        idleShutdownJob?.cancel()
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
        updateNotificationAndSession(forceNotification = true)
    }

    private fun speakCurrentSentence() {
        val engine = tts ?: return
        val book = currentBook ?: return
        if (currentSpans.isEmpty()) return

        currentSentenceIdx = currentSentenceIdx.coerceIn(0, currentSpans.lastIndex)
        val span = currentSpans[currentSentenceIdx]
        val nextSpan = currentSpans.getOrNull(currentSentenceIdx + 1)
        val sameParagraphNext = nextSpan == null || nextSpan.paragraphIndex == span.paragraphIndex

        val plan = SpeechProsodyEngine.computeProsody(
            rawText = span.text,
            isChapterOpening = currentSentenceIdx == 0,
            sameParagraphNext = sameParagraphNext,
            baseRate = currentPrefs.speechRate,
            basePitch = currentPrefs.speechPitch,
            baseParagraphPauseMs = currentPrefs.paragraphPauseMs,
            mode = currentPrefs.prosodyMode
        )
        lastPlannedPauseMs = plan.postPauseMs

        val token = utteranceToken.incrementAndGet()
        val uttId = "$token:${currentChapterIdx}:${currentSentenceIdx}"

        val voice = getCachedSpanishVoice(currentPrefs.ttsVoiceName)
        if (voice != null) {
            runCatching { engine.voice = voice }
        } else {
            runCatching { engine.language = Locale("es", "ES") }
        }
        engine.setSpeechRate(plan.rate)
        engine.setPitch(plan.pitch)
        val textToSpeak = plan.spokenText.ifBlank { span.text }
        engine.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, uttId)

        if (currentSentenceIdx % 5 == 0 || currentSentenceIdx == 0 || currentSentenceIdx == currentSpans.lastIndex) {
            serviceScope.launch { persistProgress() }
        }
        emitState(isLoading = false)
        updateNotificationAndSession(forceNotification = false)
    }

    private suspend fun handleSentenceFinished() {
        if (!isPlaying || currentBook?.format == "AUDIO") return
        val nextIdx = currentSentenceIdx + 1

        if (nextIdx < currentSpans.size) {
            val pauseMs = lastPlannedPauseMs.coerceIn(20L, 1800L)
            currentSentenceIdx = nextIdx
            advanceJob?.cancel()
            advanceJob = serviceScope.launch {
                if (pauseMs > 0) delay(pauseMs)
                if (isPlaying) speakCurrentSentence()
            }
        } else {
            // Chapter completed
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

            val book = currentBook
            if (book != null && currentPrefs.autoAdvanceChapter && currentChapterIdx + 1 < currentChapters.size) {
                currentChapterIdx += 1
                currentSentenceIdx = 0
                loadChapterSpansAsync(book.id, currentChapterIdx)
                persistProgress()
                emitState(statusMessage = "Siguiente: ${currentChapters.getOrNull(currentChapterIdx)?.title.orEmpty()}")
                updateNotificationAndSession(forceNotification = true)
                speakCurrentSentence()
            } else {
                pausePlayback(recordHistory = false)
                PlaybackStateHolder.update { it.copy(statusMessage = "¡Has terminado este libro!") }
            }
        }
    }

    private fun pausePlayback(recordHistory: Boolean, detachOnly: Boolean = false) {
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
        updateNotificationAndSession(forceNotification = true)
        stopForeground(STOP_FOREGROUND_DETACH)
        if (!detachOnly) scheduleIdleShutdown()
    }

    private fun scheduleIdleShutdown() {
        idleShutdownJob?.cancel()
        idleShutdownJob = serviceScope.launch {
            delay(IDLE_SHUTDOWN_MS)
            if (!isPlaying) {
                persistProgress()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun stopAndClear() {
        idleShutdownJob?.cancel()
        utteranceToken.incrementAndGet()
        advanceJob?.cancel()
        audioTickerJob?.cancel()
        sleepTickerJob?.cancel()
        runCatching { tts?.stop() }
        exoPlayer?.pause()
        isPlaying = false
        releaseWakeLock()
        abandonFocus()
        serviceScope.launch {
            persistProgress()
            commitHistory(completedChapter = false)
            maybeAutoBackup()
        }
        PlaybackStateHolder.update {
            PlaybackUiState(availableVoices = it.availableVoices, isServiceActive = false)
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
        val book = currentBook ?: return
        if (currentChapters.isEmpty()) return
        val targetCh = chapterIdx.coerceIn(0, currentChapters.lastIndex)
        if (targetCh != currentChapterIdx || currentSpans.isEmpty()) {
            currentChapterIdx = targetCh
            loadChapterSpansAsync(book.id, targetCh)
        }
        currentSentenceIdx = sentenceIdx.coerceIn(0, (currentSpans.size - 1).coerceAtLeast(0))
        persistProgress()
        emitState(isLoading = false)
        if (autoPlay) {
            resumePlayback()
        } else {
            updateNotificationAndSession(forceNotification = false)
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
        val v = getCachedSpanishVoice(voiceName)
        if (v != null) {
            runCatching { engine.voice = v }
        } else {
            runCatching { engine.language = Locale("es", "ES") }
        }
        val sample = SpeechProsodyEngine.computeProsody(
            rawText = "Hola. ¿Qué te parece esta voz para escuchar tus libros en Alexandrina? ¡Suena muy natural!",
            isChapterOpening = false,
            sameParagraphNext = true,
            baseRate = currentPrefs.speechRate,
            basePitch = currentPrefs.speechPitch,
            baseParagraphPauseMs = currentPrefs.paragraphPauseMs,
            mode = currentPrefs.prosodyMode
        )
        engine.setSpeechRate(sample.rate)
        engine.setPitch(sample.pitch)
        engine.speak(
            sample.spokenText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "preview_${System.currentTimeMillis()}"
        )
        if (!isPlaying) scheduleIdleShutdown()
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
            currentChapters = db.chapterDao().getSummariesForBook(book.id).map { it.toChapterEntity() }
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

    private fun updateNotificationAndSession(forceNotification: Boolean) {
        val book = currentBook ?: return
        val chTitle = currentChapters.getOrNull(currentChapterIdx)?.title ?: book.title
        val pctInt = book.progressPercent.toInt()
        val coverBmp = cachedCoverBitmap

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

        val changed = forceNotification ||
            book.id != lastNotifBookId ||
            currentChapterIdx != lastNotifChapterIdx ||
            isPlaying != lastNotifPlaying ||
            pctInt != lastNotifPercentInt

        if (changed) {
            lastNotifBookId = book.id
            lastNotifChapterIdx = currentChapterIdx
            lastNotifPlaying = isPlaying
            lastNotifPercentInt = pctInt
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val book = currentBook
        val chTitle = currentChapters.getOrNull(currentChapterIdx)?.title ?: book?.title ?: "Preparando lectura…"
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alexandrina)
            .setContentTitle(book?.title ?: "Alexandrina")
            .setContentText("$chTitle · $pctLabel")
            .setLargeIcon(cachedCoverBitmap)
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
        idleShutdownJob?.cancel()
        PlaybackStateHolder.update { it.copy(isServiceActive = false, isPlaying = false) }
        runCatching { tts?.stop(); tts?.shutdown() }
        exoPlayer?.release()
        mediaSession.release()
        releaseWakeLock()
        abandonFocus()
        cachedCoverBitmap = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
