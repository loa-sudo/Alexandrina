package com.alexandrina.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterSummaryRow
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.ui.TextSearchHit
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    books: List<BookEntity>,
    chapters: List<ChapterSummaryRow>,
    bookmarks: List<BookmarkEntity>,
    textHits: List<TextSearchHit>,
    isSearchingText: Boolean,
    speechRate: Float,
    onSearchTextQuery: (String) -> Unit,
    onEnsureBookChaptersLoaded: suspend (String) -> List<ChapterSummaryRow>,
    onOpenBookDetail: (BookEntity) -> Unit,
    onOpenChapter: (BookEntity, Int?, Int?, Boolean) -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    val scopeCoroutine = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("ALL") }
    var selectedBookFilterId by remember { mutableStateOf<String?>(null) }

    val expandedBookIds = remember { mutableStateMapOf<String, Boolean>() }
    val loadingBookIds = remember { mutableStateMapOf<String, Boolean>() }
    val localBookChapters = remember { mutableStateMapOf<String, List<ChapterSummaryRow>>() }
    val localChapterFilters = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(query) {
        delay(280L)
        onSearchTextQuery(query)
    }

    val q = query.trim().lowercase()
    val bookMap = remember(books) { books.associateBy { it.id } }
    val chaptersByBook = remember(chapters) { chapters.groupBy { it.bookId } }

    val matchingChapters = remember(chapters, books, q, selectedBookFilterId) {
        chapters.filter { ch ->
            val b = bookMap[ch.bookId] ?: return@filter false
            val bookMatch = selectedBookFilterId == null || ch.bookId == selectedBookFilterId
            val queryMatch = q.isEmpty() || ch.title.lowercase().contains(q) || b.title.lowercase().contains(q)
            bookMatch && queryMatch
        }.take(120)
    }

    val matchingBooks = remember(books, q) {
        if (q.isEmpty()) books else books.filter {
            it.title.lowercase().contains(q) || it.author.lowercase().contains(q) || it.format.lowercase().contains(q)
        }
    }

    val matchingNotes = remember(bookmarks, q) {
        if (q.isEmpty()) bookmarks.take(30) else bookmarks.filter {
            it.quote.lowercase().contains(q) || it.note.lowercase().contains(q) || it.bookTitle.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Buscar", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Explora libros, despliega sus capítulos o busca frases y palabras.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar libros, capítulos, frases o notas…") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, "Limpiar búsqueda")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    listOf(
                        "ALL" to "Todo",
                        "BOOKS" to "Libros",
                        "CHAPTERS" to "Capítulos",
                        "TEXT" to "Texto",
                        "NOTES" to "Notas"
                    )
                ) { (id, lbl) ->
                    FilterChip(
                        selected = scope == id,
                        onClick = {
                            scope = id
                            if (id != "CHAPTERS") selectedBookFilterId = null
                        },
                        label = { Text(lbl) }
                    )
                }
            }

            // Book filter chip bar when searching specifically by Chapters
            if (scope == "CHAPTERS" && books.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedBookFilterId == null,
                            onClick = { selectedBookFilterId = null },
                            label = { Text("Todos los libros") }
                        )
                    }
                    items(books, key = { "filter_${it.id}" }) { b ->
                        FilterChip(
                            selected = selectedBookFilterId == b.id,
                            onClick = {
                                selectedBookFilterId = b.id
                                if ((chaptersByBook[b.id].isNullOrEmpty()) && loadingBookIds[b.id] != true) {
                                    loadingBookIds[b.id] = true
                                    scopeCoroutine.launch {
                                        val loaded = onEnsureBookChaptersLoaded(b.id)
                                        localBookChapters[b.id] = loaded
                                        loadingBookIds[b.id] = false
                                    }
                                }
                            },
                            label = { Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Books with inline expandable Chapters drawer
            if ((scope == "ALL" || scope == "BOOKS") && matchingBooks.isNotEmpty()) {
                item { SectionHeader("Libros (${matchingBooks.size})") }
                items(matchingBooks, key = { it.id }) { book ->
                    val cachedForBook = localBookChapters[book.id] ?: chaptersByBook[book.id].orEmpty()
                    val isExpanded = expandedBookIds[book.id] == true
                    val isLoading = loadingBookIds[book.id] == true
                    val localFilter = localChapterFilters[book.id].orEmpty()
                    val filteredBookChapters = remember(cachedForBook, localFilter, q, scope) {
                        val fq = localFilter.trim().lowercase()
                        when {
                            fq.isNotEmpty() -> cachedForBook.filter { it.title.lowercase().contains(fq) }
                            else -> cachedForBook
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenBookDetail(book) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BookCoverView(
                                    title = book.title,
                                    author = book.author,
                                    format = book.format,
                                    coverPath = book.coverPath,
                                    coverSeed = book.coverSeed,
                                    modifier = Modifier
                                        .width(42.dp)
                                        .aspectRatio(0.68f)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        book.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${book.author} · ${book.format} · ${SentenceSegmenter.formatPercent(book.progressPercent)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        val next = !isExpanded
                                        expandedBookIds[book.id] = next
                                        if (next && cachedForBook.isEmpty() && !isLoading) {
                                            loadingBookIds[book.id] = true
                                            scopeCoroutine.launch {
                                                val loaded = onEnsureBookChaptersLoaded(book.id)
                                                localBookChapters[book.id] = loaded
                                                loadingBookIds[book.id] = false
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        text = if (cachedForBook.isNotEmpty()) "Capítulos (${cachedForBook.size})" else "Capítulos",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.accent
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Desplegar capítulos",
                                        tint = palette.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.background.copy(alpha = 0.55f))
                                ) {
                                    HorizontalDivider(color = palette.outline.copy(alpha = 0.5f))
                                    if (isLoading) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            CircularProgressIndicator(
                                                color = palette.accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "Cargando capítulos de «${book.title}»…",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = palette.textSecondary
                                            )
                                        }
                                    } else if (cachedForBook.isEmpty()) {
                                        Text(
                                            "No se encontraron capítulos en este archivo.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textSecondary,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    } else {
                                        if (cachedForBook.size > 6) {
                                            OutlinedTextField(
                                                value = localFilter,
                                                onValueChange = { localChapterFilters[book.id] = it },
                                                placeholder = { Text("Filtrar capítulos de este libro…") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                        filteredBookChapters.forEach { ch ->
                                            val est = SentenceSegmenter.estimateSecondsFromWords(ch.wordCount, speechRate)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        onOpenChapter(book, ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, false)
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (ch.completed) {
                                                    Icon(Icons.Rounded.CheckCircle, null, tint = palette.success, modifier = Modifier.size(16.dp))
                                                } else {
                                                    Text(
                                                        "${ch.chapterIndex + 1}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.textSecondary,
                                                        modifier = Modifier.width(22.dp)
                                                    )
                                                }
                                                Spacer(Modifier.width(6.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        ch.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = palette.textPrimary,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        "${SentenceSegmenter.formatDuration(est)} · ${(ch.progress * 100).toInt()}%",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.textSecondary
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        onOpenChapter(book, ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, true)
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.PlayArrow,
                                                        contentDescription = "Escuchar ${ch.title}",
                                                        tint = palette.accent,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if ((scope == "ALL" || scope == "CHAPTERS") && matchingChapters.isNotEmpty()) {
                item {
                    SectionHeader(
                        if (selectedBookFilterId != null) {
                            "Capítulos de ${bookMap[selectedBookFilterId]?.title.orEmpty()} (${matchingChapters.size})"
                        } else {
                            "Capítulos (${matchingChapters.size})"
                        }
                    )
                }
                items(matchingChapters, key = { "${it.bookId}_${it.chapterIndex}" }) { ch ->
                    val book = bookMap[ch.bookId] ?: return@items
                    val est = SentenceSegmenter.estimateSecondsFromWords(ch.wordCount, speechRate)
                    SearchRow(
                        title = ch.title,
                        subtitle = "${book.title} · Cap. ${ch.chapterIndex + 1} · ${SentenceSegmenter.formatDuration(est)}",
                        badge = if (ch.completed) "Oído" else if (ch.progress > 0f) "${(ch.progress * 100).toInt()}%" else null,
                        icon = {
                            Icon(
                                if (ch.completed) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.List,
                                null,
                                tint = if (ch.completed) palette.success else palette.accent
                            )
                        },
                        trailingAction = {
                            IconButton(
                                onClick = {
                                    onOpenChapter(book, ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, true)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "Escuchar", tint = palette.accent, modifier = Modifier.size(20.dp))
                            }
                        },
                        onClick = { onOpenChapter(book, ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, false) }
                    )
                }
            }

            if ((scope == "ALL" || scope == "TEXT") && q.length >= 3) {
                item {
                    SectionHeader(
                        if (isSearchingText) "Buscando dentro de los libros…" else "Fragmentos (${textHits.size})"
                    )
                }
                items(textHits) { hit ->
                    SearchRow(
                        title = hit.book.title,
                        subtitle = hit.chapterTitle,
                        snippet = hit.snippet,
                        icon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = palette.accent) },
                        onClick = { onOpenChapter(hit.book, hit.chapterIndex, hit.sentenceIndex, false) }
                    )
                }
            }

            if ((scope == "ALL" || scope == "NOTES") && matchingNotes.isNotEmpty()) {
                item { SectionHeader("Remarcados, vocabulario y notas (${matchingNotes.size})") }
                items(matchingNotes, key = { it.id }) { bm ->
                    val book = bookMap[bm.bookId]
                    val typeBadge = when (bm.entryType) {
                        "WORD" -> "Palabra"
                        "HIGHLIGHT" -> "Frase"
                        else -> null
                    }
                    SearchRow(
                        title = "${bm.bookTitle} · ${bm.chapterTitle}",
                        subtitle = bm.note.ifBlank { SentenceSegmenter.formatPercent(bm.progressPercent) },
                        snippet = "«${bm.quote}»",
                        badge = typeBadge,
                        icon = { Icon(Icons.Rounded.Bookmark, null, tint = palette.accent) },
                        onClick = { if (book != null) onOpenChapter(book, bm.chapterIndex, bm.sentenceIndex, false) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    val palette = LocalAlexandrinaPalette.current
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = palette.textSecondary,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun SearchRow(
    title: String,
    subtitle: String,
    snippet: String? = null,
    badge: String? = null,
    icon: @Composable () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!snippet.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(snippet, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (badge != null) {
                Surface(color = palette.accentContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(badge, style = MaterialTheme.typography.labelSmall, color = palette.accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            trailingAction?.invoke()
        }
    }
}
