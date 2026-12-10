package com.kabanamaster.kmshorts.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.min

/**
 * Renderiza um fotograma vertical para a exportação.
 *
 * O caller fornece o Canvas de destino e a posição temporal da música.
 * Este componente não codifica nem escreve o MP4; é a camada de desenho
 * que será usada pelo codificador de vídeo.
 */
class VideoRenderer(
    private val settings: ExportSettings,
    private val style: RenderStyle = RenderStyle()
) {
    data class TimedLyric(val timeMs: Long, val text: String)

    data class RenderStyle(
        val backgroundDarkness: Float = 0.80f,
        val lyricFontSizePx: Float = 76f,
        val lyricPositionY: Float = 0.60f,
        val lyricLineGapPx: Float = 26f,
        val highlightCurrentLine: Boolean = true,
        val showDisc: Boolean = true,
        val discDiameterFraction: Float = 0.13f,
        val discRotationDegreesPerSecond: Float = 15f,
        val titleAtEnd: Boolean = true,
        val lyricColor: Int = Color.WHITE,
        val inactiveLyricAlpha: Int = 130
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val coverDestination = Rect(0, 0, settings.width, settings.height)

    fun renderFrame(
        canvas: Canvas,
        cover: Bitmap?,
        title: String,
        artist: String,
        lyrics: List<TimedLyric>,
        playbackPositionMs: Long,
        excerptDurationMs: Long
    ) {
        canvas.save()
        canvas.scale(
            settings.width.toFloat() / canvas.width.coerceAtLeast(1),
            settings.height.toFloat() / canvas.height.coerceAtLeast(1)
        )
        drawBackground(canvas, cover)
        val isOutro = settings.useOutroCard &&
            style.titleAtEnd &&
            excerptDurationMs > 0L &&
            playbackPositionMs >= excerptDurationMs - settings.outroDurationMs

        if (isOutro) {
            drawOutroCard(canvas, cover, title, artist)
        } else {
            if (style.showDisc) drawHeader(canvas, cover, title, artist, playbackPositionMs)
            drawLyrics(canvas, lyrics, playbackPositionMs)
            drawFooter(canvas)
        }
        canvas.restore()
    }

    private fun drawBackground(canvas: Canvas, cover: Bitmap?) {
        canvas.drawColor(Color.rgb(8, 8, 13))
        if (cover != null && !cover.isRecycled) {
            val src = cropRect(cover.width, cover.height, settings.width, settings.height)
            val dst = RectF(0f, 0f, settings.width.toFloat(), settings.height.toFloat())
            paint.alpha = 255
            paint.color = Color.WHITE
            canvas.drawBitmap(cover, src, dst, paint)
            paint.color = Color.BLACK
            paint.alpha = (style.backgroundDarkness.coerceIn(0f, 1f) * 255).toInt()
            canvas.drawRect(dst, paint)
            paint.alpha = 255
        }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        shade.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, settings.height.toFloat(),
            intArrayOf(0x441A0B2B, 0x00000000, 0xCC000000.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, settings.width.toFloat(), settings.height.toFloat(), shade)
    }

    private fun drawHeader(canvas: Canvas, cover: Bitmap?, title: String, artist: String, timeMs: Long) {
        val cx = settings.width * 0.17f
        val cy = settings.height * 0.105f
        val radius = settings.width * style.discDiameterFraction / 2f
        val rotation = (timeMs / 1000f * style.discRotationDegreesPerSecond) % 360f

        canvas.save()
        canvas.rotate(rotation, cx, cy)
        paint.color = Color.rgb(10, 10, 12)
        paint.alpha = 255
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = Color.rgb(105, 100, 115)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        canvas.drawCircle(cx, cy, radius * 0.92f, paint)
        paint.style = Paint.Style.FILL
        if (cover != null && !cover.isRecycled) {
            val small = RectF(cx - radius * 0.68f, cy - radius * 0.68f, cx + radius * 0.68f, cy + radius * 0.68f)
            canvas.save()
            val clip = android.graphics.Path().apply { addCircle(cx, cy, radius * 0.68f, android.graphics.Path.Direction.CW) }
            canvas.clipPath(clip)
            canvas.drawBitmap(cover, null, small, paint)
            canvas.restore()
        }
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, radius * 0.10f, paint)
        canvas.restore()

        drawText(canvas, title.ifBlank { "Título da música" }, settings.width * 0.31f, cy - 5f,
            settings.width * 0.62f, 42f, Color.WHITE, Typeface.BOLD, Paint.Align.LEFT)
        drawText(canvas, artist.ifBlank { "Artista" }, settings.width * 0.31f, cy + 48f,
            settings.width * 0.62f, 30f, 0xFFD0CDD6.toInt(), Typeface.NORMAL, Paint.Align.LEFT)
    }

    private fun drawLyrics(canvas: Canvas, lyrics: List<TimedLyric>, timeMs: Long) {
        if (lyrics.isEmpty()) {
            drawText(canvas, "IMPORTA A LETRA", settings.width / 2f, settings.height * 0.60f,
                settings.width * 0.86f, 54f, Color.WHITE, Typeface.BOLD, Paint.Align.CENTER)
            return
        }

        val current = lyrics.indexOfLast { it.timeMs <= timeMs }.coerceAtLeast(0)
        val yCenter = settings.height * style.lyricPositionY.coerceIn(0.20f, 0.86f)
        val indexes = (current - 2..current + 2).filter { it in lyrics.indices }

        indexes.forEach { index ->
            val relative = index - current
            val y = yCenter + relative * (style.lyricFontSizePx + style.lyricLineGapPx)
            val isCurrent = index == current
            val alpha = if (isCurrent && style.highlightCurrentLine) 255 else style.inactiveLyricAlpha
            val color = (style.lyricColor and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
            val size = if (isCurrent) style.lyricFontSizePx else style.lyricFontSizePx * 0.76f
            drawText(canvas, lyrics[index].text, settings.width / 2f, y,
                settings.width * 0.88f, size, color,
                if (isCurrent) Typeface.BOLD else Typeface.NORMAL, Paint.Align.CENTER)
        }
    }

    private fun drawOutroCard(canvas: Canvas, cover: Bitmap?, title: String, artist: String) {
        val cardWidth = settings.width * 0.72f
        val cardHeight = cardWidth * 1.28f
        val left = (settings.width - cardWidth) / 2f
        val top = (settings.height - cardHeight) / 2f - 70f
        val card = RectF(left, top, left + cardWidth, top + cardHeight)

        paint.color = 0xDD101016.toInt()
        paint.alpha = 255
        canvas.drawRoundRect(card, 28f, 28f, paint)
        if (cover != null && !cover.isRecycled) {
            val coverRect = RectF(card.left + 18f, card.top + 18f, card.right - 18f, card.top + cardWidth - 18f)
            canvas.save()
            val path = android.graphics.Path().apply { addRoundRect(coverRect, 18f, 18f, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
            canvas.drawBitmap(cover, null, coverRect, paint)
            canvas.restore()
        }
        drawText(canvas, title.ifBlank { "Título da música" }, settings.width / 2f,
            card.bottom - 90f, cardWidth - 36f, 44f, Color.WHITE, Typeface.BOLD, Paint.Align.CENTER)
        drawText(canvas, artist.ifBlank { "Artista" }, settings.width / 2f,
            card.bottom - 42f, cardWidth - 36f, 30f, 0xFFD0CDD6.toInt(), Typeface.NORMAL, Paint.Align.CENTER)
    }

    private fun drawFooter(canvas: Canvas) {
        drawText(canvas, "KM SHORTS", settings.width / 2f, settings.height * 0.94f,
            settings.width * 0.7f, 22f, 0x99FFFFFF.toInt(), Typeface.BOLD, Paint.Align.CENTER, letterSpacing = 6f)
    }

    private fun drawText(
        canvas: Canvas,
        value: String,
        x: Float,
        baseline: Float,
        maxWidth: Float,
        size: Float,
        color: Int,
        typeface: Int,
        align: Paint.Align,
        letterSpacing: Float = 0f
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            this.typeface = Typeface.create("sans-serif", typeface)
            textAlign = align
            this.letterSpacing = letterSpacing / size.coerceAtLeast(1f)
            setShadowLayer(5f, 0f, 2f, Color.BLACK)
        }
        val text = ellipsize(value, p, maxWidth)
        canvas.drawText(text, x, baseline, p)
    }

    private fun ellipsize(text: String, p: Paint, maxWidth: Float): String {
        if (p.measureText(text) <= maxWidth) return text
        val suffix = "…"
        var end = text.length
        while (end > 1 && p.measureText(text.substring(0, end) + suffix) > maxWidth) end--
        return text.substring(0, end) + suffix
    }

    private fun cropRect(sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): Rect {
        val sourceAspect = sourceWidth.toFloat() / sourceHeight
        val targetAspect = targetWidth.toFloat() / targetHeight
        return if (sourceAspect > targetAspect) {
            val croppedWidth = (sourceHeight * targetAspect).toInt()
            val left = (sourceWidth - croppedWidth) / 2
            Rect(left, 0, left + croppedWidth, sourceHeight)
        } else {
            val croppedHeight = (sourceWidth / targetAspect).toInt()
            val top = (sourceHeight - croppedHeight) / 2
            Rect(0, top, sourceWidth, top + croppedHeight)
        }
    }
}
