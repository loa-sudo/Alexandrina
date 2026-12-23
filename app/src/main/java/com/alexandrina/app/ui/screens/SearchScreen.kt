package com.alexandrina.app.ui.screens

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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.BookmarkEntity
import com.alexandrina.app.data.db.ChapterEntity
import com.alexandrina.app.parsers.SentenceSegmenter
import com.alexandrina.app.ui.TextSearchHit
import com.alexandrina.app.ui.components.BookCoverView
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    books: List<BookEntity>,
    chapters: List<ChapterEntity>,
    bookmarks: List<BookmarkEntity>,
    textHits: List<TextSearchHit>,
    isSearchingText: Boolean,
    speechRate: Float,
    onSearchTextQuery: (String) -> Unit,
    onOpenBook: (BookEntity, Int?, Int?, Boolean) -> Unit
) {
    val palette = LocalAlexandrinaPalette.current
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("ALL") }

    LaunchedEffect(query) {
        delay(250L)
        onSearchTextQuery(query)
    }

    val q = query.trim().lowercase()
    val bookMap = remember(books) { books.associateBy { it.id } }

    val matchingChapters = remember(chapters, books, q) {
        chapters.filter { ch ->
            val b = bookMap[ch.bookId] ?: return@filter false
            q.isEmpty() || ch.title.lowercase().contains(q) || b.title.lowercase().contains(q)
        }.take(if (q.isEmpty()) 15 else 50)
    }

    val matchingBooks = remember(books, q) {
        if (q.isEmpty()) books else books.filter {
            it.title.lowercase().contains(q) || it.author.lowercase().contains(q) || it.format.lowercase().contains(q)
        }
    }

    val matchingNotes = remember(bookmarks, q) {
        if (q.isEmpty()) bookmarks.take(20) else bookmarks.filter {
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
                "Encuentra libros, capítulos o frases dentro de tus documentos.",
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
                        "CHAPTERS" to "Capítulos",
                        "TEXT" to "Texto",
                        "BOOKS" to "Libros",
                        "NOTES" to "Notas"
                    )
                ) { (id, lbl) ->
                    FilterChip(selected = scope == id, onClick = { scope = id }, label = { Text(lbl) })
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if ((scope == "ALL" || scope == "CHAPTERS") && matchingChapters.isNotEmpty()) {
                item { SectionHeader("Capítulos (${matchingChapters.size})") }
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
                        onClick = { onOpenBook(book, ch.chapterIndex, if (ch.completed) 0 else ch.lastSentenceIndex, true) }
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
                        onClick = { onOpenBook(hit.book, hit.chapterIndex, hit.sentenceIndex, true) }
                    )
                }
            }

            if ((scope == "ALL" || scope == "BOOKS") && matchingBooks.isNotEmpty()) {
                item { SectionHeader("Libros (${matchingBooks.size})") }
                items(matchingBooks, key = { it.id }) { book ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                            .clickable { onOpenBook(book, null, null, false) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BookCoverView(
                                title = book.title,
                                author = book.author,
                                format = book.format,
                                coverPath = book.coverPath,
                                coverSeed = book.coverSeed,
                                modifier = Modifier
                                    .width(40.dp)
                                    .aspectRatio(0.68f)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${book.author} · ${book.format} · ${SentenceSegmenter.formatPercent(book.progressPercent)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            if ((scope == "ALL" || scope == "NOTES") && matchingNotes.isNotEmpty()) {
                item { SectionHeader("Marcadores y notas (${matchingNotes.size})") }
                items(matchingNotes, key = { it.id }) { bm ->
                    val book = bookMap[bm.bookId]
                    SearchRow(
                        title = "${bm.bookTitle} · ${bm.chapterTitle}",
                        subtitle = bm.note.ifBlank { SentenceSegmenter.formatPercent(bm.progressPercent) },
                        snippet = "«${bm.quote}»",
                        icon = { Icon(Icons.Rounded.Bookmark, null, tint = palette.accent) },
                        onClick = { if (book != null) onOpenBook(book, bm.chapterIndex, bm.sentenceIndex, true) }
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
        }
    }
}
