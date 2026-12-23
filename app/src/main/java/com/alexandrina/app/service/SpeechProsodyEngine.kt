package com.alexandrina.app.service

import android.speech.tts.Voice
import java.util.Locale

data class ProsodyPlan(
    val spokenText: String,
    val rate: Float,
    val pitch: Float,
    val postPauseMs: Long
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
        Regex("\\bvol\\.", RegexOption.IGNORE_CASE) to "volumen"
    )

    private val FOOTNOTE_RE = Regex("\\[\\d{1,3}]")
    private val DIVIDER_RE = Regex("[*_\\-=]{3,}")
    private val WHITESPACE_RE = Regex("\\s+")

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
        if (!voice.isNetworkConnectionRequired) score += 12 // Fast, reliable & battery-saving offline
        if (name.contains("neural") || name.contains("wavenet") || name.contains("studio")) score += 20
        if (name.contains("legacy") || name.contains("espeak") || name.contains("compact")) score -= 25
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
            val isHigh = v.quality >= Voice.QUALITY_HIGH
            val qualityTag = when {
                isHigh && isOffline -> "Alta calidad · Local"
                isHigh -> "Natural · Red"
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

    fun normalizeForSpeech(text: String): String {
        var out = text
            .replace(DIVIDER_RE, " ")
            .replace(FOOTNOTE_RE, "")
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
