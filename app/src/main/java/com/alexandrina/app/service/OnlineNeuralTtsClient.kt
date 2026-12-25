package com.alexandrina.app.service

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.roundToInt

data class SynthesizedNetworkAudio(
    val bytes: ByteArray,
    val extension: String,
    val pcm: PcmAudioBuffer
)

/**
 * Zero-dependency online Spanish neural TTS client supporting:
 * 1) Optional user-provided Cloud API keys (Google Cloud TTS / OpenAI Audio Speech).
 * 2) Automatic zero-account Edge Neural WebSocket Spanish voices (RFC 6455 over TLS).
 *
 * Returns null cleanly on any timeout, offline condition, or protocol error so
 * [AlexandrinaPlaybackService] seamlessly falls back to Android system network voices
 * or enhanced local offline voices.
 */
object OnlineNeuralTtsClient {
    const val NETWORK_VOICE_PREFIX = "net:"
    const val DEFAULT_NETWORK_VOICE = "net:es-MX-DaliaNeural"

    private const val EDGE_HOST = "speech.platform.bing.com"
    private const val EDGE_PORT = 443
    private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val CHROMIUM_FULL_VERSION = "131.0.2903.86"
    private const val WIN_EPOCH_OFFSET_SEC = 11_644_473_600L

    val CURATED_NETWORK_VOICES: List<DeviceVoiceInfo> = listOf(
        DeviceVoiceInfo(
            name = "net:es-MX-DaliaNeural",
            displayName = "Dalia · México",
            label = "Neuronal · En red",
            localeTag = "es-MX",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-MX-JorgeNeural",
            displayName = "Jorge · México",
            label = "Neuronal · En red",
            localeTag = "es-MX",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-VE-PaolaNeural",
            displayName = "Paola · Venezuela",
            label = "Neuronal · En red",
            localeTag = "es-VE",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-VE-SebastianNeural",
            displayName = "Sebastián · Venezuela",
            label = "Neuronal · En red",
            localeTag = "es-VE",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-ES-ElviraNeural",
            displayName = "Elvira · España",
            label = "Neuronal · En red",
            localeTag = "es-ES",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-ES-AlvaroNeural",
            displayName = "Álvaro · España",
            label = "Neuronal · En red",
            localeTag = "es-ES",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-CO-SalomeNeural",
            displayName = "Salomé · Colombia",
            label = "Neuronal · En red",
            localeTag = "es-CO",
            isSpanish = true,
            isOffline = false
        ),
        DeviceVoiceInfo(
            name = "net:es-AR-ElenaNeural",
            displayName = "Elena · Argentina",
            label = "Neuronal · En red",
            localeTag = "es-AR",
            isSpanish = true,
            isOffline = false
        )
    )

    fun isNetworkVoiceId(voiceName: String): Boolean = voiceName.startsWith(NETWORK_VOICE_PREFIX)

    fun rawEdgeVoiceName(voiceName: String): String {
        return if (isNetworkVoiceId(voiceName)) voiceName.removePrefix(NETWORK_VOICE_PREFIX)
        else DEFAULT_NETWORK_VOICE.removePrefix(NETWORK_VOICE_PREFIX)
    }

    fun isNetworkAvailable(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    suspend fun synthesizeSentence(
        context: Context,
        text: String,
        voiceName: String,
        rate: Float,
        pitch: Float,
        cloudProvider: String,
        cloudApiKey: String,
        timeoutMs: Long = 6_500L
    ): SynthesizedNetworkAudio? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext null
        withTimeoutOrNull(timeoutMs) {
            // 1. Optional user-configured Cloud TTS API
            if (cloudApiKey.isNotBlank() && cloudProvider != "NONE") {
                val apiResult = when (cloudProvider.uppercase()) {
                    "GOOGLE" -> synthesizeGoogleCloud(text, voiceName, rate, pitch, cloudApiKey)
                    "OPENAI" -> synthesizeOpenAi(text, rate, cloudApiKey)
                    else -> null
                }
                if (apiResult != null) return@withTimeoutOrNull apiResult
            }

            // 2. Zero-account Edge Neural Spanish WebSocket synthesis
            val edgeVoice = rawEdgeVoiceName(voiceName)
            val mp3Bytes = runCatching { synthesizeEdgeNeuralMp3(text, edgeVoice, rate, pitch) }.getOrNull()
                ?: return@withTimeoutOrNull null
            if (mp3Bytes.size < 256) return@withTimeoutOrNull null
            val pcm = decodeAudioBytesToPcm(context, mp3Bytes, "mp3") ?: return@withTimeoutOrNull null
            SynthesizedNetworkAudio(bytes = mp3Bytes, extension = "mp3", pcm = pcm)
        }
    }

