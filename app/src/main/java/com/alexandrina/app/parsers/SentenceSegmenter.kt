package com.alexandrina.app.parsers

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class SentenceSpan(
    val index: Int,
    val paragraphIndex: Int,
    val text: String,
    val startInParagraph: Int,
    val endInParagraph: Int
)

data class ParsedChapter(
    val title: String,
    val paragraphs: List<String>,
    val audioStartMs: Long = 0L,
    val audioEndMs: Long = 0L
)

data class ParsedBook(
    val title: String,
    val author: String,
    val language: String = "es",
    val coverPath: String? = null,
    val audioDurationMs: Long = 0L,
    val chapters: List<ParsedChapter>,
    val description: String = ""
)

data class LightBookMeta(
    val title: String,
    val author: String,
    val coverPath: String? = null,
    val description: String = ""
)

object SentenceSegmenter {
    private const val MAX_UTTERANCE_CHARS = 240
    private val whitespaceRegex = Regex("\\s+")
    private val wordRegex = Regex("\\S+")

    fun segmentParagraph(text: stringSafeAlias): List<String> {
        val clean = text.replace(whitespaceRegex, " ").trim()
        if (clean.isEmpty()) return emptyList()

        val raw = mutableListOf<String>()
        try {
            val iterator = BreakIterator.getSentenceInstance(Locale("es", "ES"))
            iterator.setText(clean)
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                val seg = clean.substring(start, end).trim()
                if (seg.isNotEmpty()) raw.add(seg)
                start = end
                end = iterator.next()
            }
        } catch (_: Exception) {
            raw.clear()
        }

        if (raw.isEmpty()) {
            raw.addAll(
                clean.split(Regex("(?<=[.!?…»\"])\\s+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            )
            if (raw.isEmpty()) raw.add(clean)
        }

        val bounded = mutableListOf<String>()
        for (sentence in raw) {
            if (sentence.length <= MAX_UTTERANCE_CHARS) {
                bounded.add(sentence)
            } else {
                splitLongSentence(sentence, bounded)
            }
        }
        return bounded
    }

    private fun splitLongSentence(sentence: String, out: MutableList<String>) {
        val clauses = sentence.split(Regex("(?<=[,;:])\\s+"))
        var buffer = ""
        for (clause in clauses) {
            if (buffer.isEmpty()) {
                buffer = clause
            } else if (buffer.length + 1 + clause.length <= MAX_UTTERANCE_CHARS) {
                buffer = "$buffer $clause"
            } else {
                flushOversizedClause(buffer, out)
                buffer = clause
            }
        }
        if (buffer.isNotEmpty()) flushOversizedClause(buffer, out)
    }

    private fun flushOversizedClause(text: String, out: MutableList<String>) {
        if (text.length <= MAX_UTTERANCE_CHARS) {
            out.add(text)
            return
        }
        var chunk = ""
        for (word in text.split(" ")) {
            if (chunk.isEmpty()) {
                chunk = word
            } else if (chunk.length + 1 + word.length <= MAX_UTTERANCE_CHARS) {
                chunk = "$chunk $word"
            } else {
                out.add(chunk)
                chunk = word
            }
        }
        if (chunk.isNotEmpty()) out.add(chunk)
    }

    fun buildChapterSpans(paragraphs: List<String>): List<SentenceSpan> {
        val spans = mutableListOf<SentenceSpan>()
        var globalIdx = 0
        paragraphs.forEachIndexed { pIdx, rawPara ->
            val parts = segmentParagraph(rawPara)
            var searchFrom = 0
            for (part in parts) {
                val found = rawPara.indexOf(part, searchFrom)
                val start = if (found >= 0) found else searchFrom
                val end = min(rawPara.length, start + part.length)
                spans.add(
                    SentenceSpan(
                        index = globalIdx++,
                        paragraphIndex = pIdx,
                        text = part,
                        startInParagraph = start,
                        endInParagraph = end
                    )
                )
                searchFrom = if (found >= 0) end else searchFrom
            }
        }
        return spans
    }

    fun countWords(text: String): Int = wordRegex.findAll(text).count()

    fun estimateSecondsFromWords(words: Int, rate: Float = 1.0f): Long {
        val safeRate = max(0.5f, rate)
        return ((words / (152f * safeRate)) * 60f).roundToLong().coerceAtLeast(0L)
    }

    fun computeBookProgressPercent(
        chapterWordCounts: List<Int>,
        chapterSentenceCounts: List<Int>,
        currentChapterIndex: Int,
        currentSentenceIndex: Int,
        audioDurationMs: Long = 0L,
        audioPositionMs: Long = 0L
    ): Float {
        if (audioDurationMs > 0L) {
            return ((audioPositionMs.toFloat() / audioDurationMs.toFloat()) * 100f).coerceIn(0f, 100f)
        }
        if (chapterWordCounts.isEmpty()) return 0f
        val total = chapterWordCounts.sumOf { max(1, it) }.toFloat()
        if (total <= 0f) return 0f

        var done = 0f
        for (i in chapterWordCounts.indices) {
            val chWords = max(1, chapterWordCounts[i]).toFloat()
            if (i < currentChapterIndex) {
                done += chWords
            } else if (i == currentChapterIndex) {
                val denom = max(1, chapterSentenceCounts.getOrElse(i) { 1 }).toFloat()
                val frac = (currentSentenceIndex.toFloat() / denom).coerceIn(0f, 1f)
                done += chWords * frac
                break
            }
        }
        return ((done / total) * 100f).coerceIn(0f, 100f)
    }

    fun formatPercent(value: Float): String {
        val clamped = value.coerceIn(0f, 100f)
        if (clamped == 0f) return "0%"
        if (clamped >= 99.9f) return "100%"
        return if (clamped % 1f < 0.05f) {
            "${clamped.toInt()}%"
        } else {
            String.format(Locale.US, "%.1f%%", clamped)
        }
    }

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val rem = s % 60
        return when {
            h > 0 -> String.format(Locale.getDefault(), "%d h %02d min", h, m)
            m >= 10 -> "$m min"
            m > 0 -> String.format(Locale.getDefault(), "%d:%02d", m, rem)
            else -> String.format(Locale.getDefault(), "0:%02d", rem)
        }
    }

    fun formatClock(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.getDefault(), "%d:%02d", m, s)
        }
    }

    fun cleanText(raw: String): String {
        return raw
            .replace('\u00A0', ' ')
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun buildFallbackSynopsis(chapters: List<ParsedChapter>, maxChars: Int = 620): String {
        val skippedRe = Regex("(copyright|isbn|todos los derechos|all rights reserved|edici[oó]n digital|indice|contenido)", RegexOption.IGNORE_CASE)
        val picked = mutableListOf<String>()
        var total = 0
        for (ch in chapters.take(3)) {
            for (p in ch.paragraphs) {
                val clean = p.replace(whitespaceRegex, " ").trim()
                if (clean.length < 45) continue
                if (skippedRe.containsMatchIn(clean) && clean.length < 180) continue
                picked.add(clean)
                total += clean.length
                if (picked.size >= 3 || total >= maxChars) break
            }
            if (picked.isNotEmpty()) break
        }
        val joined = picked.joinToString("\n\n").trim()
        if (joined.length <= maxChars) return joined
        val slice = joined.substring(0, maxChars)
        val lastPeriod = maxOf(slice.lastIndexOf('.'), slice.lastIndexOf('!'), slice.lastIndexOf('?'))
        return if (lastPeriod > maxChars / 2) slice.substring(0, lastPeriod + 1)
        else slice.substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    }
}

private typealias stringSafeAlias = String
