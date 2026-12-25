package com.alexandrina.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookShelfCrossRef
import com.alexandrina.app.data.db.ShelfEntity
import com.alexandrina.app.data.prefs.AppPreferences
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.ui.ScanProgressState
import com.alexandrina.app.ui.components.AlexandrinaRavenBadge
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.components.MiniTreeRatingBadge
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette

private enum class LibraryFilter(val label: String) {
    ALL("Todos"),
    IN_PROGRESS("En curso"),
    UNREAD("Sin empezar"),
    DONE("Terminados"),
    AUDIO("Audio")
}

private enum class LibrarySort(val label: String) {
    RECENT("Recientes"),
    TITLE("Título (A–Z)"),
    PROGRESS("Progreso"),
    RATING("Mejor calificados"),
    ADDED("Añadidos")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    books: List<BookEntity>,
    shelves: List<ShelfEntity>,
    memberships: List<BookShelfCrossRef>,
    prefs: AppPreferences,
    scanState: ScanProgressState,
    currentPlayingBookId: String?,
    isPlaying: Boolean,
    onPickFolder: () -> Unit,
    onRescanFolder: () -> Unit,
    onImportFiles: () -> Unit,
    onLoadSample: () -> Unit,
    onOpenBook: (BookEntity, Boolean) -> Unit,
    onTogglePlayBook: (BookEntity) -> Unit,
    onDeleteBook: (BookEntity) -> Unit,
    onGridColumnsChange: (Int) -> Unit,
    onCreateShelf: (String) -> Unit,
    onDeleteShelf: (ShelfEntity) -> Unit,
    onToggleBookInShelf: (String, String, Boolean) -> Unit,
    onQuickBackup: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onShareDedicateBook: (BookEntity) -> Unit = {}
) {
    val palette = LocalAlexandrinaPalette.current
    var selectedShelfId by remember { mutableStateOf("ALL") }
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var minRatingFilter by remember { mutableIntStateOf(0) }
    var sort by remember { mutableStateOf(LibrarySort.RECENT) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showNewShelfDialog by remember { mutableStateOf(false) }
    var newShelfName by remember { mutableStateOf("") }
    var quickActionBook by remember { mutableStateOf<BookEntity?>(null) }
    var assignShelfBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteConfirmBook by remember { mutableStateOf<BookEntity?>(null) }

    val shelfCounts = remember(books, memberships) {
        val map = mutableMapOf<String, Int>()
        memberships.forEach { ref ->
            map[ref.shelfId] = (map[ref.shelfId] ?: 0) + 1
        }
        map
    }

    val filteredBooks = remember(books, memberships, selectedShelfId, searchQuery, filter, minRatingFilter, sort) {
        val q = searchQuery.trim().lowercase()
        val inShelfIds = if (selectedShelfId == "ALL") null else {
            memberships.filter { it.shelfId == selectedShelfId }.map { it.bookId }.toSet()
        }
        books.filter { b ->
            val shelfOk = inShelfIds == null || inShelfIds.contains(b.id)
            val queryOk = q.isEmpty() || b.title.lowercase().contains(q) || b.author.lowercase().contains(q)
            val filterOk = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.IN_PROGRESS -> b.progressPercent > 0f && b.progressPercent < 99.5f
                LibraryFilter.UNREAD -> b.progressPercent == 0f
                LibraryFilter.DONE -> b.progressPercent >= 99.5f
                LibraryFilter.AUDIO -> b.format == "AUDIO"
            }
            val ratingOk = when (minRatingFilter) {
                0 -> true
                else -> b.rating >= minRatingFilter
            }
            shelfOk && queryOk && filterOk && ratingOk
        }.let { list ->
            when (sort) {
                LibrarySort.RECENT -> list.sortedByDescending { maxOf(it.lastOpenedAt, it.addedAt) }
                LibrarySort.TITLE -> list.sortedBy { it.title.lowercase() }
                LibrarySort.PROGRESS -> list.sortedByDescending { it.progressPercent }
                LibrarySort.RATING -> list.sortedWith(
                    compareByDescending<BookEntity> { it.rating }
                        .thenByDescending { maxOf(it.lastOpenedAt, it.addedAt) }
                )
                LibrarySort.ADDED -> list.sortedByDescending { it.addedAt }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Top Header (Matches reference screenshot: Title + count pill + search, filter, menu icons)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlexandrinaRavenBadge(size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Biblioteca",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.width(8.dp))
            Surface(
                color = palette.surfaceVariant,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "${filteredBooks.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenHistory) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Historial de lectura",
                    tint = palette.textPrimary
                )
            }
            IconButton(onClick = {
                searchExpanded = !searchExpanded
                if (!searchExpanded) searchQuery = ""
            }) {
                Icon(
                    imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "Filtrar por título",
                    tint = palette.textPrimary
                )
            }
            IconButton(onClick = { showFilterSheet = true }) {
                Icon(
                    imageVector = Icons.Rounded.FilterList,
                    contentDescription = "Filtros y columnas",
                    tint = palette.textPrimary
                )
            }
            Box {
                IconButton(onClick = { showOverflowMenu = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Más opciones",
                        tint = palette.textPrimary
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Seleccionar carpeta") },
                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                        onClick = { showOverflowMenu = false; onPickFolder() }
                    )
                    DropdownMenuItem(
                        text = { Text("Reescanear carpeta") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = { showOverflowMenu = false; onRescanFolder() }
                    )
                    DropdownMenuItem(
                        text = { Text("Importar archivos") },
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                        onClick = { showOverflowMenu = false; onImportFiles() }
                    )
                    DropdownMenuItem(
                        text = { Text("Nueva estantería") },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                        onClick = { showOverflowMenu = false; showNewShelfDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Respaldo rápido (.zip)") },
                        leadingIcon = { Icon(Icons.Rounded.Backup, null) },
                        onClick = { showOverflowMenu = false; onQuickBackup() }
                    )
                    DropdownMenuItem(
                        text = { Text("Añadir relato de muestra") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, null) },
                        onClick = { showOverflowMenu = false; onLoadSample() }
                    )
                }
            }
        }

        if (searchExpanded) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filtrar libros por título o autor…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Shelves tab bar (Matches reference screenshot: "Default 19" with bottom accent underline)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                ShelfTabItem(
                    label = "Principal",
                    count = books.size,
                    selected = selectedShelfId == "ALL",
                    onClick = { selectedShelfId = "ALL" }
                )
            }
            items(shelves, key = { it.id }) { shelf ->
                ShelfTabItem(
                    label = shelf.name,
                    count = shelfCounts[shelf.id] ?: 0,
                    selected = selectedShelfId == shelf.id,
                    onClick = { selectedShelfId = shelf.id },
                    onLongClick = if (shelf.id != "shelf_favorites") ({ onDeleteShelf(shelf) }) else null
                )
            }
            item {
                IconButton(
                    onClick = { showNewShelfDialog = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Crear estantería",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.outline.copy(alpha = 0.6f))
        )

        // Scan progress bar
        if (scanState.isScanning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.accentContainer)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = if (scanState.total > 0)
                        "Escaneando (${scanState.current}/${scanState.total}): ${scanState.label}"
                    else scanState.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.onAccentContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                if (scanState.total > 0) {
                    LinearProgressIndicator(
                        progress = { scanState.current.toFloat() / scanState.total.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = palette.accent
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = palette.accent)
                }
            }
        }

        // Empty state when no books yet
        if (books.isEmpty() && !scanState.isScanning) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AlexandrinaRavenBadge(size = 72.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Tu biblioteca está vacía",
                        fontFamily = FontRegistry.LiterataFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Elige la carpeta donde guardas tus libros PDF, EPUB, DOCX, FB2, TXT o audiolibros MP3/M4B y Alexandrina los mostrará aquí automáticamente.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = onPickFolder,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(0.85f)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Seleccionar carpeta de libros")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onImportFiles,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(0.85f)
                    ) {
                        Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Cargar archivos sueltos")
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onLoadSample) {
                        Text("Probar con un relato de muestra", color = palette.accent)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(prefs.gridColumns.coerceIn(2, 4)),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredBooks, key = { it.id }) { book ->
                    val activePlaying = currentPlayingBookId == book.id && isPlaying
                    BookGridCard(
                        book = book,
                        isPlaying = activePlaying,
                        onOpen = { onOpenBook(book, false) },
                        onTogglePlay = { onTogglePlayBook(book) },
                        onLongPress = { quickActionBook = book }
                    )
                }
            }
        }
    }

    // Filter & Grid Columns Sheet
    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            containerColor = palette.surface
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Mostrar y ordenar", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Spacer(Modifier.height(14.dp))
                Text("Columnas de portadas", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4).forEach { cols ->
                        FilterChip(
                            selected = prefs.gridColumns == cols,
                            onClick = { onGridColumnsChange(cols) },
                            label = { Text("$cols col.") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Estado", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LibraryFilter.entries) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Ordenar por", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LibrarySort.entries) { s ->
                        FilterChip(
                            selected = sort == s,
                            onClick = { sort = s },
                            label = { Text(s.label) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Calificación (ramas)", style = MaterialTheme.typography.labelLarge, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            0 to "Todos",
                            5 to "5 ramas",
                            4 to "4+ ramas",
                            1 to "Calificados"
                        )
                    ) { (minR, lbl) ->
                        FilterChip(
                            selected = minRatingFilter == minR,
                            onClick = { minRatingFilter = minR },
                            label = { Text(lbl) }
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
        }
    }

    // Quick Actions Sheet on Long Press
    quickActionBook?.let { book ->
        ModalBottomSheet(
            onDismissRequest = { quickActionBook = null },
            containerColor = palette.surface
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${book.author} · ${book.format} · ${SentenceSegmenter.formatPercent(book.progressPercent)}", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Spacer(Modifier.height(14.dp))
                QuickActionRow("Escuchar como audiolibro", Icons.Rounded.Headphones) {
                    quickActionBook = null
                    onOpenBook(book, true)
                }
                QuickActionRow("Abrir para leer texto", Icons.AutoMirrored.Rounded.MenuBook) {
                    quickActionBook = null
                    onOpenBook(book, false)
                }
                QuickActionRow("Dedicar y compartir", Icons.Rounded.CardGiftcard, tint = palette.accent) {
                    quickActionBook = null
                    onShareDedicateBook(book)
                }
                QuickActionRow("Asignar a estanterías", Icons.Rounded.CreateNewFolder) {
                    quickActionBook = null
                    assignShelfBook = book
                }
                QuickActionRow("Quitar de la biblioteca", Icons.Rounded.DeleteOutline, tint = palette.danger) {
                    quickActionBook = null
                    deleteConfirmBook = book
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // Assign Shelves Dialog
    assignShelfBook?.let { book ->
        AlertDialog(
            onDismissRequest = { assignShelfBook = null },
            title = { Text("Estanterías para «${book.title}»", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    shelves.forEach { shelf ->
                        val checked = memberships.any { it.bookId == book.id && it.shelfId == shelf.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleBookInShelf(book.id, shelf.id, !checked) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleBookInShelf(book.id, shelf.id, it) }
                            )
                            Text(shelf.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { assignShelfBook = null }) { Text("Listo") }
            }
        )
    }

    // New Shelf Dialog
    if (showNewShelfDialog) {
        AlertDialog(
            onDismissRequest = { showNewShelfDialog = false; newShelfName = "" },
            title = { Text("Nueva estantería") },
            text = {
                OutlinedTextField(
                    value = newShelfName,
                    onValueChange = { newShelfName = it },
                    label = { Text("Nombre (ej. Novelas, Estudio)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onCreateShelf(newShelfName)
                    newShelfName = ""
                    showNewShelfDialog = false
                }) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showNewShelfDialog = false; newShelfName = "" }) { Text("Cancelar") }
            }
        )
    }

    // Delete confirmation
    deleteConfirmBook?.let { book ->
        AlertDialog(
            onDismissRequest = { deleteConfirmBook = null },
            title = { Text("Quitar libro") },
            text = { Text("Se quitará «${book.title}» de la lista de Alexandrina. Tu archivo original en la carpeta del teléfono no se borrará.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteBook(book)
                    deleteConfirmBook = null
                }) { Text("Quitar", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmBook = null }) { Text("Cancelar") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfTabItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val palette = LocalAlexandrinaPalette.current
    Column(
        modifier = Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) palette.textPrimary else palette.textSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
            Spacer(Modifier.width(5.dp))
            Surface(
                color = if (selected) palette.accentContainer else palette.surfaceVariant,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = "$count",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) palette.accent else palette.textSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .width(54.dp)
                .height(3.dp)
                .background(
                    if (selected) palette.accent else palette.background,
                    RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    book: BookEntity,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onLongPress: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(10.dp))
                .border(0.75.dp, palette.outline.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
        ) {
            BookCoverView(
                title = book.title,
                author = book.author,
                format = book.format,
                coverPath = book.coverPath,
                coverSeed = book.coverSeed,
                modifier = Modifier.fillMaxSize()
            )

            // Top-left Percentage Badge (matching reference screenshot)
            Surface(
                color = palette.progressBadgeBg,
                shape = RoundedCornerShape(7.dp),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            ) {
                Text(
                    text = SentenceSegmenter.formatPercent(book.progressPercent),
                    color = palette.progressBadgeText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            if (book.rating > 0) {
                MiniTreeRatingBadge(
                    rating = book.rating,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            }

            // Bottom-right Play / Pause Squircle Button (matching reference screenshot)
            Surface(
                color = palette.playBadgeBg,
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(32.dp)
                    .clickable(onClick = onTogglePlay)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar ${book.title}" else "Escuchar ${book.title}",
                        tint = palette.playBadgeIcon,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                lineHeight = 16.sp
            ),
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickActionRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint ?: palette.textPrimary)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint ?: palette.textPrimary)
    }
}
