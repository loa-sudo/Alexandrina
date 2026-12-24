package com.alexandrina.app.service

import android.speech.tts.Voice
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

data class ProsodyPlan(
    val spokenText: String,
    val rate: Float,
    val pitch: Float,
    val postPauseMs: Long
)

data class ClauseProsodyPlan(
    val spokenText: String,
    val rate: Float,
    val pitch: Float,
    val postPauseMs: Long,
    val isDialogue: Boolean
)

data class SentenceProsodyPlan(
    val clauses: List<ClauseProsodyPlan>,
    val totalPostPauseMs: Long
)

object SpeechProsodyEngine {

    private val REGION_LABELS = mapOf(
        "ES" to "España",
        "MX" to "México",
        "US" to "Estados Unidos",
        "AR" to "Argentina",
        "CO" to "Colombia",
        "VE" to "Venezuela",
        "CL" to "Chile",
        "PE" to "Perú",
        "UY" to "Uruguay",
        "419" to "Latinoamérica",
        "ESP" to "España",
        "MEX" to "México",
        "USA" to "Estados Unidos",
        "ARG" to "Argentina",
        "COL" to "Colombia",
        "VEN" to "Venezuela"
    )

    private val ABBREVIATION_MAP: List<Pair<Regex, String>> = listOf(
        Regex("\\bSr\\.") to "señor",
        Regex("\\bSra\\.") to "señora",
        Regex("\\bSrta\\.") to "señorita",
        Regex("\\bDr\\.") to "doctor",
        Regex("\\bDra\\.") to "doctora",
        Regex("\\bProf\\.") to "profesor",
        Regex("\\bCap\\.", RegexOption.IGNORE_CASE) to "capítulo",
        Regex("\\bpág\\.", RegexOption.IGNORE_CASE) to "página",
        Regex("\\bpágs\\.", RegexOption.IGNORE_CASE) to "páginas",
        Regex("\\bnúm\\.", RegexOption.IGNORE_CASE) to "número",
        Regex("\\betc\\.", RegexOption.IGNORE_CASE) to "etcétera",
        Regex("\\bej\\.", RegexOption.IGNORE_CASE) to "ejemplo",
        Regex("\\bUd\\.") to "usted",
        Regex("\\bUds\\.") to "ustedes",
        Regex("\\bvol\\.", RegexOption.IGNORE_CASE) to "volumen",
        Regex("\\bed\\.", RegexOption.IGNORE_CASE) to "edición",
        Regex("\\btrad\\.", RegexOption.IGNORE_CASE) to "traducción",
        Regex("\\baprox\\.", RegexOption.IGNORE_CASE) to "aproximadamente"
    )

    private val ROMAN_NUMERAL_AFTER_LABEL = Regex(
        "\\b(cap[ií]tulo|cap\\.|parte|libro|tomo|secci[oó]n|acto|escena|siglo|volumen)\\s+(XXX|XXIX|XXVIII|XXVII|XXVI|XXV|XXIV|XXIII|XXII|XXI|XX|XIX|XVIII|XVII|XVI|XV|XIV|XIII|XII|XI|X|IX|VIII|VII|VI|V|IV|III|II|I)\\b",
        RegexOption.IGNORE_CASE
    )

    private val FOOTNOTE_RE = Regex("\\[\\d{1,3}]")
    private val DIVIDER_RE = Regex("[*_\\-=]{3,}")
    private val WHITESPACE_RE = Regex("\\s+")
    private val CLAUSE_SPLIT_RE = Regex("(?<=[;:])\\s+|,\\s+(?=(?:pero|aunque|sin embargo|mientras|donde|porque)\\b)", RegexOption.IGNORE_CASE)

