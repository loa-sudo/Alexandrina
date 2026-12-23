package com.alexandrina.app

import com.alexandrina.app.parsers.SentenceSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSegmenterTest {

    @Test
    fun splitsSpanishSentencesCleanly() {
        val text = "Había una vez un faro antiguo. ¿Quién encendía su luz? Nadie lo sabía, pero siempre brillaba."
        val sentences = SentenceSegmenter.segmentParagraph(text)
        assertTrue(sentences.size >= 3)
        assertTrue(sentences.first().contains("faro antiguo"))
    }

    @Test
    fun boundsLongSentenceUnderTtsLimit() {
        val longClause = List(40) { "palabra$it" }.joinToString(" ") + "."
        val chunks = SentenceSegmenter.segmentParagraph(longClause)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 240 })
    }

    @Test
    fun computesBookProgressAcrossChapters() {
        val pctStart = SentenceSegmenter.computeBookProgressPercent(
            chapterWordCounts = listOf(100, 100),
            chapterSentenceCounts = listOf(10, 10),
            currentChapterIndex = 0,
            currentSentenceIndex = 0
        )
        assertEquals(0f, pctStart, 0.01f)

        val pctMid = SentenceSegmenter.computeBookProgressPercent(
            chapterWordCounts = listOf(100, 100),
            chapterSentenceCounts = listOf(10, 10),
            currentChapterIndex = 1,
            currentSentenceIndex = 5
        )
        assertEquals(75f, pctMid, 0.01f)
    }

    @Test
    fun formatsPercentAndClockCorrectly() {
        assertEquals("0%", SentenceSegmenter.formatPercent(0f))
        assertEquals("58.5%", SentenceSegmenter.formatPercent(58.5f))
        assertEquals("100%", SentenceSegmenter.formatPercent(99.95f))
        assertEquals("1:05", SentenceSegmenter.formatClock(65_000L))
        assertEquals("1:02:03", SentenceSegmenter.formatClock(3723_000L))
    }
}