    private fun synthesizeGoogleCloud(
        text: String,
        voiceName: String,
        rate: Float,
        pitch: Float,
        apiKey: String
    ): SynthesizedNetworkAudio? = runCatching {
        val url = URL("https://texttospeech.googleapis.com/v1/text:synthesize?key=${apiKey.trim()}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4500
            readTimeout = 5500
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        val lang = if (voiceName.contains("es-ES")) "es-ES" else "es-US"
        val body = JSONObject().apply {
            put("input", JSONObject().put("text", text))
            put("voice", JSONObject().put("languageCode", lang).put("ssmlGender", "NEUTRAL"))
            put(
                "audioConfig",
                JSONObject()
                    .put("audioEncoding", "LINEAR16")
                    .put("speakingRate", rate.coerceIn(0.5f, 2.0f).toDouble())
                    .put("pitch", ((pitch - 1f) * 10f).coerceIn(-6f, 6f).toDouble())
            )
        }.toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) return@runCatching null
        val respJson = JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        val b64 = respJson.optString("audioContent")
        if (b64.isBlank()) return@runCatching null
        val wavBytes = Base64.getMimeDecoder().decode(b64)
        val pcm = TtsAudioMaster.decodeWavBytes(wavBytes) ?: return@runCatching null
        SynthesizedNetworkAudio(bytes = wavBytes, extension = "wav", pcm = pcm)
    }.getOrNull()