    /**
     * Strict Spanish-only detector handling ISO-639-1 ("es"), ISO-639-2 ("spa"),
     * language tags ("es-MX", "spa-ESP"), and internal voice names ("es-us-x-sfb-local").
     */
    fun isSpanishLocaleOrName(language: String, languageTag: String, voiceName: String): Boolean {
        val lang = language.lowercase(Locale.ROOT)
        val tag = languageTag.lowercase(Locale.ROOT).replace('_', '-')
        val name = voiceName.lowercase(Locale.ROOT).replace('_', '-')
        return lang == "es" ||
            lang == "spa" ||
            tag.startsWith("es-") ||
            tag == "es" ||
            tag.startsWith("spa-") ||
            tag == "spa" ||
            name.startsWith("es-") ||
            name.startsWith("spa-") ||
            name.contains("spanish") ||
            name.contains("espanol") ||
            name.contains("español")
    }

    fun isSpanishVoice(voice: Voice): Boolean {
        val locale = voice.locale ?: return false
        return isSpanishLocaleOrName(
            language = locale.language.orEmpty(),
            languageTag = locale.toLanguageTag().orEmpty(),
            voiceName = voice.name.orEmpty()
        )
    }

    fun regionLabel(locale: Locale): String {
        val country = locale.country.orEmpty().uppercase(Locale.ROOT)
        REGION_LABELS[country]?.let { return it }
        val tag = locale.toLanguageTag().uppercase(Locale.ROOT)
        REGION_LABELS.entries.firstOrNull { tag.contains("-${it.key}") }?.let { return it.value }
        return "Español"
    }

    fun qualityScore(voice: Voice): Int {
        val name = voice.name.orEmpty().lowercase(Locale.ROOT)
        var score = 0
        if (voice.quality >= Voice.QUALITY_VERY_HIGH) score += 50
        else if (voice.quality >= Voice.QUALITY_HIGH) score += 35
        else if (voice.quality >= Voice.QUALITY_NORMAL) score += 15
        if (!voice.isNetworkConnectionRequired) score += 10 // Fast, reliable & battery-saving offline
        if (name.contains("-x-")) score += 18 // Modern multi-speaker neural voices
        if (name.contains("neural") || name.contains("wavenet") || name.contains("studio") ||
            name.contains("piper") || name.contains("vits") || name.contains("kokoro")
        ) score += 25
        if (name.contains("-language")) score -= 15 // Legacy single-voice fallback
        if (name.contains("legacy") || name.contains("espeak") || name.contains("pico") || name.contains("compact")) {
            score -= 30
        }
        return score
    }

    fun buildFriendlySpanishVoiceList(voices: List<Voice>): List<DeviceVoiceInfo> {
        val spanishOnly = voices.filter { isSpanishVoice(it) }
        val sorted = spanishOnly.sortedWith(
            compareByDescending<Voice> { qualityScore(it) }
                .thenBy { regionLabel(it.locale ?: Locale("es")) }
                .thenBy { it.name }
        )
        val regionCounter = mutableMapOf<String, Int>()
        return sorted.map { v ->
            val locale = v.locale ?: Locale("es", "ES")
            val region = regionLabel(locale)
            val num = (regionCounter[region] ?: 0) + 1
            regionCounter[region] = num
            val isOffline = !v.isNetworkConnectionRequired
            val isHighDef = qualityScore(v) >= 45 || v.quality >= Voice.QUALITY_HIGH
            val qualityTag = when {
                isHighDef && isOffline -> "Alta definición · Local"
                isHighDef -> "Alta definición · Red"
                isOffline -> "Estándar · Local"
                else -> "Estándar · Red"
            }
            DeviceVoiceInfo(
                name = v.name,
                displayName = "Español ($region) · Voz $num",
                label = qualityTag,
                localeTag = locale.toLanguageTag(),
                isSpanish = true,
                isOffline = isOffline
            )
        }
    }

