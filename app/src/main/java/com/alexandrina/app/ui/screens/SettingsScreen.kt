package com.alexandrina.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.data.db.CustomFontEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.service.ChapterAudioCache
import com.alexandrina.app.service.DeviceVoiceInfo
import com.alexandrina.app.service.SoundEnhancerConfig
import com.alexandrina.app.service.TtsEngineOption
import com.alexandrina.app.ui.theme.AlexandrinaPalettes
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette

@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    customFonts: List<CustomFontEntity>,
    voices: List<DeviceVoiceInfo>,
    engines: List<TtsEngineOption>,
    activeEnginePackage: String,
    onUpdatePrefs: (syncTts: Boolean, (AppPreferences) -> AppPreferences) -> Unit,
    onPickFolder: () -> Unit,
    onRescanFolder: () -> Unit,
    onImportCustomFont: () -> Unit,
    onDeleteCustomFont: (CustomFontEntity) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onSelectTtsEngine: (String) -> Unit,
    onExportBackupZip: () -> Unit,
    onShareBackupZip: () -> Unit,
    onRestoreBackup: () -> Unit
) {
    val context = LocalContext.current
    var showSoundTuning by remember { mutableStateOf(false) }
    var showCloudApi by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableLongStateOf(ChapterAudioCache.totalCacheBytes(context)) }
    val palette = LocalAlexandrinaPalette.current
    val activeFont = remember(prefs.readerFontId, customFonts) {
        FontRegistry.resolve(prefs.readerFontId, customFonts)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Ajustes", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
            Text(
                "Personaliza colores, fuentes, carpeta de libros, voz y respaldos.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
        }

        // 1. Folder Management
        item {
            SettingsCard("Carpeta de libros", "Alexandrina lee los archivos directamente desde tu teléfono sin subir nada a internet.") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.background,
                    modifier = Modifier.fillMaxWidth().border(1.dp, palette.outline, RoundedCornerShape(10.dp))
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = palette.accent)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                prefs.libraryFolderName ?: "Sin carpeta seleccionada",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (prefs.libraryFolderUri != null) "Vinculada de forma persistente" else "Toca para elegir dónde guardas tus libros",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPickFolder,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Elegir carpeta")
                    }
                    OutlinedButton(onClick = onRescanFolder) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Escanear")
                    }
                }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Escanear al abrir la app", prefs.autoScanOnLaunch) { c ->
                    onUpdatePrefs(false) { it.copy(autoScanOnLaunch = c) }
                }
            }
        }

        // 2. Color Palettes & Grid Columns
        item {
            SettingsCard("Paletas de colores", "Editorial Vino es la paleta clara principal. Cambia cuando quieras para leer de día o de noche.") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(AlexandrinaPalettes.all, key = { it.id }) { p ->
                        val selected = prefs.paletteId == p.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = p.background,
                            modifier = Modifier
                                .width(118.dp)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) palette.accent else palette.outline,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onUpdatePrefs(false) { it.copy(paletteId = p.id) } }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(p.accent))
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(p.textPrimary))
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(p.surfaceVariant))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(p.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (p.isDark) "Oscura" else "Clara", fontSize = 10.sp, color = p.textSecondary)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Columnas en la biblioteca", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4).forEach { cols ->
                        FilterChip(
                            selected = prefs.gridColumns == cols,
                            onClick = { onUpdatePrefs(false) { it.copy(gridColumns = cols) } },
                            label = { Text("$cols columnas") }
                        )
                    }
                }
            }
        }

        // 3. Fonts & Reading Comfort
        item {
            var draftFontSize by remember(prefs.fontSizeSp) { mutableFloatStateOf(prefs.fontSizeSp) }
            var draftLineHeight by remember(prefs.lineHeightMultiplier) { mutableFloatStateOf(prefs.lineHeightMultiplier) }
            val previewAlign = when (prefs.textAlignMode) {
                "CENTER" -> TextAlign.Center
                "JUSTIFY" -> TextAlign.Justify
                else -> TextAlign.Start
            }
            SettingsCard("Fuentes y lectura", "Elige entre las tipografías editoriales incluidas o carga tus propios archivos .ttf / .otf.") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FontRegistry.allOptions(customFonts), key = { it.id }) { opt ->
                        FilterChip(
                            selected = prefs.readerFontId == opt.id,
                            onClick = { onUpdatePrefs(false) { it.copy(readerFontId = opt.id) } },
                            label = { Text(opt.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onImportCustomFont) {
                    Icon(Icons.Rounded.FontDownload, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cargar fuente propia (.ttf / .otf)")
                }
                if (customFonts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    customFonts.forEach { cf ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(cf.displayName, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                            IconButton(onClick = { onDeleteCustomFont(cf) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Quitar fuente", tint = palette.danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background,
                    modifier = Modifier.fillMaxWidth().border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                ) {
                    Text(
                        text = "«Quien escucha un capítulo despacio viaja dos veces.»",
                        fontFamily = activeFont,
                        fontSize = draftFontSize.sp,
                        lineHeight = (draftFontSize * draftLineHeight).sp,
                        fontWeight = if (prefs.readerBold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (prefs.readerItalic) FontStyle.Italic else FontStyle.Normal,
                        style = androidx.compose.ui.text.TextStyle(fontSynthesis = FontSynthesis.All),
                        textAlign = previewAlign,
                        color = palette.textPrimary,
                        modifier = Modifier.fillMaxWidth().padding(14.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("Alineación del texto", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("LEFT" to "Izquierda", "CENTER" to "Centrado", "JUSTIFY" to "Justificado").forEach { (id, lbl) ->
                        FilterChip(
                            selected = prefs.textAlignMode == id,
                            onClick = { onUpdatePrefs(false) { it.copy(textAlignMode = id, justifyText = id == "JUSTIFY") } },
                            label = { Text(lbl) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.readerBold,
                        onClick = { onUpdatePrefs(false) { it.copy(readerBold = !it.readerBold) } },
                        label = { Text("Negrita", fontWeight = FontWeight.Bold) }
                    )
                    FilterChip(
                        selected = prefs.readerItalic,
                        onClick = { onUpdatePrefs(false) { it.copy(readerItalic = !it.readerItalic) } },
                        label = { Text("Itálica", fontStyle = FontStyle.Italic) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("Tamaño: ${draftFontSize.toInt()} sp", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = draftFontSize,
                    onValueChange = { draftFontSize = it },
                    onValueChangeFinished = { onUpdatePrefs(false) { it.copy(fontSizeSp = draftFontSize) } },
                    valueRange = 12f..34f
                )
                Text("Interlineado: ${String.format("%.2f", draftLineHeight)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = draftLineHeight,
                    onValueChange = { draftLineHeight = it },
                    onValueChangeFinished = { onUpdatePrefs(false) { it.copy(lineHeightMultiplier = draftLineHeight) } },
                    valueRange = 1.3f..2.2f
                )
                ToggleRow("Seguir automáticamente la frase activa", prefs.autoScrollActiveSentence) { c ->
                    onUpdatePrefs(false) { it.copy(autoScrollActiveSentence = c) }
                }
            }
        }

        // 4. Voice & Background Playback (Simplified + Online Neural + 4-Control Sound Enhancer)
        item {
            var draftRate by remember(prefs.speechRate) { mutableFloatStateOf(prefs.speechRate) }
            var draftWarmth by remember(prefs.soundWarmth) { mutableFloatStateOf(prefs.soundWarmth) }
            var draftAntiMetallic by remember(prefs.soundAntiMetallic) { mutableFloatStateOf(prefs.soundAntiMetallic) }
            var draftRoom by remember(prefs.soundRoomAmbience) { mutableFloatStateOf(prefs.soundRoomAmbience) }
            var draftPause by remember(prefs.paragraphPauseMs) { mutableFloatStateOf(prefs.paragraphPauseMs.toFloat()) }
            var draftApiKey by remember(prefs.cloudTtsApiKey) { mutableStateOf(prefs.cloudTtsApiKey) }

            SettingsCard(
                "Voz en español y sonido",
                "Usa voces neuronales en red cuando haya conexión y mejora automáticamente las voces locales offline."
            ) {
                ToggleRow("Usar voces en red cuando haya internet", prefs.useNetworkVoices) { c ->
                    onUpdatePrefs(true) { it.copy(useNetworkVoices = c) }
                }
                Spacer(Modifier.height(8.dp))
                Text("Perfil de sonido", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "WARM" to "Cálido",
                        "NIGHT" to "Noche",
                        "CLEAR" to "Nítido"
                    ).forEach { (id, lbl) ->
                        FilterChip(
                            selected = prefs.voiceTimbrePreset == id,
                            onClick = {
                                val cfg = SoundEnhancerConfig.fromPreset(id)
                                draftWarmth = cfg.warmth
                                draftAntiMetallic = cfg.antiMetallic
                                draftRoom = cfg.roomAmbience
                                onUpdatePrefs(true) {
                                    it.copy(
                                        voiceTimbrePreset = cfg.preset,
                                        soundWarmth = cfg.warmth,
                                        soundAntiMetallic = cfg.antiMetallic,
                                        soundRoomAmbience = cfg.roomAmbience
                                    )
                                }
                            },
                            label = { Text(lbl) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Velocidad: ${String.format("%.2f", draftRate)}×", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = draftRate,
                    onValueChange = { draftRate = it },
                    onValueChangeFinished = { onUpdatePrefs(true) { it.copy(speechRate = draftRate) } },
                    valueRange = 0.5f..2.25f
                )

                // Collapsible 4-control "Mejorar sonido"
                Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showSoundTuning = !showSoundTuning }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mejorar sonido", style = MaterialTheme.typography.titleSmall, color = palette.accent, fontWeight = FontWeight.SemiBold)
                        Icon(
                            if (showSoundTuning) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = palette.accent
                        )
                    }
                    if (showSoundTuning) {
                        Text("Calidez / Graves: ${(draftWarmth * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = draftWarmth,
                            onValueChange = { draftWarmth = it },
                            onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundWarmth = draftWarmth) } },
                            valueRange = 0f..1f
                        )
                        Text("Suavizado anti-metálico: ${(draftAntiMetallic * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = draftAntiMetallic,
                            onValueChange = { draftAntiMetallic = it },
                            onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundAntiMetallic = draftAntiMetallic) } },
                            valueRange = 0f..1f
                        )
                        Text("Acústica de sala: ${(draftRoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = draftRoom,
                            onValueChange = { draftRoom = it },
                            onValueChangeFinished = { onUpdatePrefs(true) { it.copy(soundRoomAmbience = draftRoom) } },
                            valueRange = 0f..1f
                        )
                        Text("Pausas naturales: ${draftPause.toInt()} ms", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = draftPause,
                            onValueChange = { draftPause = it },
                            onValueChangeFinished = { onUpdatePrefs(true) { it.copy(paragraphPauseMs = draftPause.toInt()) } },
                            valueRange = 0f..1200f
                        )
                        ToggleRow("Diferenciar diálogos del narrador", prefs.dialogueVoiceStyle) { c ->
                            onUpdatePrefs(true) { it.copy(dialogueVoiceStyle = c) }
                        }
                        if (engines.size > 1) {
                            Spacer(Modifier.height(6.dp))
                            Text("Motor local de respaldo", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                            Spacer(Modifier.height(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(engines, key = { it.packageName }) { eng ->
                                    val selected = activeEnginePackage == eng.packageName || prefs.ttsEnginePackage == eng.packageName
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectTtsEngine(eng.packageName) },
                                        label = { Text(eng.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                            }
                        }
                    }
                }

                ToggleRow("Avanzar al siguiente capítulo automáticamente", prefs.autoAdvanceChapter) { c ->
                    onUpdatePrefs(false) { it.copy(autoAdvanceChapter = c) }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Caché offline: ${ChapterAudioCache.formatBytes(cacheBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    TextButton(onClick = {
                        ChapterAudioCache.clearAllCache(context)
                        cacheBytes = 0L
                    }) { Text("Limpiar caché") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${voices.size} ${if (voices.size == 1) "voz en español" else "voces en español"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    TextButton(onClick = { onPreviewVoice(prefs.ttsVoiceName) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Probar voz")
                    }
                }

                // Collapsed optional Cloud API key section
                Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showCloudApi = !showCloudApi }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "API de voz en la nube (opcional)",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textSecondary
                        )
                        Icon(
                            if (showCloudApi) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = palette.textSecondary
                        )
                    }
                    if (showCloudApi) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("NONE" to "Automático", "GOOGLE" to "Google", "OPENAI" to "OpenAI").forEach { (id, lbl) ->
                                FilterChip(
                                    selected = prefs.cloudTtsProvider == id,
                                    onClick = { onUpdatePrefs(true) { it.copy(cloudTtsProvider = id) } },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                        if (prefs.cloudTtsProvider != "NONE") {
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = draftApiKey,
                                onValueChange = { draftApiKey = it },
                                label = { Text("Llave API (${prefs.cloudTtsProvider})") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(onClick = { onUpdatePrefs(true) { it.copy(cloudTtsApiKey = draftApiKey.trim()) } }) {
                                Text("Guardar llave")
                            }
                        }
                    }
                }
            }
        }

        // 5. Backup & Restore
        item {
            SettingsCard("Respaldos y restauración", "Guarda tu progreso, estanterías, marcadores, historial, ajustes y fuentes propias en un archivo ZIP.") {
                ToggleRow("Auto-respaldo JSON en tu carpeta de libros", prefs.autoBackupToFolder) { c ->
                    onUpdatePrefs(false) { it.copy(autoBackupToFolder = c) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onExportBackupZip,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Backup, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exportar ZIP")
                    }
                    OutlinedButton(onClick = onShareBackupZip) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Compartir")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onRestoreBackup, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restaurar respaldo (.zip o .json)")
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontFamily = FontRegistry.LiterataFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.textPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalAlexandrinaPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
