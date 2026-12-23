package com.alexandrina.app.parsers

import android.content.Context
import com.alexandrina.app.data.ChapterTextStore
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.ChapterEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object SampleBookGenerator {
    private val json = Json { encodeDefaults = true }

    fun createSample(context: Context? = null): Pair<BookEntity, List<ChapterEntity>> {
        val bookId = "alexandrina_sample_lighthouse"
        val rawChapters = listOf(
            "Capítulo 1 · La sala de los mapas" to listOf(
                "En el extremo norte de la bahía, donde el viento salino pulía las piedras del malecón, se levantaba una biblioteca con ventanales altos mirando al mar. Nadie recordaba quién había pintado de rojo vino la puerta principal, pero todos coincidían en que el color invitaba a entrar cuando empezaba a llover.",
                "Elena abrió su cuaderno de lectura sobre la mesa de roble. A su alrededor reposaban libros de viaje, cartas náuticas y pequeños estuches que guardaban cintas grabadas por antiguos navegantes. Cada historia podía leerse con la vista o escucharse al caer la tarde.",
                "Aquella noche descubrió una carpeta olvidada tras el tercer estante. En la etiqueta solo había una frase escrita con tinta oscura: «Quien escucha un capítulo despacio viaja dos veces»."
            ),
            "Capítulo 2 · Voces entre las olas" to listOf(
                "Al conectar el pequeño altavoz de bronce, la sala se llenó de una narración pausada. La voz describía cómo los fareros intercambiaban novelas de puerto en puerto, marcando siempre la frase exacta donde había quedado el último lector.",
                "«No hace falta recordar la página», explicaba el narrador con serenidad. «Basta con guardar el hilo en un marcador y volver a encender la lámpara cuando el día vuelva a calmarse.»",
                "Afuera, el haz del faro barría el horizonte cada diez segundos. Dentro, Elena subrayó un párrafo y escribió su primera nota en el margen."
            ),
            "Capítulo 3 · El siguiente estante" to listOf(
                "Antes de marcharse, Elena dejó el libro en su estantería de favoritos y comprobó que el progreso quedaba registrado al milímetro. Al día siguiente podría continuar mientras caminaba junto al muelle, incluso con el teléfono guardado en el bolsillo.",
                "La puerta de rojo vino se cerró con un golpe suave. Sobre la cubierta de madera, Alexandrina aguardaba en silencio el próximo capítulo."
            )
        )

        var totalWords = 0
        val chapters = rawChapters.mapIndexed { idx, (title, paras) ->
            val spans = SentenceSegmenter.buildChapterSpans(paras)
            val wc = paras.sumOf { SentenceSegmenter.countWords(it) }
            totalWords += wc
            if (context != null) {
                ChapterTextStore.writeChapterParagraphs(context, bookId, idx, paras)
            }
            ChapterEntity(
                bookId = bookId,
                chapterIndex = idx,
                title = title,
                paragraphsJson = if (context != null) "" else json.encodeToString(paras),
                wordCount = wc,
                sentenceCount = spans.size.coerceAtLeast(1)
            )
        }

        val book = BookEntity(
            id = bookId,
            sourceUri = "sample://lighthouse",
            fileName = "la-biblioteca-junto-al-faro.epub",
            relativePath = "muestra/la-biblioteca-junto-al-faro.epub",
            fileSize = 42000L,
            title = "La biblioteca junto al faro",
            author = "Alexandrina · Muestra",
            format = "EPUB",
            coverPath = null,
            coverSeed = 0,
            language = "es",
            description = "En el extremo norte de la bahía se alza una biblioteca de puerta rojo vino donde cada historia puede leerse en silencio o escucharse con el sonido del mar. Una breve muestra para probar voces en español, remarcados libres, búsqueda por capítulos y diccionario.",
            totalChapters = chapters.size,
            totalWords = totalWords,
            isParsed = true,
            addedAt = System.currentTimeMillis(),
            lastOpenedAt = System.currentTimeMillis(),
            isSample = true
        )
        return book to chapters
    }
}