    private fun synthesizeOpenAi(
        text: String,
        rate: Float,
        apiKey: String
    ): SynthesizedNetworkAudio? = runCatching {
        val url = URL("https://api.openai.com/v1/audio/speech")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4500
            readTimeout = 5500
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        }
        val body = JSONObject().apply {
            put("model", "tts-1")
            put("voice", "nova")
            put("input", text)
            put("response_format", "wav")
            put("speed", rate.coerceIn(0.5f, 2.0f).toDouble())
        }.toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) return@runCatching null
        val wavBytes = conn.inputStream.use { it.readBytes() }
        val pcm = TtsAudioMaster.decodeWavBytes(wavBytes) ?: return@runCatching null
        SynthesizedNetworkAudio(bytes = wavBytes, extension = "wav", pcm = pcm)
    }.getOrNull()

    private fun generateSecMsGec(): String {
        val unixSec = System.currentTimeMillis() / 1000L
        var ticks = unixSec + WIN_EPOCH_OFFSET_SEC
        ticks -= ticks % 300L
        val strToHash = "${ticks * 10_000_000L}$TRUSTED_CLIENT_TOKEN"
        val digest = MessageDigest.getInstance("SHA-256").digest(strToHash.toByteArray(Charsets.US_ASCII))
        return digest.joinToString("") { "%02X".format(it) }
    }

    private fun formatEdgeTimestamp(): String {
        val fmt = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    /**
     * Minimal RFC 6455 TLS WebSocket client talking directly to Edge Neural Read-Aloud.
     */
    private fun synthesizeEdgeNeuralMp3(
        text: String,
        edgeVoice: String,
        rate: Float,
        pitch: Float
    ): ByteArray? {
        val connId = UUID.randomUUID().toString().replace("-", "")
        val reqId = UUID.randomUUID().toString().replace("-", "")
        val secMsGec = generateSecMsGec()
        val path = "/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
            "&Sec-MS-GEC=$secMsGec" +
            "&Sec-MS-GEC-Version=1-$CHROMIUM_FULL_VERSION" +
            "&ConnectionId=$connId"

        val socket = (SSLSocketFactory.getDefault().createSocket(EDGE_HOST, EDGE_PORT) as SSLSocket).apply {
            soTimeout = 5500
            startHandshake()
        }

        return socket.use { s ->
            val out = s.getOutputStream()
            val input = BufferedInputStream(s.getInputStream())

            val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val wsKey = Base64.getEncoder().encodeToString(keyBytes)
            val handshake = buildString {
                append("GET $path HTTP/1.1\r\n")
                append("Host: $EDGE_HOST\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: $wsKey\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Pragma: no-cache\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Origin: chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold\r\n")
                append("User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0\r\n")
                append("\r\n")
            }
            out.write(handshake.toByteArray(Charsets.US_ASCII))
            out.flush()

            val headerBytes = readUntilHeaderEnd(input) ?: return@use null
            val statusLine = headerBytes.toString(Charsets.US_ASCII).lineSequence().firstOrNull().orEmpty()
            if (!statusLine.contains("101")) return@use null

            val ts = formatEdgeTimestamp()
            val configMsg = "X-Timestamp:$ts\r\n" +
                "Content-Type:application/json; charset=utf-8\r\n" +
                "Path:speech.config\r\n\r\n" +
                """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
            sendWsTextFrame(out, configMsg)

            val ratePct = ((rate - 1f) * 100f).roundToInt().coerceIn(-50, 100)
            val rateStr = if (ratePct >= 0) "+$ratePct%" else "$ratePct%"
            val pitchHz = ((pitch - 1f) * 28f).roundToInt().coerceIn(-18, 18)
            val pitchStr = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"
            val localeMatch = Regex("^[a-z]{2}-[A-Z]{2}").find(edgeVoice)?.value ?: "es-MX"

            val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$localeMatch'>" +
                "<voice name='$edgeVoice'>" +
                "<prosody pitch='$pitchStr' rate='$rateStr' volume='+0%'>" +
                escapeXml(text) +
                "</prosody></voice></speak>"
            val ssmlMsg = "X-RequestId:$reqId\r\n" +
                "Content-Type:application/ssml+xml\r\n" +
                "X-Timestamp:${ts}Z\r\n" +
                "Path:ssml\r\n\r\n" + ssml
            sendWsTextFrame(out, ssmlMsg)

            val mp3Out = ByteArrayOutputStream()
            var finished = false
            while (!finished) {
                val frame = readWsFrame(input) ?: break
                when (frame.opcode) {
                    0x1 -> {
                        val txt = frame.payload.toString(Charsets.UTF_8)
                        if (txt.contains("Path:turn.end")) {
                            finished = true
                        }
                    }
                    0x2 -> {
                        val p = frame.payload
                        if (p.size >= 2) {
                            val headerLen = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
                            val audioStart = 2 + headerLen
                            if (audioStart < p.size) {
                                mp3Out.write(p, audioStart, p.size - audioStart)
                            }
                        }
                    }
                    0x8 -> finished = true
                    0x9 -> sendWsPong(out, frame.payload)
                }
            }
            val result = mp3Out.toByteArray()
            if (result.size >= 256) result else null
        }
    }

    private fun readUntilHeaderEnd(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        val target = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < 8192) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            if (b.toByte() == target[matched]) {
                matched++
                if (matched == 4) return out.toByteArray()
            } else {
                matched = if (b.toByte() == target[0]) 1 else 0
            }
        }
        return null
    }

    private data class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun sendWsTextFrame(out: OutputStream, text: String) {
        val data = text.toByteArray(Charsets.UTF_8)
        sendWsMaskedFrame(out, 0x1, data)
    }

    private fun sendWsPong(out: OutputStream, payload: ByteArray) {
        sendWsMaskedFrame(out, 0xA, payload)
    }

    private fun sendWsMaskedFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        out.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> out.write(0x80 or len)
            len <= 65535 -> {
                out.write(0x80 or 126)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                val bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(len.toLong())
                out.write(bb.array())
            }
        }
        out.write(mask)
        val masked = ByteArray(len)
        for (i in 0 until len) {
            masked[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        }
        out.write(masked)
        out.flush()
    }

    private fun readFully(input: InputStream, count: Int): ByteArray? {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val r = input.read(buf, read, count - read)
            if (r < 0) return null
            read += r
        }
        return buf
    }

    private fun readWsFrame(input: InputStream): WsFrame? {
        val b0 = input.read()
        val b1 = input.read()
        if (b0 < 0 || b1 < 0) return null
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val ext = readFully(input, 2) ?: return null
            len = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
        } else if (len == 127L) {
            val ext = readFully(input, 8) ?: return null
            len = ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
        }
        if (len < 0 || len > 4_000_000L) return null
        val maskKey = if (masked) (readFully(input, 4) ?: return null) else null
        val payload = readFully(input, len.toInt()) ?: return null
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
            }
        }
        return WsFrame(opcode = opcode, payload = payload)
    }

    /**
     * Decodes MP3/AAC/OGG/WAV bytes into 16-bit PCM using Android MediaExtractor + MediaCodec.
     */
    fun decodeAudioBytesToPcm(context: Context, bytes: ByteArray, extension: String): PcmAudioBuffer? {
        if (extension.equals("wav", ignoreCase = true)) {
            return TtsAudioMaster.decodeWavBytes(bytes)
        }
        val tmp = File(context.cacheDir, "net_dec_${System.nanoTime()}.$extension")
        return try {
            tmp.writeBytes(bytes)
            val extractor = MediaExtractor()
            extractor.setDataSource(tmp.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) {
                extractor.release()
                return null
            }
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: run {
                extractor.release()
                return null
            }
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 24000
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx) ?: continue
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        outIdx >= 0 -> {
                            if (bufferInfo.size > 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    val chunk = ByteArray(bufferInfo.size)
                                    outBuf.get(chunk)
                                    pcmOut.write(chunk)
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                runCatching { extractor.release() }
            }

            val raw = pcmOut.toByteArray()
            val sampleCount = raw.size / 2
            if (sampleCount == 0) return null
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val shorts = ShortArray(sampleCount) { i -> bb.getShort(i * 2) }
            PcmAudioBuffer(
                samples = shorts,
                sampleRate = sampleRate.coerceIn(8000, 96000),
                channels = channels.coerceIn(1, 2)
            )
        } catch (_: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }
}
