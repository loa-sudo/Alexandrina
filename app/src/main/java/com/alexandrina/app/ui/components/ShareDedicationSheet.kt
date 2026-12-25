package com.alexandrina.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.R
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.sharing.BookShareManager
import com.alexandrina.app.sharing.LocalWifiBookServer
import com.alexandrina.app.sharing.QrCodeGenerator
import com.alexandrina.app.sharing.SharedBookBundle
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reusable "Ex Libris" dedication composer & 3-mode decentralized sharing sheet:
 * 1) `.alexbook` package (book + Ex Libris chain + optional highlights + postcard)
 * 2) Original file (`EPUB`/`PDF`/etc.) + Ex Libris visual postcard PNG
 * 3) Live QR code served directly over local Wi-Fi
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareDedicationSheet(
    book: BookEntity,
    defaultSenderAlias: String,
    initialRecipient: String = "",
    highlightsCount: Int = 0,
    dedicationOnlyMode: Boolean = false,
    onDismiss: () -> Unit,
    onSaveDedicationOnly: (sender: String, recipient: String, message: String, rating: Int) -> Unit,
    onBuildBundle: suspend (
        sender: String,
        recipient: String,
        message: String,
        rating: Int,
        includeHighlights: Boolean
    ) -> SharedBookBundle?,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAlexandrinaPalette.current
    val scope = rememberCoroutineScope()

    var sender by remember(book.id) { mutableStateOf(defaultSenderAlias) }
    var recipient by remember(book.id) { mutableStateOf(initialRecipient) }
    var message by remember(book.id) { mutableStateOf("") }
    var rating by remember(book.id) { mutableIntStateOf(book.rating) }
    var includeHighlights by remember(book.id) { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var activeQrBundle by remember { mutableStateOf<SharedBookBundle?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (dedicationOnlyMode) "Escribir dedicatoria Ex Libris" else "Dedicar y compartir",
                fontFamily = FontRegistry.LiterataFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                color = palette.textPrimary
            )
            Text(
                text = "«${book.title}» · ${book.author}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            // Live mini Ex Libris preview card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFFFAF9F6),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, Color(0xFF9F1239), RoundedCornerShape(14.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_alexandrina_seal),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color(0xFF9F1239)),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        "EX LIBRIS · ALEXANDRINA",
                        fontSize = 9.5.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF9F1239)
                    )
                    Spacer(Modifier.height(6.dp))
                    if (rating > 0) {
                        TreeStageGraphic(stage = rating, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = "De ${sender.ifBlank { "…" }} para ${recipient.ifBlank { "quien reciba este libro" }}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF9F1239),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "«${message.trim().ifBlank { "El conocimiento florece cuando se comparte." }}»",
                        fontFamily = FontRegistry.LiterataFamily,
                        fontStyle = FontStyle.Italic,
                        fontSize = 13.sp,
                        color = Color(0xFF1F1B18),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = sender,
                    onValueChange = { sender = it },
                    label = { Text("De (tu alias)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = recipient,
                    onValueChange = { recipient = it },
                    label = { Text("Para") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Dedicatoria o nota personal") },
                placeholder = { Text("Ej. Ojalá te acompañe tanto como a mí…") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                "Incluir árbol de calificación (${TreeRatingMeta.stageLabel(rating)})",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (step in 1..5) {
                    val active = rating == step
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) palette.accentContainer else palette.background,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (active) 1.5.dp else 0.75.dp,
                                color = if (active) palette.accent else palette.outline,
                                shape = RoundedCornerShape(10.dp)
                            )
                    ) {
                        TextButton(
                            onClick = { rating = if (active) 0 else step },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TreeStageGraphic(stage = step, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }

            if (!dedicationOnlyMode && highlightsCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Incluir mis subrayados y notas ($highlightsCount)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(checked = includeHighlights, onCheckedChange = { includeHighlights = it })
                }
            }

            if (busyLabel != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(busyLabel!!, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            } else if (dedicationOnlyMode) {
                Button(
                    onClick = {
                        onSaveDedicationOnly(sender, recipient, message, rating)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Guardar en Ex Libris")
                }
            } else {
                Button(
                    onClick = {
                        scope.launch {
                            busyLabel = "Preparando paquete .alexbook…"
                            val bundle = onBuildBundle(sender, recipient, message, rating, includeHighlights)
                            busyLabel = null
                            if (bundle != null) {
                                runCatching { BookShareManager.launchShareAlexBook(context, bundle) }
                                    .onFailure { onError("No se pudo abrir el menú de compartir.") }
                                onDismiss()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Paquete Alexandrina (.alexbook)")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busyLabel = "Preparando postal + archivo…"
                                val bundle = onBuildBundle(sender, recipient, message, rating, includeHighlights)
                                busyLabel = null
                                if (bundle != null) {
                                    runCatching { BookShareManager.launchShareOriginalWithPostcard(context, bundle) }
                                        .onFailure { onError("No se pudo compartir los archivos.") }
                                    onDismiss()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Description, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Original + postal", maxLines = 1, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busyLabel = "Abriendo QR Wi-Fi…"
                                val bundle = onBuildBundle(sender, recipient, message, rating, includeHighlights)
                                busyLabel = null
                                if (bundle != null) activeQrBundle = bundle
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.QrCode2, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("QR Wi-Fi local", maxLines = 1, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    activeQrBundle?.let { bundle ->
        LocalWifiQrDialog(
            bundle = bundle,
            onDismiss = { activeQrBundle = null }
        )
    }
}

@Composable
fun LocalWifiQrDialog(
    bundle: SharedBookBundle,
    onDismiss: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val server = remember(bundle.alexBookFile.absolutePath) { LocalWifiBookServer(bundle) }
    var shareUrl by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    DisposableEffect(server) {
        onDispose { server.close() }
    }

    LaunchedEffect(server) {
        withContext(Dispatchers.IO) {
            val url = server.start()
            if (url == null) {
                errorText = "No se detectó una red Wi-Fi local activa. Conéctate a la misma red Wi-Fi o usa el botón Compartir."
            } else {
                shareUrl = url
                qrBitmap = runCatching { QrCodeGenerator.renderQrBitmap(url, sizePx = 640) }.getOrNull()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transferencia por Wi-Fi local") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (errorText != null) {
                    Text(errorText!!, color = palette.textSecondary, textAlign = TextAlign.Center)
                } else if (qrBitmap != null && shareUrl != null) {
                    Text(
                        "Pide a la otra persona escanear este código con la cámara (mismo Wi-Fi) para descargar «${bundle.manifest.title}» y su Ex Libris.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, Color(0xFF9F1239), RoundedCornerShape(14.dp))
                            .background(Color(0xFFFAF9F6))
                            .padding(10.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "Código QR Wi-Fi local",
                            modifier = Modifier.size(210.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = shareUrl!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        textAlign = TextAlign.Center
                    )
                } else {
                    CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}