    private fun romanToInt(roman: String): Int {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50)
        val upper = roman.uppercase(Locale.ROOT)
        var total = 0
        for (i in upper.indices) {
            val cur = values[upper[i]] ?: return 0
            val next = if (i + 1 < upper.length) values[upper[i + 1]] ?: 0 else 0
            total += if (cur < next) -cur else cur
        }
        return total
    }

    fun normalizeForSpeech(text: String): String {
        var out = text
            .replace(DIVIDER_RE, " ")
            .replace(FOOTNOTE_RE, "")
            .replace("§", "sección ")
            .replace("%", " por ciento")

        // Expand literary Roman numerals before generic abbreviations
        out = ROMAN_NUMERAL_AFTER_LABEL.replace(out) { m ->
            val label = m.groupValues[1].lowercase(Locale.ROOT).let {
                if (it == "cap.") "capítulo" else it
            }
            val num = romanToInt(m.groupValues[2])
            if (num > 0) "$label $num" else m.value
        }

        for ((regex, replacement) in ABBREVIATION_MAP) {
            out = regex.replace(out, replacement)
        }

        // Soften em-dashes and guillemets into subtle natural pauses for TTS
        out = out
            .replace("—", ", ")
            .replace("–", ", ")
            .replace("«", " ")
            .replace("»", " ")
            .replace(Regex(",\\s*,"), ",")
            .replace(WHITESPACE_RE, " ")
            .trim()
        return out
    }

    private data class RawClause(
        val text: String,
        val isDialogue: Boolean,
        val isIncise: Boolean,
        val internalPauseMs: Long
    )

    private fun splitIntoBreathClauses(rawText: String, mode: String): List<RawClause> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val startsDialogue = trimmed.startsWith("—") ||
            trimmed.startsWith("–") ||
            trimmed.startsWith("«") ||
            trimmed.startsWith("\"")

        if (mode.equals("FLAT", ignoreCase = true)) {
            return listOf(RawClause(trimmed, isDialogue = startsDialogue, isIncise = false, internalPauseMs = 0L))
        }

        // Detect em-dash dialogue with narrator incises: "—Hola —dijo Elena—, qué gusto."
        if (trimmed.startsWith("—") || trimmed.startsWith("–")) {
            val dashParts = trimmed.split(Regex("[—–]"))
                .map { it.trim().trimStart(',', ';', ':').trim() }
                .filter { it.isNotEmpty() }
            if (dashParts.size >= 2) {
                val out = mutableListOf<RawClause>()
                dashParts.forEachIndexed { idx, part ->
                    val isSpeech = idx % 2 == 0
                    val isLast = idx == dashParts.lastIndex
                    out.add(
                        RawClause(
                            text = part,
                            isDialogue = isSpeech,
                            isIncise = !isSpeech,
                            internalPauseMs = if (isLast) 0L else if (isSpeech) 130L else 150L
                        )
                    )
                }
                return out
            }
        }

        // Split long narrative sentences at natural conjunction/semicolon/colon breath points
        if (trimmed.length > 82) {
            val match = CLAUSE_SPLIT_RE.findAll(trimmed).firstOrNull { m ->
                val left = m.range.first
                val right = trimmed.length - m.range.last - 1
                left >= 22 && right >= 22
            }
            if (match != null) {
                val first = trimmed.substring(0, match.range.first + if (trimmed[match.range.first] == ',' || trimmed[match.range.first] == ';' || trimmed[match.range.first] == ':') 1 else 0).trim()
                val second = trimmed.substring(match.range.last + 1).trim()
                if (first.isNotEmpty() && second.isNotEmpty()) {
                    return listOf(
                        RawClause(first, isDialogue = startsDialogue, isIncise = false, internalPauseMs = 155L),
                        RawClause(second, isDialogue = startsDialogue, isIncise = false, internalPauseMs = 0L)
                    )
                }
            }
        }

        return listOf(
            RawClause(
                text = trimmed,
                isDialogue = startsDialogue || trimmed.contains(Regex("«[^»]+»")),
                isIncise = false,
                internalPauseMs = 0L
            )
        )
    }

    /**
     * Produces a multi-clause sentence narration plan with:
     * - Em-dash dialogue vs narrator incise separation
     * - Natural internal breath pauses for long sentences
     * - Paragraph opening/closing cadence arc
     * - Deterministic subtle sentence-by-sentence anti-monotony wave
     */
    fun computeSentencePlan(
        rawText: String,
        sentenceIndex: Int,
        isChapterOpening: Boolean,
        isParagraphStart: Boolean,
        sameParagraphNext: Boolean,
        baseRate: Float,
        basePitch: Float,
        baseParagraphPauseMs: Int,
        mode: String,
        dialogueVoiceStyle: Boolean = true
    ): SentenceProsodyPlan {
        val safeRate = baseRate.coerceIn(0.5f, 2.5f)
        val safePitch = basePitch.coerceIn(0.6f, 1.4f)
        val paraExtra = if (sameParagraphNext) 0L else baseParagraphPauseMs.coerceIn(0, 1500).toLong()

        if (mode.equals("FLAT", ignoreCase = true)) {
            val spoken = normalizeForSpeech(rawText)
            val gap = (if (sameParagraphNext) 80L else 0L) + paraExtra
            return SentenceProsodyPlan(
                clauses = listOf(
                    ClauseProsodyPlan(
                        spokenText = spoken,
                        rate = safeRate,
                        pitch = safePitch,
                        postPauseMs = gap,
                        isDialogue = rawText.trimStart().let { it.startsWith("—") || it.startsWith("«") }
                    )
                ),
                totalPostPauseMs = gap
            )
        }

        val scale = if (mode.equals("NATURAL", ignoreCase = true)) 0.6f else 1.0f
        val trimmed = rawText.trim()

        var baseRateDelta = 0f
        var basePitchDelta = 0f
        var baseGap = 145L

        val isQuestion = trimmed.endsWith("?") || trimmed.contains("¿")
        val isExclamation = trimmed.endsWith("!") || trimmed.contains("¡")
        val isSuspense = trimmed.endsWith("…") || trimmed.endsWith("...")

        when {
            isChapterOpening -> {
                baseRateDelta -= 0.06f
                basePitchDelta -= 0.02f
                baseGap = 460L
            }
            isQuestion -> {
                baseRateDelta -= 0.03f
                basePitchDelta += 0.05f
                baseGap = 280L
            }
            isExclamation -> {
                baseRateDelta += 0.03f
                basePitchDelta += 0.06f
                baseGap = 250L
            }
            isSuspense -> {
                baseRateDelta -= 0.08f
                basePitchDelta -= 0.03f
                baseGap = 420L
            }
            trimmed.length > 150 -> {
                baseRateDelta -= 0.02f
                basePitchDelta -= 0.01f
                baseGap = 180L
            }
            trimmed.length < 45 -> {
                basePitchDelta += 0.01f
                baseGap = 210L
            }
        }

        // Paragraph arc cadence
        if (isParagraphStart && !isChapterOpening) {
            basePitchDelta += 0.015f
            baseRateDelta -= 0.015f
        }
        if (!sameParagraphNext) {
            basePitchDelta -= 0.025f
            baseRateDelta -= 0.035f
        }

        // Deterministic anti-monotony micro-wave across consecutive sentences
        val wavePitch = sin(sentenceIndex * 1.7).toFloat() * 0.018f
        val waveRate = cos(sentenceIndex * 1.3).toFloat() * 0.014f
        basePitchDelta += wavePitch
        baseRateDelta += waveRate

        val sentenceEndGap = (baseGap + paraExtra).coerceIn(40L, 1800L)
        val rawClauses = splitIntoBreathClauses(trimmed, mode)
        if (rawClauses.isEmpty()) {
            return SentenceProsodyPlan(
                clauses = listOf(
                    ClauseProsodyPlan(normalizeForSpeech(trimmed), safeRate, safePitch, sentenceEndGap, false)
                ),
                totalPostPauseMs = sentenceEndGap
            )
        }

        val plannedClauses = rawClauses.mapIndexed { idx, cl ->
            var rDelta = baseRateDelta
            var pDelta = basePitchDelta
            if (dialogueVoiceStyle) {
                when {
                    cl.isDialogue -> {
                        pDelta += 0.035f
                        rDelta += 0.02f
                    }
                    cl.isIncise -> {
                        pDelta -= 0.025f
                        rDelta -= 0.015f
                    }
                }
            }
            val finalRate = (safeRate * (1f + rDelta * scale)).coerceIn(0.5f, 2.5f)
            val finalPitch = (safePitch * (1f + pDelta * scale)).coerceIn(0.6f, 1.4f)
            val pause = if (idx == rawClauses.lastIndex) sentenceEndGap else cl.internalPauseMs
            ClauseProsodyPlan(
                spokenText = normalizeForSpeech(cl.text).ifBlank { cl.text },
                rate = finalRate,
                pitch = finalPitch,
                postPauseMs = pause,
                isDialogue = cl.isDialogue
            )
        }

        return SentenceProsodyPlan(
            clauses = plannedClauses,
            totalPostPauseMs = sentenceEndGap
        )
    }

    /**
     * Computes subtle per-sentence rate, pitch, and post-sentence pause modulation
     * so long Spanish audiobook sessions feel dynamic instead of robotic and flat.
     */
    fun computeProsody(
        rawText: String,
        isChapterOpening: Boolean,
        sameParagraphNext: Boolean,
        baseRate: Float,
        basePitch: Float,
        baseParagraphPauseMs: Int,
        mode: String
    ): ProsodyPlan {
        val spoken = normalizeForSpeech(rawText)
        val safeRate = baseRate.coerceIn(0.5f, 2.5f)
        val safePitch = basePitch.coerceIn(0.6f, 1.4f)
        val paraExtra = if (sameParagraphNext) 0L else baseParagraphPauseMs.coerceIn(0, 1500).toLong()

        if (mode.equals("FLAT", ignoreCase = true)) {
            return ProsodyPlan(
                spokenText = spoken,
                rate = safeRate,
                pitch = safePitch,
                postPauseMs = (if (sameParagraphNext) 80L else 0L) + paraExtra
            )
        }

        val scale = if (mode.equals("NATURAL", ignoreCase = true)) 0.6f else 1.0f
        val trimmed = rawText.trim()

        var rateDelta = 0f
        var pitchDelta = 0f
        var baseGap = 140L

        val isDialogue = trimmed.startsWith("—") ||
            trimmed.startsWith("–") ||
            trimmed.startsWith("«") ||
            trimmed.startsWith("\"") ||
            trimmed.contains(Regex("«[^»]+»"))
        val isQuestion = trimmed.endsWith("?") || trimmed.contains("¿")
        val isExclamation = trimmed.endsWith("!") || trimmed.contains("¡")
        val isSuspense = trimmed.endsWith("…") || trimmed.endsWith("...")

        when {
            isChapterOpening -> {
                rateDelta = -0.06f
                pitchDelta = -0.02f
                baseGap = 460L
            }
            isQuestion -> {
                rateDelta = -0.03f
                pitchDelta = +0.05f
                baseGap = 280L
            }
            isExclamation -> {
                rateDelta = +0.03f
                pitchDelta = +0.06f
                baseGap = 250L
            }
            isSuspense -> {
                rateDelta = -0.08f
                pitchDelta = -0.03f
                baseGap = 420L
            }
            isDialogue -> {
                rateDelta = +0.02f
                pitchDelta = +0.04f
                baseGap = 200L
            }
            trimmed.length > 150 -> {
                rateDelta = -0.02f
                pitchDelta = -0.01f
                baseGap = 180L
            }
            trimmed.length < 45 -> {
                pitchDelta = +0.01f
                baseGap = 210L
            }
        }

        val finalRate = (safeRate * (1f + rateDelta * scale)).coerceIn(0.5f, 2.5f)
        val finalPitch = (safePitch * (1f + pitchDelta * scale)).coerceIn(0.6f, 1.4f)
        val gap = (baseGap + paraExtra).coerceIn(40L, 1800L)

        return ProsodyPlan(
            spokenText = spoken,
            rate = finalRate,
            pitch = finalPitch,
            postPauseMs = gap
        )
    }
}
