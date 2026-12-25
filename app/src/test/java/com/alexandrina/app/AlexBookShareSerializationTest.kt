package com.alexandrina.app

import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.sharing.AlexBookManifest
import com.alexandrina.app.sharing.BookShareManager
import com.alexandrina.app.sharing.SharedBookmarkDto
import com.alexandrina.app.sharing.SharedDedicationDto
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlexBookShareSerializationTest {

    @Test
    fun `alexbook manifest preserves full dedication chain and optional highlights`() {
        val manifest = AlexBookManifest(
            title = "Pedro Páramo",
            author = "Juan Rulfo",
            description = "Clásico mexicano",
            originalFileName = "pedro_paramo.epub",
            bookFormat = "EPUB",
            treeRating = 5,
            dedicationsChain = listOf(
                SharedDedicationDto("d1", "Camila", "Mateo", "Para tus noches de lluvia.", treeRating = 5, createdAt = 100L, orderIndex = 0),
                SharedDedicationDto("d2", "Mateo", "Sofía", "Ahora te toca visitar Comala.", treeRating = 5, createdAt = 200L, orderIndex = 1)
            ),
            sharedBookmarks = listOf(
                SharedBookmarkDto(
                    chapterIndex = 0,
                    chapterTitle = "Capítulo 1",
                    sentenceIndex = 3,
                    quote = "Vine a Comala porque me dijeron que acá vivía mi padre.",
                    note = "Inicio inolvidable",
                    colorTag = "WINE"
                )
            )
        )
        val encoded = BookShareManager.json.encodeToString(manifest)
        val decoded = BookShareManager.json.decodeFromString<AlexBookManifest>(encoded)
        assertEquals("Pedro Páramo", decoded.title)
        assertEquals(5, decoded.treeRating)
        assertEquals(2, decoded.dedicationsChain.size)
        assertEquals("Camila", decoded.dedicationsChain[0].senderAlias)
        assertEquals("Sofía", decoded.dedicationsChain[1].recipientAlias)
        assertEquals(1, decoded.sharedBookmarks.size)
    }

    @Test
    fun `community card encodes and decodes compact ALEXCARD snippet inside chat message`() {
        val card = CommunityExchangeEntity(
            id = "card-42",
            kind = "REQUEST",
            bookTitle = "Rayuela",
            bookAuthor = "Julio Cortázar",
            preferredFormat = "EPUB",
            treeRating = 0,
            offerOrSeekNote = "Busco edición con capítulos completos.",
            readerAlias = "Carlos",
            contactInfo = "@carlos_lee",
            isMine = true,
            createdAt = 1700000000000L
        )
        val caption = BookShareManager.formatCommunityShareCaption(card)
        assertTrue(caption.contains(BookShareManager.ALEXCARD_PREFIX))

        val imported = BookShareManager.decodeCommunityCardText(caption)
        assertNotNull(imported)
        assertEquals("REQUEST", imported!!.kind)
        assertEquals("Rayuela", imported.bookTitle)
        assertEquals("Julio Cortázar", imported.bookAuthor)
        assertEquals("Carlos", imported.readerAlias)
        assertEquals("@carlos_lee", imported.contactInfo)
        assertEquals(false, imported.isMine)
    }
}
