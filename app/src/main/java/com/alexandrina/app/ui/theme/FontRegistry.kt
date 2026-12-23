package com.alexandrina.app.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.alexandrina.app.R
import com.alexandrina.app.data.db.CustomFontEntity
import java.io.File

data class FontOption(
    val id: String,
    val displayName: String,
    val isCustom: Boolean = false,
    val filePath: String? = null
)

object FontRegistry {
    const val DEFAULT_READER_FONT_ID = "literata"

    @OptIn(ExperimentalTextApi::class)
    private fun variableWeightFont(resId: Int, weight: FontWeight) = Font(
        resId = resId,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
    )

    val LiterataFamily = FontFamily(
        variableWeightFont(R.font.literata, FontWeight.Normal),
        variableWeightFont(R.font.literata, FontWeight.Medium),
        variableWeightFont(R.font.literata, FontWeight.SemiBold),
        variableWeightFont(R.font.literata, FontWeight.Bold)
    )

    val LoraFamily = FontFamily(
        variableWeightFont(R.font.lora, FontWeight.Normal),
        variableWeightFont(R.font.lora, FontWeight.Medium),
        variableWeightFont(R.font.lora, FontWeight.SemiBold),
        variableWeightFont(R.font.lora, FontWeight.Bold)
    )

    val PlusJakartaFamily = FontFamily(
        variableWeightFont(R.font.plus_jakarta_sans, FontWeight.Normal),
        variableWeightFont(R.font.plus_jakarta_sans, FontWeight.Medium),
        variableWeightFont(R.font.plus_jakarta_sans, FontWeight.SemiBold),
        variableWeightFont(R.font.plus_jakarta_sans, FontWeight.Bold)
    )

    val AtkinsonFamily = FontFamily(
        Font(R.font.atkinson_hyperlegible, FontWeight.Normal)
    )

    val builtInFonts: List<FontOption> = listOf(
        FontOption("literata", "Literata Editorial"),
        FontOption("lora", "Lora Clásica"),
        FontOption("plus_jakarta", "Plus Jakarta Sans"),
        FontOption("atkinson", "Atkinson Lectura Fácil"),
        FontOption("system_serif", "Serif del teléfono"),
        FontOption("system_sans", "Sans del teléfono"),
        FontOption("monospace", "Monoespaciada"),
    )

    private val customCache = mutableMapOf<String, FontFamily>()

    fun allOptions(customFonts: List<CustomFontEntity>): List<FontOption> {
        val customs = customFonts.map {
            FontOption(
                id = "custom:${it.id}",
                displayName = "${it.displayName} (propia)",
                isCustom = true,
                filePath = it.filePath
            )
        }
        return builtInFonts + customs
    }

    fun resolve(fontId: String, customFonts: List<CustomFontEntity>): FontFamily {
        if (fontId.startsWith("custom:")) {
            val rawId = fontId.removePrefix("custom:")
            customCache[rawId]?.let { return it }
            val entity = customFonts.firstOrNull { it.id == rawId }
            if (entity != null) {
                val file = File(entity.filePath)
                if (file.exists() && file.length() > 0) {
                    return runCatching {
                        FontFamily(Font(file)).also { customCache[rawId] = it }
                    }.getOrDefault(LiterataFamily)
                }
            }
            return LiterataFamily
        }

        return when (fontId) {
            "literata" -> LiterataFamily
            "lora" -> LoraFamily
            "plus_jakarta" -> PlusJakartaFamily
            "atkinson" -> AtkinsonFamily
            "system_serif" -> FontFamily.Serif
            "system_sans" -> FontFamily.SansSerif
            "monospace" -> FontFamily.Monospace
            else -> LiterataFamily
        }
    }

    fun clearCustomCache(fontId: String? = null) {
        if (fontId == null) customCache.clear() else customCache.remove(fontId)
    }
}
