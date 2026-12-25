package com.alexandrina.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class AlexandrinaPlaybackService : Service(), TextToSpeech.OnInitListener {

    companion object {
        private const val CHANNEL_ID = "alexandrina_playback_channel"
        private const val NOTIFICATION_ID = 4041
        private const val IDLE_SHUTDOWN_MS = 3L * 60L * 1000L
        private const val MAX_COVER_PX = 256
        private const val SYNTH_TIMEOUT_MS = 4_500L
        private const val AUDIO_CHUNK_SAMPLES = 2048

        private const val PKG_GOOGLE_TTS = "com.google.android.tts"
        private const val PKG_RHVOICE = "com.github.olga_yakovleva.rhvoice.android"
        private const val PKG_SAMSUNG_TTS = "com.samsung.SMT"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var db: AlexandrinaDatabase
    private lateinit var prefsRepo: AppPreferencesRepository
    private lateinit var backupManager: BackupManager
    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var ttsSynthDir: File

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeEnginePkg: String = ""
    private var exoPlayer: ExoPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    // Mastered AudioTrack + lookahead prefetch state
    private val audioTrackLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioTrackSampleRate = 0
    private var audioTrackChannels = 0
    private val ttsSynthMutex = Mutex()
    private val pendingSynths = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val synthSlotCounter = AtomicInteger(0)
    private var prefetchedSentence: Pair<String, PcmAudioBuffer>? = null
    private var speakJob: Job? = null
    private var prefetchJob: Job? = null
    private var previewJob: Job? = null
    private var chapterDownloadJob: Job? = null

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
    @Volatile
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

    private fun currentSoundConfig(): SoundEnhancerConfig {
        val p = currentPrefs
        return SoundEnhancerConfig(
            preset = p.voiceTimbrePreset,
            warmth = p.soundWarmth,
            antiMetallic = p.soundAntiMetallic,
            roomAmbience = p.soundRoomAmbience
        )
    }

    private fun activeNetworkVoiceKey(): String {
        val chosen = currentPrefs.ttsVoiceName
        return if (OnlineNeuralTtsClient.isNetworkVoiceId(chosen)) chosen else OnlineNeuralTtsClient.DEFAULT_NETWORK_VOICE
    }

    @Suppress("DEPRECATION")
    private fun networkSynthBundle(): Bundle = Bundle().apply {
        putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "true")
    }

    override fun onCreate() {
        super.onCreate()
        db = AlexandrinaDatabase.getInstance(applicationContext)
        prefsRepo = AppPreferencesRepository(applicationContext)
        backupManager = BackupManager(applicationContext, db, prefsRepo)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ttsSynthDir = File(cacheDir, "tts_buf").apply { mkdirs() }

        val onlineNow = OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
        PlaybackStateHolder.update { it.copy(isServiceActive = true, isOnline = onlineNow) }

        createNotificationChannel()
        initMediaSession()
        initWakeLock()

        serviceScope.launch {
            val initial = runCatching { prefsRepo.current() }.getOrDefault(AppPreferences())
            currentPrefs = initial
            initTts(initial.ttsEnginePackage)

            prefsRepo.preferencesFlow.collect { prefs ->
                val prev = currentPrefs
                currentPrefs = prefs
                if (prev.ttsVoiceName != prefs.ttsVoiceName) {
                    cachedVoiceName = null
                    cachedVoice = null
                }
                if (prev.ttsVoiceName != prefs.ttsVoiceName ||
                    prev.ttsDialogueVoiceName != prefs.ttsDialogueVoiceName ||
                    prev.voiceTimbrePreset != prefs.voiceTimbrePreset ||
                    prev.soundWarmth != prefs.soundWarmth ||
                    prev.soundAntiMetallic != prefs.soundAntiMetallic ||
                    prev.soundRoomAmbience != prefs.soundRoomAmbience ||
                    prev.useNetworkVoices != prefs.useNetworkVoices ||
                    prev.cloudTtsProvider != prefs.cloudTtsProvider ||
                    prev.cloudTtsApiKey != prefs.cloudTtsApiKey ||
                    prev.prosodyMode != prefs.prosodyMode
                ) {
                    prefetchedSentence = null
                    updateChapterCacheFlag()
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

    private fun friendlyEngineLabel(pkg: String, rawLabel: String?): String {
        return when (pkg) {
            PKG_GOOGLE_TTS -> "Servicios de voz de Google"
            PKG_RHVOICE -> "RHVoice"
            PKG_SAMSUNG_TTS -> "Samsung TTS"
            else -> rawLabel?.takeIf { it.isNotBlank() } ?: pkg.substringAfterLast('.')
        }
    }

    private fun discoverInstalledEngines(): List<TtsEngineOption> {
        val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentServices(intent, 0)
            }
        }.getOrDefault(emptyList())

        val seen = linkedMapOf<String, TtsEngineOption>()
        for (ri in resolveInfos) {
            val pkg = ri.serviceInfo?.packageName ?: continue
            val rawLbl = runCatching { ri.loadLabel(packageManager)?.toString() }.getOrNull()
            val recommended = pkg == PKG_GOOGLE_TTS
            seen[pkg] = TtsEngineOption(pkg, friendlyEngineLabel(pkg, rawLbl), recommended)
        }
        runCatching {
            tts?.engines?.forEach { info ->
                if (!seen.containsKey(info.name)) {
                    val recommended = info.name == PKG_GOOGLE_TTS
                    seen[info.name] = TtsEngineOption(info.name, friendlyEngineLabel(info.name, info.label), recommended)
                }
            }
        }
        return seen.values.sortedWith(
            compareByDescending<TtsEngineOption> { it.packageName == PKG_GOOGLE_TTS }
                .thenByDescending { it.isRecommended }
                .thenBy { it.label }
        )
    }

    private fun initTts(requestedEnginePkg: String) {
        ttsReady = false
        prefetchedSentence = null
        cachedSpanishVoices = emptyList()
        cachedVoiceName = null
        cachedVoice = null
        pendingSynths.values.forEach { it.complete(false) }
        pendingSynths.clear()
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null

        val engines = discoverInstalledEngines()
        val chosenPkg = when {
            requestedEnginePkg.isNotBlank() && engines.any { it.packageName == requestedEnginePkg } -> requestedEnginePkg
            requestedEnginePkg.isNotBlank() -> requestedEnginePkg
            else -> {
                val defaultPkg = runCatching {
                    val tmp = TextToSpeech(applicationContext) { }
                    val d = tmp.defaultEngine.orEmpty()
                    tmp.shutdown()
                    d
                }.getOrDefault("")
                val lowerDefault = defaultPkg.lowercase(Locale.ROOT)
                when {
                    engines.any { it.packageName == PKG_GOOGLE_TTS } &&
                        (lowerDefault.contains("espeak") || lowerDefault.contains("pico")) -> PKG_GOOGLE_TTS
                    else -> defaultPkg
                }
            }
        }

        activeEnginePkg = chosenPkg
        PlaybackStateHolder.update {
            it.copy(availableEngines = engines, activeEnginePackage = chosenPkg)
        }

        runCatching {
            tts = if (chosenPkg.isNotBlank()) {
                TextToSpeech(applicationContext, this, chosenPkg)
            } else {
                TextToSpeech(applicationContext, this)
            }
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
            tts?.let { engine ->
                val actualDefault = runCatching { engine.defaultEngine.orEmpty() }.getOrDefault("")
                if (activeEnginePkg.isBlank() && actualDefault.isNotBlank()) {
                    activeEnginePkg = actualDefault
                }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != null && utteranceId.startsWith("synth:")) {
                            pendingSynths.remove(utteranceId)?.complete(true)
                            return
                        }
                        val tokenStr = utteranceToken.get().toString()
                        if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                            serviceScope.launch { handleSentenceFinished(alreadyPausedInBuffer = false) }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId != null && utteranceId.startsWith("synth:")) {
                            pendingSynths.remove(utteranceId)?.complete(false)
                            return
                        }
                        val tokenStr = utteranceToken.get().toString()
                        if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                            serviceScope.launch { handleSentenceFinished(alreadyPausedInBuffer = false) }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId != null && utteranceId.startsWith("synth:")) {
                            pendingSynths.remove(utteranceId)?.complete(false)
                            return
                        }
                        val tokenStr = utteranceToken.get().toString()
                        if (utteranceId != null && utteranceId.startsWith("$tokenStr:")) {
                            serviceScope.launch { handleSentenceFinished(alreadyPausedInBuffer = false) }
                        }
                    }
                })
            }

            val refreshedEngines = discoverInstalledEngines()
            PlaybackStateHolder.update {
                it.copy(availableEngines = refreshedEngines, activeEnginePackage = activeEnginePkg)
            }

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
                it.copy(statusMessage = "No se pudo inicializar el motor de voz seleccionado.")
            }
        }
    }

    private fun refreshDeviceVoicesAsync(onDone: (() -> Unit)? = null) {
        val engine = tts
        serviceScope.launch {
            val online = OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
            val (spanishRaw, friendly) = withContext(Dispatchers.Default) {
                val rawVoices = if (engine != null) {
                    runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
                } else emptyList()
                val spanishOnly = rawVoices.filter { SpeechProsodyEngine.isSpanishVoice(it) }
                    .sortedWith(
                        compareByDescending<Voice> { SpeechProsodyEngine.qualityScore(it) }
                            .thenBy { SpeechProsodyEngine.regionLabel(it.locale ?: Locale("es")) }
                            .thenBy { it.name }
                    )
                val deviceFriendly = SpeechProsodyEngine.buildFriendlySpanishVoiceList(rawVoices)
                val combined = OnlineNeuralTtsClient.CURATED_NETWORK_VOICES + deviceFriendly
                spanishOnly to combined
            }
            cachedSpanishVoices = spanishRaw
            cachedVoiceName = null
            cachedVoice = null
            prefetchedSentence = null
            PlaybackStateHolder.update {
                it.copy(availableVoices = friendly, isOnline = online)
            }
            updateChapterCacheFlag()
            onDone?.invoke()
        }
    }

    private fun getCachedSpanishVoice(preferredName: String, preferNetwork: Boolean = false): Voice? {
        val key = "$preferredName|$preferNetwork"
        if (key == cachedVoiceName && cachedVoice != null) {
            return cachedVoice
        }
        val list = cachedSpanishVoices
        if (list.isEmpty()) return null
        val chosen = if (preferredName.isNotBlank() && !OnlineNeuralTtsClient.isNetworkVoiceId(preferredName)) {
            list.firstOrNull { it.name == preferredName }
        } else {
            null
        } ?: if (preferNetwork) {
            list.firstOrNull { it.isNetworkConnectionRequired } ?: list.firstOrNull()
        } else {
            list.firstOrNull { !it.isNetworkConnectionRequired } ?: list.firstOrNull()
        }
        cachedVoiceName = key
        cachedVoice = chosen
        return chosen
    }

    private fun getDialogueVoiceOrFallback(narratorVoice: Voice?): Voice? {
        val dlgName = currentPrefs.ttsDialogueVoiceName
        if (!currentPrefs.dialogueVoiceStyle || dlgName.isBlank()) return narratorVoice
        return cachedSpanishVoices.firstOrNull { it.name == dlgName } ?: narratorVoice
    }

    private fun updateChapterCacheFlag() {
        val book = currentBook ?: run {
            PlaybackStateHolder.update { it.copy(isCurrentChapterCached = false) }
            return
        }
        if (book.format == "AUDIO" || currentSpans.isEmpty()) {
            PlaybackStateHolder.update { it.copy(isCurrentChapterCached = false) }
            return
        }
        val voiceKey = activeNetworkVoiceKey()
        val chIdx = currentChapterIdx
        val total = currentSpans.size
        serviceScope.launch(Dispatchers.IO) {
            val cached = ChapterAudioCache.isChapterFullyCached(applicationContext, book.id, chIdx, voiceKey, total)
            PlaybackStateHolder.update { it.copy(isCurrentChapterCached = cached) }
        }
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
                if (OnlineNeuralTtsClient.isNetworkVoiceId(voiceName) || ttsReady) {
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
            PlaybackCommandClient.ACTION_SELECT_ENGINE -> {
                val pkg = intent.getStringExtra(PlaybackCommandClient.EXTRA_ENGINE_PACKAGE).orEmpty()
                val wasPlaying = isPlaying
                stopTtsAudioJobs()
                serviceScope.launch {
                    prefsRepo.update { it.copy(ttsEnginePackage = pkg, ttsVoiceName = "", ttsDialogueVoiceName = "") }
                    if (wasPlaying) pendingAutoPlayAfterTts = true
                    initTts(pkg)
                }
            }
            PlaybackCommandClient.ACTION_APPLY_TTS_CONFIG -> {
                cachedVoiceName = null
                cachedVoice = null
                prefetchedSentence = null
                updateChapterCacheFlag()
                if (isPlaying && currentBook?.format != "AUDIO") {
                    speakCurrentSentence()
                }
            }
            PlaybackCommandClient.ACTION_REFRESH_VOICES -> {
                val refreshed = discoverInstalledEngines()
                val online = OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
                PlaybackStateHolder.update {
                    it.copy(availableEngines = refreshed, activeEnginePackage = activeEnginePkg, isOnline = online)
                }
                refreshDeviceVoicesAsync()
            }
            PlaybackCommandClient.ACTION_CACHE_CURRENT_CHAPTER -> {
                val bookId = intent.getStringExtra(PlaybackCommandClient.EXTRA_BOOK_ID) ?: currentBook?.id
                val chIdx = intent.getIntExtra(PlaybackCommandClient.EXTRA_CHAPTER_INDEX, currentChapterIdx)
                if (bookId != null) {
                    startChapterAudioDownload(bookId, chIdx)
                }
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
        prefetchedSentence = null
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
            val bmp = withContext(Dispatchers.IO) { decodeSampledCover(coverPath) }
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
        prefetchedSentence = null
        updateChapterCacheFlag()
    }

    private fun sentenceCacheKey(bookId: String, chIdx: Int, sentIdx: Int): String {
        val p = currentPrefs
        return "$bookId:$chIdx:$sentIdx:${p.ttsVoiceName}:${p.ttsDialogueVoiceName}:${p.speechRate}:${p.speechPitch}:${p.prosodyMode}:${p.voiceTimbrePreset}:${p.soundWarmth}:${p.soundAntiMetallic}:${p.soundRoomAmbience}:${p.useNetworkVoices}:${p.cloudTtsProvider}:${p.paragraphPauseMs}:${p.dialogueVoiceStyle}:$activeEnginePkg"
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
            val onlineOrCached = currentPrefs.useNetworkVoices && OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
            if (!ttsReady && !onlineOrCached) {
                pendingAutoPlayAfterTts = true
                emitState(statusMessage = "Iniciando motor de voz…")
            } else {
                speakCurrentSentence()
            }
        }
        emitState(isLoading = false)
        updateNotificationAndSession(forceNotification = true)
    }

    private fun stopTtsAudioJobs() {
        utteranceToken.incrementAndGet()
        advanceJob?.cancel()
        speakJob?.cancel()
        prefetchJob?.cancel()
        previewJob?.cancel()
        pendingSynths.values.forEach { it.complete(false) }
        pendingSynths.clear()
        runCatching { tts?.stop() }
        synchronized(audioTrackLock) {
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
        }
    }

    private fun speakCurrentSentence() {
        val book = currentBook ?: return
        if (currentSpans.isEmpty()) return

        currentSentenceIdx = currentSentenceIdx.coerceIn(0, currentSpans.lastIndex)
        stopTtsAudioJobs()
        val token = utteranceToken.get()

        if (currentSentenceIdx % 5 == 0 || currentSentenceIdx == 0 || currentSentenceIdx == currentSpans.lastIndex) {
            serviceScope.launch { persistProgress() }
        }
        emitState(isLoading = false)
        updateNotificationAndSession(forceNotification = false)

        val tryNetwork = currentPrefs.useNetworkVoices &&
            (OnlineNeuralTtsClient.isNetworkAvailable(applicationContext) ||
                ChapterAudioCache.hasSentence(applicationContext, book.id, currentChapterIdx, activeNetworkVoiceKey(), currentSentenceIdx))

        if (currentPrefs.voiceTimbrePreset.equals("DIRECT", ignoreCase = true) && !tryNetwork) {
            speakCurrentSentenceDirect(token)
            return
        }

        val targetCh = currentChapterIdx
        val targetSent = currentSentenceIdx
        val key = sentenceCacheKey(book.id, targetCh, targetSent)

        speakJob = serviceScope.launch {
            val cached = prefetchedSentence?.takeIf { it.first == key }?.second
            val buffer = cached ?: synthesizeSentenceMastered(
                sentenceIdx = targetSent,
                tokenSnapshot = token
            )
            if (token != utteranceToken.get() || !isPlaying) return@launch

            if (buffer == null) {
                speakCurrentSentenceDirect(token)
                return@launch
            }

            // Prefetch sentence N+1 in the background while AudioTrack plays sentence N
            val nextIdx = targetSent + 1
            if (nextIdx < currentSpans.size) {
                val nextKey = sentenceCacheKey(book.id, targetCh, nextIdx)
                if (prefetchedSentence?.first != nextKey) {
                    prefetchJob?.cancel()
                    prefetchJob = serviceScope.launch(Dispatchers.IO) {
                        val pre = synthesizeSentenceMastered(
                            sentenceIdx = nextIdx,
                            tokenSnapshot = token,
                            isPrefetch = true
                        )
                        if (pre != null && token == utteranceToken.get()) {
                            prefetchedSentence = nextKey to pre
                        }
                    }
                }
            }

            val completed = withContext(Dispatchers.IO) {
                playPcmBufferInterruptible(buffer, token)
            }
            if (completed && token == utteranceToken.get() && isPlaying) {
                handleSentenceFinished(alreadyPausedInBuffer = true)
            }
        }
    }

    private fun speakCurrentSentenceDirect(token: Long) {
        val engine = tts ?: return
        if (!ttsReady || currentSpans.isEmpty()) return
        val span = currentSpans[currentSentenceIdx.coerceIn(0, currentSpans.lastIndex)]
        val prevSpan = currentSpans.getOrNull(currentSentenceIdx - 1)
        val nextSpan = currentSpans.getOrNull(currentSentenceIdx + 1)
        val plan = SpeechProsodyEngine.computeSentencePlan(
            rawText = span.text,
            sentenceIndex = currentSentenceIdx,
            isChapterOpening = currentSentenceIdx == 0,
            isParagraphStart = prevSpan == null || prevSpan.paragraphIndex != span.paragraphIndex,
            sameParagraphNext = nextSpan == null || nextSpan.paragraphIndex == span.paragraphIndex,
            baseRate = currentPrefs.speechRate,
            basePitch = currentPrefs.speechPitch,
            baseParagraphPauseMs = currentPrefs.paragraphPauseMs,
            mode = currentPrefs.prosodyMode,
            dialogueVoiceStyle = currentPrefs.dialogueVoiceStyle
        )
        val firstClause = plan.clauses.firstOrNull()
        lastPlannedPauseMs = plan.totalPostPauseMs
        val uttId = "$token:${currentChapterIdx}:${currentSentenceIdx}"

        val onlineAndWanted = currentPrefs.useNetworkVoices && OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
        val voice = getCachedSpanishVoice(currentPrefs.ttsVoiceName, preferNetwork = onlineAndWanted)
        if (voice != null) runCatching { engine.voice = voice }
        else runCatching { engine.language = Locale("es", "ES") }

        PlaybackStateHolder.update {
            it.copy(
                isOnline = onlineAndWanted,
                usingNetworkVoice = onlineAndWanted && (voice?.isNetworkConnectionRequired == true)
            )
        }

        val params = if (onlineAndWanted) {
            networkSynthBundle()
        } else null

        engine.setSpeechRate(firstClause?.rate ?: currentPrefs.speechRate)
        engine.setPitch(firstClause?.pitch ?: currentPrefs.speechPitch)
        val spoken = plan.clauses.joinToString(" ") { it.spokenText }.ifBlank { span.text }
        engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, params, uttId)
    }

    private suspend fun synthesizeSentenceMastered(
        sentenceIdx: Int,
        tokenSnapshot: Long,
        isPrefetch: Boolean = false
    ): PcmAudioBuffer? {
        val book = currentBook
        val span = currentSpans.getOrNull(sentenceIdx) ?: return null
        val prevSpan = currentSpans.getOrNull(sentenceIdx - 1)
        val nextSpan = currentSpans.getOrNull(sentenceIdx + 1)

        val plan = SpeechProsodyEngine.computeSentencePlan(
            rawText = span.text,
            sentenceIndex = sentenceIdx,
            isChapterOpening = sentenceIdx == 0,
            isParagraphStart = prevSpan == null || prevSpan.paragraphIndex != span.paragraphIndex,
            sameParagraphNext = nextSpan == null || nextSpan.paragraphIndex == span.paragraphIndex,
            baseRate = currentPrefs.speechRate,
            basePitch = currentPrefs.speechPitch,
            baseParagraphPauseMs = currentPrefs.paragraphPauseMs,
            mode = currentPrefs.prosodyMode,
            dialogueVoiceStyle = currentPrefs.dialogueVoiceStyle
        )
        lastPlannedPauseMs = plan.totalPostPauseMs
        val soundCfg = currentSoundConfig()
        val voiceKey = activeNetworkVoiceKey()
        val online = OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
        val wantNetwork = currentPrefs.useNetworkVoices &&
            (OnlineNeuralTtsClient.isNetworkVoiceId(currentPrefs.ttsVoiceName) ||
                currentPrefs.ttsVoiceName.isBlank() ||
                currentPrefs.cloudTtsApiKey.isNotBlank())

        // 1. Offline-first check: cached neural chapter audio (zero network, instant playback!)
        if (book != null) {
            val cachedPcm = withContext(Dispatchers.IO) {
                ChapterAudioCache.getCachedPcm(applicationContext, book.id, currentChapterIdx, voiceKey, sentenceIdx)
            }
            if (cachedPcm != null) {
                if (!isPrefetch) {
                    PlaybackStateHolder.update { it.copy(isOnline = online, usingNetworkVoice = true) }
                }
                return withContext(Dispatchers.Default) {
                    TtsAudioMaster.masterClause(cachedPcm, soundCfg, plan.totalPostPauseMs)
                }
            }
        }

        // 2. Online neural synthesis (zero-account Edge Neural or optional Cloud API)
        if (wantNetwork && online) {
            val cleanText = plan.clauses.joinToString(" ") { it.spokenText }.ifBlank { span.text }
            val netAudio = OnlineNeuralTtsClient.synthesizeSentence(
                context = applicationContext,
                text = cleanText,
                voiceName = voiceKey,
                rate = currentPrefs.speechRate,
                pitch = currentPrefs.speechPitch,
                cloudProvider = currentPrefs.cloudTtsProvider,
                cloudApiKey = currentPrefs.cloudTtsApiKey,
                timeoutMs = 6_500L
            )
            if (netAudio != null) {
                if (book != null) {
                    serviceScope.launch(Dispatchers.IO) {
                        ChapterAudioCache.putCachedBytes(
                            applicationContext, book.id, currentChapterIdx, voiceKey,
                            sentenceIdx, netAudio.bytes, netAudio.extension
                        )
                    }
                }
                if (!isPrefetch) {
                    PlaybackStateHolder.update { it.copy(isOnline = true, usingNetworkVoice = true) }
                }
                return withContext(Dispatchers.Default) {
                    TtsAudioMaster.masterClause(netAudio.pcm, soundCfg, plan.totalPostPauseMs)
                }
            }
        }

        // 3. Fallback to Android TTS (prefers system network voice if online & enabled, else local offline)
        val engine = tts ?: return null
        if (!ttsReady) return null
        val useSysNetwork = currentPrefs.useNetworkVoices && online
        val narratorVoice = getCachedSpanishVoice(currentPrefs.ttsVoiceName, preferNetwork = useSysNetwork)
        val dialogueVoice = getDialogueVoiceOrFallback(narratorVoice)
        val usingNet = useSysNetwork && (narratorVoice?.isNetworkConnectionRequired == true)
        if (!isPrefetch) {
            PlaybackStateHolder.update { it.copy(isOnline = online, usingNetworkVoice = usingNet) }
        }
        val masteredParts = mutableListOf<PcmAudioBuffer>()

        return ttsSynthMutex.withLock {
            for (clause in plan.clauses) {
                if (!isPrefetch && tokenSnapshot != utteranceToken.get()) return@withLock null
                val chosenVoice = if (clause.isDialogue) dialogueVoice else narratorVoice
                val buf = synthesizeSingleClauseLocked(
                    engine = engine,
                    text = clause.spokenText,
                    voice = chosenVoice,
                    rate = clause.rate,
                    pitch = clause.pitch,
                    soundConfig = soundCfg,
                    postSilenceMs = clause.postPauseMs,
                    requestNetwork = useSysNetwork
                ) ?: return@withLock null
                masteredParts.add(buf)
            }
            withContext(Dispatchers.Default) {
                TtsAudioMaster.concatBuffers(masteredParts)
            }
        }
    }

    private suspend fun synthesizeSingleClauseLocked(
        engine: TextToSpeech,
        text: String,
        voice: Voice?,
        rate: Float,
        pitch: Float,
        soundConfig: SoundEnhancerConfig,
        postSilenceMs: Long,
        requestNetwork: Boolean = false
    ): PcmAudioBuffer? {
        if (text.isBlank()) return null
        val slot = (synthSlotCounter.incrementAndGet() and 3)
        val file = File(ttsSynthDir, "clause_$slot.wav")
        if (file.exists()) file.delete()
        val synthId = "synth:${System.nanoTime()}"
        val deferred = CompletableDeferred<Boolean>()
        pendingSynths[synthId] = deferred

        val params = if (requestNetwork) {
            networkSynthBundle()
        } else null

        val started = runCatching {
            if (voice != null) engine.voice = voice else engine.language = Locale("es", "ES")
            engine.setSpeechRate(rate)
            engine.setPitch(pitch)
            engine.synthesizeToFile(text, params, file, synthId) == TextToSpeech.SUCCESS
        }.getOrDefault(false)

        if (!started) {
            pendingSynths.remove(synthId)
            return null
        }

        val ok = withTimeoutOrNull(SYNTH_TIMEOUT_MS) { deferred.await() } == true
        pendingSynths.remove(synthId)
        if (!ok || !file.exists() || file.length() < 44L) {
            runCatching { file.delete() }
            return null
        }

        return withContext(Dispatchers.Default) {
            val decoded = TtsAudioMaster.decodeWavFile(file)
            runCatching { file.delete() }
            decoded?.let { TtsAudioMaster.masterClause(it, soundConfig, postSilenceMs) }
        }
    }

    private fun startChapterAudioDownload(bookId: String, chapterIdx: Int) {
        if (!OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)) {
            PlaybackStateHolder.update {
                it.copy(isOnline = false, statusMessage = "Conéctate a internet o Wi-Fi para descargar este capítulo.")
            }
            return
        }
        chapterDownloadJob?.cancel()
        val voiceKey = activeNetworkVoiceKey()
        chapterDownloadJob = serviceScope.launch(Dispatchers.IO) {
            val paragraphs = ChapterTextStore.readChapterParagraphs(applicationContext, db, bookId, chapterIdx)
            val spans = SentenceSegmenter.buildChapterSpans(paragraphs)
            if (spans.isEmpty()) {
                PlaybackStateHolder.update {
                    it.copy(isDownloadingChapterAudio = false, statusMessage = "No hay texto para descargar en este capítulo.")
                }
                return@launch
            }
            PlaybackStateHolder.update {
                it.copy(isDownloadingChapterAudio = true, chapterDownloadProgress = 0f, isOnline = true)
            }
            var saved = 0
            for (i in spans.indices) {
                if (ChapterAudioCache.hasSentence(applicationContext, bookId, chapterIdx, voiceKey, i)) {
                    saved++
                } else {
                    val res = OnlineNeuralTtsClient.synthesizeSentence(
                        context = applicationContext,
                        text = SpeechProsodyEngine.normalizeForSpeech(spans[i].text),
                        voiceName = voiceKey,
                        rate = currentPrefs.speechRate,
                        pitch = currentPrefs.speechPitch,
                        cloudProvider = currentPrefs.cloudTtsProvider,
                        cloudApiKey = currentPrefs.cloudTtsApiKey,
                        timeoutMs = 8_000L
                    )
                    if (res != null) {
                        ChapterAudioCache.putCachedBytes(
                            applicationContext, bookId, chapterIdx, voiceKey, i, res.bytes, res.extension
                        )
                        saved++
                    }
                }
                PlaybackStateHolder.update {
                    it.copy(chapterDownloadProgress = (i + 1).toFloat() / spans.size.toFloat())
                }
            }
            ChapterAudioCache.enforceLruLimit(applicationContext)
            val complete = saved >= spans.size
            PlaybackStateHolder.update {
                it.copy(
                    isDownloadingChapterAudio = false,
                    chapterDownloadProgress = if (complete) 1f else (saved.toFloat() / spans.size.toFloat()),
                    isCurrentChapterCached = if (currentBook?.id == bookId && currentChapterIdx == chapterIdx) complete else it.isCurrentChapterCached,
                    statusMessage = if (complete) "Capítulo descargado para escuchar offline." else "Se guardaron $saved de ${spans.size} frases."
                )
            }
        }
    }

    private fun ensureAudioTrack(sampleRate: Int, channels: Int): AudioTrack? {
        synchronized(audioTrackLock) {
            val existing = audioTrack
            if (existing != null &&
                existing.state == AudioTrack.STATE_INITIALIZED &&
                audioTrackSampleRate == sampleRate &&
                audioTrackChannels == channels
            ) {
                return existing
            }
            runCatching { existing?.release() }
            audioTrack = null

            val chMask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(AUDIO_CHUNK_SAMPLES * 2 * channels)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(chMask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            return runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(maxOf(minBuf, AUDIO_CHUNK_SAMPLES * 4 * channels))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build().also {
                        audioTrack = it
                        audioTrackSampleRate = sampleRate
                        audioTrackChannels = channels
                    }
            }.getOrNull()
        }
    }

    private fun playPcmBufferInterruptible(buffer: PcmAudioBuffer, tokenSnapshot: Long): Boolean {
        val track = ensureAudioTrack(buffer.sampleRate, buffer.channels) ?: return false
        runCatching {
            synchronized(audioTrackLock) {
                if (tokenSnapshot != utteranceToken.get()) return false
                track.flush()
                track.play()
            }
        }.onFailure { return false }

        val samples = buffer.samples
        var offset = 0
        while (offset < samples.size) {
            if (tokenSnapshot != utteranceToken.get()) {
                return false
            }
            val count = minOf(AUDIO_CHUNK_SAMPLES, samples.size - offset)
            val written = runCatching {
                track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
            }.getOrDefault(-1)
            if (written <= 0) return false
            offset += written
        }
        return tokenSnapshot == utteranceToken.get()
    }

    private suspend fun handleSentenceFinished(alreadyPausedInBuffer: Boolean) {
        if (!isPlaying || currentBook?.format == "AUDIO") return
        val nextIdx = currentSentenceIdx + 1

        if (nextIdx < currentSpans.size) {
            currentSentenceIdx = nextIdx
            if (alreadyPausedInBuffer) {
                speakCurrentSentence()
            } else {
                val pauseMs = lastPlannedPauseMs.coerceIn(20L, 1800L)
                advanceJob?.cancel()
                advanceJob = serviceScope.launch {
                    if (pauseMs > 0) delay(pauseMs)
                    if (isPlaying) speakCurrentSentence()
                }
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
        isPlaying = false
        stopTtsAudioJobs()
        audioTickerJob?.cancel()
        exoPlayer?.pause()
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
        isPlaying = false
        stopTtsAudioJobs()
        audioTickerJob?.cancel()
        sleepTickerJob?.cancel()
        exoPlayer?.pause()
        releaseWakeLock()
        abandonFocus()
        serviceScope.launch {
            persistProgress()
            commitHistory(completedChapter = false)
            maybeAutoBackup()
        }
        PlaybackStateHolder.update {
            PlaybackUiState(
                availableVoices = it.availableVoices,
                availableEngines = it.availableEngines,
                activeEnginePackage = activeEnginePkg,
                isServiceActive = false
            )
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
        val sampleText = "—No hace falta correr —dijo Elena con calma—. ¿Qué te parece cómo suena esta voz en Alexandrina?"
        val soundCfg = currentSoundConfig()
        val tryOnline = currentPrefs.useNetworkVoices &&
            OnlineNeuralTtsClient.isNetworkAvailable(applicationContext) &&
            (OnlineNeuralTtsClient.isNetworkVoiceId(voiceName) || currentPrefs.cloudTtsApiKey.isNotBlank())

        if (!isPlaying && tryOnline) {
            previewJob?.cancel()
            val token = utteranceToken.incrementAndGet()
            previewJob = serviceScope.launch {
                val netAudio = OnlineNeuralTtsClient.synthesizeSentence(
                    context = applicationContext,
                    text = SpeechProsodyEngine.normalizeForSpeech(sampleText),
                    voiceName = if (OnlineNeuralTtsClient.isNetworkVoiceId(voiceName)) voiceName else activeNetworkVoiceKey(),
                    rate = currentPrefs.speechRate,
                    pitch = currentPrefs.speechPitch,
                    cloudProvider = currentPrefs.cloudTtsProvider,
                    cloudApiKey = currentPrefs.cloudTtsApiKey,
                    timeoutMs = 6_000L
                )
                if (netAudio != null && token == utteranceToken.get()) {
                    val mastered = withContext(Dispatchers.Default) {
                        TtsAudioMaster.masterClause(netAudio.pcm, soundCfg, 180L)
                    }
                    withContext(Dispatchers.IO) { playPcmBufferInterruptible(mastered, token) }
                    if (!isPlaying) scheduleIdleShutdown()
                    return@launch
                }
                if (token == utteranceToken.get()) {
                    previewLocalTts(voiceName, sampleText, soundCfg)
                }
            }
            return
        }
        previewLocalTts(voiceName, sampleText, soundCfg)
    }

    private fun previewLocalTts(voiceName: String, sampleText: String, soundCfg: SoundEnhancerConfig) {
        if (!ttsReady) return
        val engine = tts ?: return
        val online = currentPrefs.useNetworkVoices && OnlineNeuralTtsClient.isNetworkAvailable(applicationContext)
        val voice = getCachedSpanishVoice(voiceName, preferNetwork = online)

        if (!currentPrefs.voiceTimbrePreset.equals("DIRECT", ignoreCase = true) && !isPlaying) {
            previewJob?.cancel()
            val token = utteranceToken.incrementAndGet()
            previewJob = serviceScope.launch {
                val plan = SpeechProsodyEngine.computeSentencePlan(
                    rawText = sampleText,
                    sentenceIndex = 0,
                    isChapterOpening = false,
                    isParagraphStart = true,
                    sameParagraphNext = false,
                    baseRate = currentPrefs.speechRate,
                    basePitch = currentPrefs.speechPitch,
                    baseParagraphPauseMs = 200,
                    mode = currentPrefs.prosodyMode,
                    dialogueVoiceStyle = currentPrefs.dialogueVoiceStyle
                )
                val dlgVoice = getDialogueVoiceOrFallback(voice)
                val parts = mutableListOf<PcmAudioBuffer>()
                val merged = ttsSynthMutex.withLock {
                    for (cl in plan.clauses) {
                        if (token != utteranceToken.get()) return@withLock null
                        val v = if (cl.isDialogue) dlgVoice else voice
                        val buf = synthesizeSingleClauseLocked(
                            engine = engine,
                            text = cl.spokenText,
                            voice = v,
                            rate = cl.rate,
                            pitch = cl.pitch,
                            soundConfig = soundCfg,
                            postSilenceMs = cl.postPauseMs,
                            requestNetwork = online
                        ) ?: return@withLock null
                        parts.add(buf)
                    }
                    withContext(Dispatchers.Default) { TtsAudioMaster.concatBuffers(parts) }
                }
                if (merged != null && token == utteranceToken.get()) {
                    withContext(Dispatchers.IO) { playPcmBufferInterruptible(merged, token) }
                } else if (token == utteranceToken.get()) {
                    previewVoiceDirect(engine, voice, sampleText)
                }
                if (!isPlaying) scheduleIdleShutdown()
            }
        } else {
            previewVoiceDirect(engine, voice, sampleText)
            if (!isPlaying) scheduleIdleShutdown()
        }
    }

    private fun previewVoiceDirect(engine: TextToSpeech, voice: Voice?, rawText: String) {
        if (voice != null) runCatching { engine.voice = voice }
        else runCatching { engine.language = Locale("es", "ES") }
        val sample = SpeechProsodyEngine.computeProsody(
            rawText = rawText,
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
        isPlaying = false
        chapterDownloadJob?.cancel()
        stopTtsAudioJobs()
        audioTickerJob?.cancel()
        sleepTickerJob?.cancel()
        idleShutdownJob?.cancel()
        PlaybackStateHolder.update { it.copy(isServiceActive = false, isPlaying = false) }
        runCatching { tts?.stop(); tts?.shutdown() }
        synchronized(audioTrackLock) {
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
        runCatching { ttsSynthDir.deleteRecursively() }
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
