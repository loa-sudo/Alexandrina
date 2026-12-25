package com.alexandrina.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.R
import com.alexandrina.app.data.db.BookDedicationEntity
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.sharing.BookShareManager
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.components.TreeStageGraphic
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CommunityScreen(
    books: List<BookEntity>,
    exchanges: List<CommunityExchangeEntity>,
    dedications: List<BookDedicationEntity>,
    prefs: AppPreferences,
    onUpdateReaderProfile: (alias: String, contact: String) -> Unit,
    onImportPackageOrCard: () -> Unit,
    onImportCardText: (String) -> Unit,
    onCreateExchange: (
        kind: String,
        title: String,
        author: String,
        format: String,
        rating: Int,
        note: String,
        linkedBookId: String?
    ) -> Unit,
    onToggleFulfilled: (String, Boolean) -> Unit,
    onDeleteExchange: (String) -> Unit,
    onOpenShareForBook: (BookEntity, recipientPreset: String) -> Unit,
    onOpenBookDetail: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAlexandrinaPalette.current
    var section by remember { mutableIntStateOf(0) } // 0 = Intercambios, 1 = Regalar/Dedicar, 2 = Memoria Ex Libris
    var kindFilter by remember { mutableStateOf("ALL") } // ALL, REQUEST, OFFER
    var showNewCardDialog by remember { mutableStateOf(false) }
    var showPasteCardDialog by remember { mutableStateOf(false) }
    var showAliasDialog by remember { mutableStateOf(false) }
    var fulfillPickerCard by remember { mutableStateOf<CommunityExchangeEntity?>(null) }

    val filteredExchanges = remember(exchanges, kindFilter) {
        when (kindFilter) {
            "REQUEST" -> exchanges.filter { it.kind == "REQUEST" }
            "OFFER" -> exchanges.filter { it.kind == "OFFER" }
            else -> exchanges
        }
    }
    val booksById = remember(books) { books.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Header with reader alias badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Comunidad", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                Text(
                    "Comparte, solicita e intercambia libros con dedicatoria de lector a lector.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.accentContainer,
                modifier = Modifier.clickable { showAliasDialog = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        prefs.readerAlias.ifBlank { "Tu alias" },
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.Edit, null, tint = palette.accent, modifier = Modifier.size(13.dp))
                }
            }
        }

        // Quick action bar: Open received package / paste code
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onImportPackageOrCard,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Abrir .alexbook", fontSize = 12.5.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = { showPasteCardDialog = true },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pegar ficha", fontSize = 12.5.sp, maxLines = 1)
            }
        }

        // 3 clean section chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = section == 0, onClick = { section = 0 }, label = { Text("Intercambios") })
            FilterChip(selected = section == 1, onClick = { section = 1 }, label = { Text("Regalar") })
            FilterChip(selected = section == 2, onClick = { section = 2 }, label = { Text("Ex Libris") })
        }

        when (section) {
            0 -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL" to "Todas", "REQUEST" to "Busco", "OFFER" to "Ofrezco").forEach { (id, lbl) ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (kindFilter == id) palette.accent else palette.surfaceVariant,
                                modifier = Modifier.clickable { kindFilter = id }
                            ) {
                                Text(
                                    lbl,
                                    color = if (kindFilter == id) palette.onAccent else palette.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    TextButton(onClick = { showNewCardDialog = true }) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Nueva ficha")
                    }
                }

                if (filteredExchanges.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_alexandrina_seal),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(palette.accent.copy(alpha = 0.7f)),
                                modifier = Modifier.size(72.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "El conocimiento crece cuando circula",
                                fontFamily = FontRegistry.LiterataFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = palette.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Publica una ficha de «Busco» u «Ofrezco» y compártela como imagen y código por WhatsApp, Telegram o Quick Share sin crear cuentas.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = { showNewCardDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Crear primera ficha")
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredExchanges, key = { it.id }) { card ->
                            ExchangeCardItem(
                                card = card,
                                onShare = {
                                    runCatching { BookShareManager.launchShareCommunityCard(context, card) }
                                },
                                onFulfill = {
                                    if (card.kind == "REQUEST") {
                                        fulfillPickerCard = card
                                    } else {
                                        onToggleFulfilled(card.id, !card.isFulfilled)
                                    }
                                },
                                onToggleDone = { onToggleFulfilled(card.id, !card.isFulfilled) },
                                onDelete = { onDeleteExchange(card.id) }
                            )
                        }
                    }
                }
            }
            1 -> {
                if (books.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Añade libros en tu Biblioteca para poder dedicarlos y regalarlos.", color = palette.textSecondary)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(books, key = { it.id }) { b ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                                    .clickable { onOpenShareForBook(b, "") }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BookCoverView(
                                        title = b.title,
                                        author = b.author,
                                        format = b.format,
                                        coverPath = b.coverPath,
                                        coverSeed = b.coverSeed,
                                        modifier = Modifier.width(46.dp).aspectRatio(0.68f).clip(RoundedCornerShape(6.dp))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            b.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            b.author,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (b.rating > 0) {
                                        TreeStageGraphic(stage = b.rating, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Icon(Icons.Rounded.CardGiftcard, "Dedicar y compartir", tint = palette.accent)
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                if (dedications.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Aquí aparecerán las dedicatorias Ex Libris que escribas o recibas en tus libros.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val fmt = remember { SimpleDateFormat("dd MMM yyyy", Locale("es", "ES")) }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(dedications, key = { it.id }) { ded ->
                            val bk = booksById[ded.bookId]
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                    .clickable { if (bk != null) onOpenBookDetail(bk.id) }
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_alexandrina_seal),
                                            contentDescription = null,
                                            colorFilter = ColorFilter.tint(palette.accent),
                                            modifier = Modifier.size(26.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                bk?.title ?: "Libro de Alexandrina",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "De ${ded.senderAlias} para ${ded.recipientAlias} · ${fmt.format(Date(ded.createdAt))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.accent
                                            )
                                        }
                                        if (ded.treeRating > 0) {
                                            TreeStageGraphic(stage = ded.treeRating, modifier = Modifier.size(24.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "«${ded.message}»",
                                        fontFamily = FontRegistry.LiterataFamily,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 14.sp,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAliasDialog) {
        var aliasDraft by remember { mutableStateOf(prefs.readerAlias) }
        var contactDraft by remember { mutableStateOf(prefs.readerContact) }
        AlertDialog(
            onDismissRequest = { showAliasDialog = false },
            title = { Text("Tu firma de lector") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Se usa en tus dedicatorias Ex Libris y fichas de intercambio.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    OutlinedTextField(value = aliasDraft, onValueChange = { aliasDraft = it }, label = { Text("Alias o nombre") }, singleLine = true)
                    OutlinedTextField(value = contactDraft, onValueChange = { contactDraft = it }, label = { Text("Contacto opcional (Telegram, @, correo)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateReaderProfile(aliasDraft.trim(), contactDraft.trim())
                    showAliasDialog = false
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { showAliasDialog = false }) { Text("Cancelar") } }
        )
    }

    if (showPasteCardDialog) {
        var rawCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteCardDialog = false },
            title = { Text("Importar ficha de intercambio") },
            text = {
                OutlinedTextField(
                    value = rawCode,
                    onValueChange = { rawCode = it },
                    label = { Text("Pega el mensaje o código ALEXCARD:") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = rawCode.isNotBlank(),
                    onClick = {
                        onImportCardText(rawCode)
                        showPasteCardDialog = false
                    }
                ) { Text("Añadir") }
            },
            dismissButton = { TextButton(onClick = { showPasteCardDialog = false }) { Text("Cancelar") } }
        )
    }

    if (showNewCardDialog) {
        var kind by remember { mutableStateOf("REQUEST") }
        var title by remember { mutableStateOf("") }
        var author by remember { mutableStateOf("") }
        var format by remember { mutableStateOf("EPUB") }
        var note by remember { mutableStateOf("") }
        var selectedBook by remember { mutableStateOf<BookEntity?>(null) }

        AlertDialog(
            onDismissRequest = { showNewCardDialog = false },
            title = { Text("Nueva ficha comunitaria") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = kind == "REQUEST", onClick = { kind = "REQUEST" }, label = { Text("Busco libro") })
                        FilterChip(selected = kind == "OFFER", onClick = { kind = "OFFER" }, label = { Text("Ofrezco / Cambio") })
                    }
                    if (kind == "OFFER" && books.isNotEmpty()) {
                        Text("O elige rápido de tu Biblioteca:", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            books.take(2).forEach { bk ->
                                FilterChip(
                                    selected = selectedBook?.id == bk.id,
                                    onClick = {
                                        selectedBook = bk
                                        title = bk.title
                                        author = bk.author
                                        format = bk.format
                                    },
                                    label = { Text(bk.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Título del libro") }, singleLine = true)
                    OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Autor (opcional)") }, singleLine = true)
                    OutlinedTextField(value = format, onValueChange = { format = it.uppercase() }, label = { Text("Formato (EPUB, PDF…)") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Mensaje o qué ofreces a cambio") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        onCreateExchange(kind, title, author, format, selectedBook?.rating ?: 0, note, selectedBook?.id)
                        showNewCardDialog = false
                    }
                ) { Text("Publicar") }
            },
            dismissButton = { TextButton(onClick = { showNewCardDialog = false }) { Text("Cancelar") } }
        )
    }

    fulfillPickerCard?.let { reqCard ->
        AlertDialog(
            onDismissRequest = { fulfillPickerCard = null },
            title = { Text("Responder solicitud") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Elige un libro de tu biblioteca para enviárselo con dedicatoria a ${reqCard.readerAlias.ifBlank { "este lector" }}:", style = MaterialTheme.typography.bodySmall)
                    books.take(6).forEach { bk ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.background,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    fulfillPickerCard = null
                                    onOpenShareForBook(bk, reqCard.readerAlias)
                                }
                        ) {
                            Text(
                                "«${bk.title}» — ${bk.author}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { fulfillPickerCard = null }) { Text("Cerrar") }
            }
        )
    }
}

@Composable
private fun ExchangeCardItem(
    card: CommunityExchangeEntity,
    onShare: () -> Unit,
    onFulfill: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val isRequest = card.kind == "REQUEST"
    val badgeColor = if (isRequest) Color(0xFF1D4E89) else palette.accent

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surface.copy(alpha = if (card.isFulfilled) 0.72f else 1f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(999.dp), color = badgeColor.copy(alpha = 0.14f)) {
                    Text(
                        if (isRequest) "BUSCO" else "OFREZCO",
                        color = badgeColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(card.preferredFormat, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Spacer(Modifier.weight(1f))
                if (card.treeRating > 0) {
                    TreeStageGraphic(stage = card.treeRating, modifier = Modifier.size(22.dp))
                }
                if (card.isFulfilled) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.CheckCircle, "Completada", tint = palette.success, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(card.bookTitle, fontFamily = FontRegistry.LiterataFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = palette.textPrimary)
            if (card.bookAuthor.isNotBlank()) {
                Text(card.bookAuthor, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = palette.textSecondary)
            }
            if (card.offerOrSeekNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(card.offerOrSeekNote, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildString {
                    append(if (card.isMine) "Tú" else card.readerAlias.ifBlank { "Lector" })
                    if (card.contactInfo.isNotBlank()) append(" · ${card.contactInfo}")
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onShare, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Compartir", fontSize = 12.sp)
                }
                if (isRequest && !card.isFulfilled) {
                    Button(
                        onClick = onFulfill,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Enviar libro", fontSize = 12.sp)
                    }
                } else {
                    TextButton(onClick = onToggleDone) {
                        Text(if (card.isFulfilled) "Reabrir" else "Completada", fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "Eliminar", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
