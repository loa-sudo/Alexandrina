package com.alexandrina.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.alexandrina.app.R
import com.alexandrina.app.data.db.CommunityExchangeEntity
import com.alexandrina.app.ui.components.TreeRatingMeta
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Renders editorial PNG postcards for:
 * 1) "Ex Libris" book dedication frontispieces (1080x1350)
 * 2) Community "Busco / Ofrezco" exchange cards (1080x1080)
 */
object ExLibrisCardRenderer {
    private const val CREAM = "#FAF9F6"
    private const val WINE = "#9F1239"
    private const val WINE_SOFT = "#F3E4E8"
    private const val INK = "#1F1B18"
    private const val MUTED = "#655A54"

    private fun serifTypeface(context: Context, bold: Boolean = false): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, R.font.literata) }.getOrNull()
            ?: Typeface.SERIF
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun sansTypeface(context: Context, bold: Boolean = false): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()
            ?: Typeface.SANS_SERIF
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun drawSeal(context: Context, canvas: Canvas, cx: Float, top: Float, sizePx: Float, tintColor: Int) {
        val seal = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_alexandrina_seal)
        }.getOrNull() ?: return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        }
        val dest = RectF(cx - sizePx / 2f, top, cx + sizePx / 2f, top + sizePx)
        canvas.drawBitmap(seal, Rect(0, 0, seal.width, seal.height), dest, paint)
        seal.recycle()
    }

    private fun drawTree(canvas: Canvas, cx: Float, top: Float, sizePx: Float, rating: Int) {
        val s = rating.coerceIn(0, 5)
        if (s == 0) return
        val groundY = top + sizePx * 0.88f
        val left = cx - sizePx / 2f
        val trunkColor = when (s) {
            1 -> Color.parseColor("#7B6251")
            2 -> Color.parseColor("#6B5342")
            else -> Color.parseColor("#543C2E")
        }
        val leafColor = when (s) {
            1 -> Color.TRANSPARENT
            2 -> Color.parseColor("#8FA36B")
            3 -> Color.parseColor("#5E8C61")
            4 -> Color.parseColor("#3F7A52")
            else -> Color.parseColor("#2B6B46")
        }
        val hiLeaf = if (s == 5) Color.parseColor("#4D9464") else Color.parseColor("#5E9A6E")

        val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trunkColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (sizePx * (0.055f + s * 0.01f)).coerceAtLeast(3f)
        }
        val branchPaint = Paint(trunkPaint).apply {
            strokeWidth = (trunkPaint.strokeWidth * 0.68f).coerceAtLeast(2.2f)
        }
        val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = leafColor }
        val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hiLeaf }

        // Ground
        canvas.drawLine(left + sizePx * 0.2f, groundY, left + sizePx * 0.8f, groundY, branchPaint)

        // Root flares
        if (s >= 4) {
            canvas.drawLine(cx, groundY - sizePx * 0.06f, cx - sizePx * 0.14f, groundY, branchPaint)
            canvas.drawLine(cx, groundY - sizePx * 0.06f, cx + sizePx * 0.14f, groundY, branchPaint)
        }

        // Trunk
        val path = Path().apply {
            moveTo(cx, groundY)
            when (s) {
                1 -> quadTo(cx - sizePx * 0.06f, top + sizePx * 0.64f, cx + sizePx * 0.04f, top + sizePx * 0.42f)
                2 -> quadTo(cx - sizePx * 0.04f, top + sizePx * 0.62f, cx, top + sizePx * 0.36f)
                else -> quadTo(cx - sizePx * 0.015f, top + sizePx * 0.60f, cx, top + sizePx * (0.34f - (s - 3) * 0.03f))
            }
        }
        canvas.drawPath(path, trunkPaint)

        if (s >= 1) {
            val sx = if (s == 1) cx - sizePx * 0.01f else cx
            val sy = top + sizePx * (if (s == 1) 0.56f else 0.60f)
            val ex = cx + sizePx * (if (s == 1) 0.24f else 0.25f)
            val ey = top + sizePx * (if (s == 1) 0.43f else 0.44f)
            canvas.drawLine(sx, sy, ex, ey, branchPaint)
            if (s >= 2) canvas.drawCircle(ex, ey, sizePx * (if (s == 2) 0.075f else 0.115f), leafPaint)
        }
        if (s >= 2) {
            val ex = cx - sizePx * 0.24f
            val ey = top + sizePx * 0.39f
            canvas.drawLine(cx, top + sizePx * 0.54f, ex, ey, branchPaint)
            canvas.drawCircle(ex, ey, sizePx * (if (s == 2) 0.068f else 0.118f), leafPaint)
        }
        if (s >= 3) {
            val ex = cx + sizePx * 0.02f
            val ey = top + sizePx * 0.21f
            canvas.drawLine(cx, top + sizePx * 0.37f, ex, ey, branchPaint)
            canvas.drawCircle(ex, ey, sizePx * (if (s == 3) 0.13f else 0.155f), leafPaint)
        }
        if (s >= 4) {
            val ex = cx - sizePx * 0.20f
            val ey = top + sizePx * 0.25f
            canvas.drawLine(cx, top + sizePx * 0.40f, ex, ey, branchPaint)
            canvas.drawCircle(ex, ey, sizePx * 0.135f, hiPaint)
        }
        if (s >= 5) {
            val ex = cx + sizePx * 0.22f
            val ey = top + sizePx * 0.26f
            canvas.drawLine(cx, top + sizePx * 0.40f, ex, ey, branchPaint)
            canvas.drawCircle(ex, ey, sizePx * 0.14f, hiPaint)
            canvas.drawCircle(cx, top + sizePx * 0.26f, sizePx * 0.17f, leafPaint)
            canvas.drawCircle(cx - sizePx * 0.08f, top + sizePx * 0.20f, sizePx * 0.11f, hiPaint)
        }
    }

    private fun drawDoubleFrame(canvas: Canvas, w: Float, h: Float, wine: Int) {
        val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wine; style = Paint.Style.STROKE; strokeWidth = 6f
        }
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wine; style = Paint.Style.STROKE; strokeWidth = 2f; alpha = 165
        }
        canvas.drawRect(36f, 36f, w - 36f, h - 36f, outer)
        canvas.drawRect(54f, 54f, w - 54f, h - 54f, inner)

        val diamond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = wine; style = Paint.Style.FILL }
        val corners = listOf(54f to 54f, w - 54f to 54f, 54f to h - 54f, w - 54f to h - 54f)
        for ((x, y) in corners) {
            val p = Path().apply {
                moveTo(x, y - 10f); lineTo(x + 10f, y); lineTo(x, y + 10f); lineTo(x - 10f, y); close()
            }
            canvas.drawPath(p, diamond)
        }
    }

    private fun drawWrapped(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        xLeft: Float,
        yTop: Float,
        maxWidth: Int,
        align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER,
        maxLines: Int = 6
    ): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(align)
            .setLineSpacing(6f, 1.18f)
            .setMaxLines(maxLines)
            .build()
        canvas.save()
        canvas.translate(xLeft, yTop)
        layout.draw(canvas)
        canvas.restore()
        return yTop + layout.height
    }

    fun renderExLibrisPostcard(
        context: Context,
        bookTitle: String,
        bookAuthor: String,
        senderAlias: String,
        recipientAlias: String,
        message: String,
        treeRating: Int,
        createdAtMs: Long,
        chainCount: Int = 1
    ): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val wine = Color.parseColor(WINE)
        val ink = Color.parseColor(INK)
        val muted = Color.parseColor(MUTED)

        canvas.drawColor(Color.parseColor(CREAM))
        drawDoubleFrame(canvas, w.toFloat(), h.toFloat(), wine)

        val cx = w / 2f
        val serifBold = serifTypeface(context, bold = true)
        val serifReg = serifTypeface(context, bold = false)
        val serifItalic = Typeface.create(serifReg, Typeface.ITALIC)
        val sansBold = sansTypeface(context, bold = true)
        val sansReg = sansTypeface(context, bold = false)

        // Raven engraving seal
        drawSeal(context, canvas, cx, 86f, 230f, wine)

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wine; typeface = sansBold; textSize = 26f; textAlign = Paint.Align.CENTER; letterSpacing = 0.22f
        }
        canvas.drawText("EX LIBRIS · ALEXANDRINA", cx, 355f, labelPaint)

        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = wine; strokeWidth = 2f; alpha = 120 }
        canvas.drawLine(250f, 382f, w - 250f, 382f, rulePaint)

        // Book title & author
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; typeface = serifBold; textSize = 54f
        }
        var y = drawWrapped(canvas, bookTitle, titlePaint, 110f, 412f, w - 220, maxLines = 3)

        val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted; typeface = serifItalic; textSize = 32f
        }
        y = drawWrapped(canvas, bookAuthor, authorPaint, 120f, y + 14f, w - 240, maxLines = 2)

        // Tree rating graphic
        if (treeRating > 0) {
            drawTree(canvas, cx, y + 26f, 126f, treeRating)
            val ratePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = muted; typeface = sansBold; textSize = 22f; textAlign = Paint.Align.CENTER
            }
            canvas.drawText(TreeRatingMeta.stageLabel(treeRating), cx, y + 172f, ratePaint)
            y += 196f
        } else {
            y += 38f
        }

        // Dedication card box
        val fromStr = senderAlias.ifBlank { "Un lector de Alexandrina" }
        val toStr = recipientAlias.ifBlank { "Quien reciba estas páginas" }
        val quote = message.trim().ifBlank { "El conocimiento florece cuando se comparte." }
        val boxTop = y + 20f
        val boxBottom = (h - 190f).coerceAtLeast(boxTop + 260f)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(WINE_SOFT); alpha = 140 }
        canvas.drawRoundRect(RectF(108f, boxTop, w - 108f, boxBottom), 28f, 28f, boxPaint)

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wine; typeface = sansBold; textSize = 26f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("De: $fromStr", cx, boxTop + 56f, metaPaint)
        canvas.drawText("Para: $toStr", cx, boxTop + 96f, metaPaint)

        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; typeface = serifItalic; textSize = 34f
        }
        drawWrapped(canvas, "«$quote»", quotePaint, 150f, boxTop + 132f, w - 300, maxLines = 6)

        // Footer date + reader chain info
        val dateStr = SimpleDateFormat("dd 'de' MMMM 'de' yyyy", Locale("es", "ES")).format(Date(createdAtMs))
        val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted; typeface = sansReg; textSize = 24f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText(dateStr, cx, h - 122f, footPaint)
        if (chainCount > 1) {
            val chainPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = wine; typeface = sansBold; textSize = 21f; textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Cadena Ex Libris: $chainCount lectores", cx, h - 86f, chainPaint)
        }
        return bmp
    }

    fun renderCommunityCard(context: Context, card: CommunityExchangeEntity): Bitmap {
        val w = 1080
        val h = 1080
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val wine = Color.parseColor(WINE)
        val ink = Color.parseColor(INK)
        val muted = Color.parseColor(MUTED)
        val isRequest = card.kind == "REQUEST"

        canvas.drawColor(Color.parseColor(CREAM))
        drawDoubleFrame(canvas, w.toFloat(), h.toFloat(), wine)

        val cx = w / 2f
        val serifBold = serifTypeface(context, bold = true)
        val serifItalic = Typeface.create(serifTypeface(context, bold = false), Typeface.ITALIC)
        val sansBold = sansTypeface(context, bold = true)
        val sansReg = sansTypeface(context, bold = false)

        // Badge pill
        val badgeColor = if (isRequest) Color.parseColor("#1D4E89") else wine
        val badgeText = if (isRequest) "SOLICITUD · BUSCO LIBRO" else "INTERCAMBIO · OFREZCO"
        val badgeRect = RectF(cx - 260f, 94f, cx + 260f, 158f)
        canvas.drawRoundRect(badgeRect, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeColor })
        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; typeface = sansBold; textSize = 24f; textAlign = Paint.Align.CENTER; letterSpacing = 0.1f
        }
        canvas.drawText(badgeText, cx, 135f, badgePaint)

        drawSeal(context, canvas, cx, 182f, 180f, wine)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; typeface = serifBold; textSize = 52f }
        var y = drawWrapped(canvas, card.bookTitle, titlePaint, 108f, 392f, w - 216, maxLines = 2)

        if (card.bookAuthor.isNotBlank()) {
            val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; typeface = serifItalic; textSize = 32f }
            y = drawWrapped(canvas, card.bookAuthor, authorPaint, 120f, y + 10f, w - 240, maxLines = 1)
        }

        val fmtPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = wine; typeface = sansBold; textSize = 24f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Formato: ${card.preferredFormat}", cx, y + 52f, fmtPaint)
        y += 74f

        if (card.treeRating > 0) {
            drawTree(canvas, cx, y + 8f, 104f, card.treeRating)
            y += 126f
        }

        if (card.offerOrSeekNote.isNotBlank()) {
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; typeface = sansReg; textSize = 30f }
            y = drawWrapped(canvas, card.offerOrSeekNote, notePaint, 120f, y + 18f, w - 240, maxLines = 3)
        }

        val footBoxTop = (h - 210f).coerceAtLeast(y + 24f)
        canvas.drawRoundRect(
            RectF(108f, footBoxTop, w - 108f, h - 84f),
            24f, 24f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(WINE_SOFT); alpha = 150 }
        )
        val whoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; typeface = sansBold; textSize = 28f; textAlign = Paint.Align.CENTER
        }
        val alias = card.readerAlias.ifBlank { "Lector de Alexandrina" }
        canvas.drawText("Publicado por: $alias", cx, footBoxTop + 52f, whoPaint)
        if (card.contactInfo.isNotBlank()) {
            val contactPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = muted; typeface = sansReg; textSize = 25f; textAlign = Paint.Align.CENTER
            }
            canvas.drawText(card.contactInfo, cx, footBoxTop + 92f, contactPaint)
        }
        return bmp
    }

    fun saveBitmapPng(bitmap: Bitmap, dest: File): File {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return dest
    }
}
