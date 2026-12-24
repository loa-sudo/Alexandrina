package com.alexandrina.app

import com.alexandrina.app.service.SpeechProsodyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechProsodyEngineTest {

    @Test
    fun detectsSpanishLocalesIncludingIso6392AndRejectsForeignVoices() {
        assertTrue(SpeechProsodyEngine.isSpanishLocaleOrName("es", "es-ES", "es-es-x-eea-local"))
        assertTrue(SpeechProsodyEngine.isSpanishLocaleOrName("es", "es-MX", "es-mx-1"))
        assertTrue(SpeechProsodyEngine.isSpanishLocaleOrName("spa", "spa-MEX", "voice_1"))
        assertTrue(SpeechProsodyEngine.isSpanishLocaleOrName("spa", "spa-ESP", "default"))
        assertTrue(SpeechProsodyEngine.isSpanishLocaleOrName("", "es-419", "latam"))

        assertFalse(SpeechProsodyEngine.isSpanishLocaleOrName("ar", "ar-SA", "ar-xa-x-arz-local"))
        assertFalse(SpeechProsodyEngine.isSpanishLocaleOrName("hi", "hi-IN", "hi-in-x-hia-local"))
        assertFalse(SpeechProsodyEngine.isSpanishLocaleOrName("en", "en-US", "en-us-x-sfg-local"))
        assertFalse(SpeechProsodyEngine.isSpanishLocaleOrName("pt", "pt-BR", "pt-br-1"))
    }

    @Test
    fun normalizesAbbreviationsFootnotesAndDividers() {
        val raw = "El Dr. Morales y la Sra. Gómez revisaron el Cap. 3, pág. 12 [12] *** con calma."
        val normalized = SpeechProsodyEngine.normalizeForSpeech(raw)

        assertTrue(normalized.contains("doctor Morales"))
        assertTrue(normalized.contains("señora Gómez"))
        assertTrue(normalized.contains("capítulo 3"))
        assertTrue(normalized.contains("página 12"))
        assertFalse(normalized.contains("[12]"))
        assertFalse(normalized.contains("***"))
    }

    @Test
    fun modulatesProsodyBasedOnModeAndPunctuation() {
        val flatPlan = SpeechProsodyEngine.computeProsody(
            rawText = "¿Dónde está el faro?",
            isChapterOpening = true,
            sameParagraphNext = true,
            baseRate = 1.1f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "FLAT"
        )
        assertEquals(1.1f, flatPlan.rate, 0.001f)
        assertEquals(1.0f, flatPlan.pitch, 0.001f)

        val neutralPlan = SpeechProsodyEngine.computeProsody(
            rawText = "El viento del norte recorría los cristales altos de la sala principal mientras la lluvia caía sin prisa.",
            isChapterOpening = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )

        val questionPlan = SpeechProsodyEngine.computeProsody(
            rawText = "¿Dónde está el faro?",
            isChapterOpening = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        assertTrue(questionPlan.pitch > neutralPlan.pitch)

        val exclamationPlan = SpeechProsodyEngine.computeProsody(
            rawText = "¡Qué alegría verte!",
            isChapterOpening = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        assertTrue(exclamationPlan.pitch > neutralPlan.pitch)

        val suspensePlan = SpeechProsodyEngine.computeProsody(
            rawText = "No sabía qué decir…",
            isChapterOpening = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        assertTrue(suspensePlan.rate < neutralPlan.rate)
        assertTrue(suspensePlan.postPauseMs > neutralPlan.postPauseMs)

        val openingPlan = SpeechProsodyEngine.computeProsody(
            rawText = "Había una vez un puerto antiguo en la costa.",
            isChapterOpening = true,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        assertTrue(openingPlan.rate < neutralPlan.rate)
        assertTrue(openingPlan.postPauseMs > neutralPlan.postPauseMs)
    }

    @Test
    fun expandsLiteraryRomanNumeralsAndExtraAbbreviations() {
        val raw = "Capítulo IV: El siglo XIX según la ed. de 1920, aprox. 50% del tomo IX."
        val norm = SpeechProsodyEngine.normalizeForSpeech(raw)
        assertTrue("Got: $norm", norm.contains("capítulo 4"))
        assertTrue("Got: $norm", norm.contains("siglo 19"))
        assertTrue("Got: $norm", norm.contains("edición"))
        assertTrue("Got: $norm", norm.contains("aproximadamente"))
        assertTrue("Got: $norm", norm.contains("por ciento"))
        assertTrue("Got: $norm", norm.contains("tomo 9"))
    }

    @Test
    fun splitsDialogueIncisesAndVariesConsecutiveSentences() {
        val line = "—No hace falta —explicó Elena—, todo está aquí."
        val plan = SpeechProsodyEngine.computeSentencePlan(
            rawText = line,
            sentenceIndex = 2,
            isChapterOpening = false,
            isParagraphStart = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE",
            dialogueVoiceStyle = true
        )
        assertTrue("Expected at least 3 clauses, got ${plan.clauses.size}", plan.clauses.size >= 3)
        assertTrue(plan.clauses[0].isDialogue)
        assertFalse(plan.clauses[1].isDialogue)
        assertTrue(plan.clauses[2].isDialogue)
        assertTrue("Dialogue pitch should be brighter than narrator incise", plan.clauses[0].pitch > plan.clauses[1].pitch)

        val sA = SpeechProsodyEngine.computeSentencePlan(
            rawText = "El faro iluminaba la bahía en silencio.",
            sentenceIndex = 1,
            isChapterOpening = false,
            isParagraphStart = false,
            sameParagraphNext = true,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        val sB = SpeechProsodyEngine.computeSentencePlan(
            rawText = "El faro iluminaba la bahía en silencio.",
            sentenceIndex = 4,
            isChapterOpening = false,
            isParagraphStart = false,
            sameParagraphNext = false,
            baseRate = 1.0f,
            basePitch = 1.0f,
            baseParagraphPauseMs = 380,
            mode = "EXPRESSIVE"
        )
        assertTrue(
            "Expected anti-monotony pitch/rate difference between sentences",
            sA.clauses.first().pitch != sB.clauses.first().pitch || sA.clauses.first().rate != sB.clauses.first().rate
        )
        assertTrue(sB.totalPostPauseMs > sA.totalPostPauseMs)
    }
}
