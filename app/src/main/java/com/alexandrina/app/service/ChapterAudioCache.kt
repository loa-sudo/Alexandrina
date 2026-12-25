package com.alexandrina.app.service

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Disk cache for chapter audio synthesized via neural network voices so readers can
 * pre-download chapters on Wi-Fi and enjoy high-quality Spanish narration fully offline.
 */
object ChapterAudioCache {
    private const val ROOT_DIR = "neural_audio_cache"
    const val DEFAULT_MAX_BYTES = 160L * 1024L * 1024L

    private fun rootDir(context: Context): File = File(context.filesDir, ROOT_DIR)

    private fun safeKey(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun chapterDir(context: Context, bookId: String, chapterIdx: Int, voiceKey: String): File {
        return File(rootDir(context), "$bookId/ch_${chapterIdx}_${safeKey(voiceKey)}")
    }

    private fun findSentenceFile(context: Context, bookId: String, chapterIdx: Int, voiceKey: String, sentenceIdx: Int): File? {
        val dir = chapterDir(context, bookId, chapterIdx, voiceKey)
        if (!dir.exists()) return null
        val mp3 = File(dir, "s_$sentenceIdx.mp3")
        if (mp3.exists() && mp3.length() > 128L) return mp3
        val wav = File(dir, "s_$sentenceIdx.wav")
        if (wav.exists() && wav.length() > 128L) return wav
        return null
    }

    fun hasSentence(
        context: Context,
        bookId: String,
        chapterIdx: Int,
        voiceKey: String,
        sentenceIdx: Int
    ): Boolean = findSentenceFile(context, bookId, chapterIdx, voiceKey, sentenceIdx) != null

    fun getCachedPcm(
        context: Context,
        bookId: String,
        chapterIdx: Int,
        voiceKey: String,
        sentenceIdx: Int
    ): PcmAudioBuffer? {
        val file = findSentenceFile(context, bookId, chapterIdx, voiceKey, sentenceIdx) ?: return null
        return runCatching {
            file.setLastModified(System.currentTimeMillis())
            if (file.extension.equals("wav", ignoreCase = true)) {
                TtsAudioMaster.decodeWavFile(file)
            } else {
                OnlineNeuralTtsClient.decodeAudioBytesToPcm(context, file.readBytes(), file.extension)
            }
        }.getOrNull()
    }

    fun putCachedBytes(
        context: Context,
        bookId: String,
        chapterIdx: Int,
        voiceKey: String,
        sentenceIdx: Int,
        bytes: ByteArray,
        extension: String
    ): File? {
        if (bytes.size < 128) return null
        return runCatching {
            val dir = chapterDir(context, bookId, chapterIdx, voiceKey).apply { mkdirs() }
            val ext = extension.lowercase().trimStart('.').ifBlank { "mp3" }
            val target = File(dir, "s_$sentenceIdx.$ext")
            val tmp = File(dir, "s_$sentenceIdx.$ext.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            target
        }.getOrNull()
    }

    fun cachedSentenceCount(
        context: Context,
        bookId: String,
        chapterIdx: Int,
        voiceKey: String
    ): Int {
        val dir = chapterDir(context, bookId, chapterIdx, voiceKey)
        if (!dir.exists()) return 0
        return dir.listFiles()?.count {
            (it.extension.equals("mp3", true) || it.extension.equals("wav", true)) && it.length() > 128L
        } ?: 0
    }

    fun isChapterFullyCached(
        context: Context,
        bookId: String,
        chapterIdx: Int,
        voiceKey: String,
        sentenceCount: Int
    ): Boolean {
        if (sentenceCount <= 0) return false
        return cachedSentenceCount(context, bookId, chapterIdx, voiceKey) >= sentenceCount
    }

    fun totalCacheBytes(context: Context): Long {
        val root = rootDir(context)
        if (!root.exists()) return 0L
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearBookCache(context: Context, bookId: String) {
        runCatching { File(rootDir(context), bookId).deleteRecursively() }
    }

    fun clearAllCache(context: Context) {
        runCatching { rootDir(context).deleteRecursively() }
    }

    fun enforceLruLimit(context: Context, maxBytes: Long = DEFAULT_MAX_BYTES) {
        runCatching {
            val root = rootDir(context)
            if (!root.exists()) return
            val files = root.walkTopDown().filter { it.isFile }.toList()
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= (maxBytes * 0.85).toLong()) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
