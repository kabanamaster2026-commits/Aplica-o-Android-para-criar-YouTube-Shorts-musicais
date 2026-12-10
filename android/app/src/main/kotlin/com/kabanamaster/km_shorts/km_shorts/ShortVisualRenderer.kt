
package com.kabanamaster.km_shorts.km_shorts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renderizador das imagens da pré-visualização e do MP4.
 * A zona das letras segue as dimensões e o comportamento
 * de assets/shorts_preview.html.
 */
class ShortVisualRenderer(
    var cover: Bitmap?,
    var title: String,
    var artist: String,
    var lyrics: List<LyricLine>,
    var durationMs: Long,
    var showSafeZones: Boolean = false
) {
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val heavy = Typeface.create("sans-serif-black", Typeface.BOLD)

    private val bgPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )

    private val coverPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private data class Palette(
        val c1: Int,
        val c2: Int,
        val c3: Int
    )

    private data class LyricLayout(
        val text: String,
        val lines: List<String>,
        val height: Float
    )

    private var cachedCover: Bitmap? = null
    private var cachedPalette = Palette(
        Color.rgb(255, 77, 109),
        Color.rgb(123, 47, 247),
        Color.rgb(255, 179, 71)
    )

    private val lyricSize = 77.8f
    private val lyricLineHeight = lyricSize * 1.15f
    private val lyricPadding = 47.5f
    private val lyricLeft = 64.8f
    private val lyricRight = 172.8f
    private val lyricTop = 626.4f
    private val lyricBottom = 1113.6f

    private val lyricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = heavy
        textAlign = Paint.Align.LEFT
        textSize = lyricSize
        letterSpacingCompat()
    }

    private fun Paint.letterSpacingCompat() {
        // O espaçamento é aplicado através da tipografia e escala.
        // Mantém compatibilidade com versões Android anteriores.
    }

    fun draw(target: Canvas, elapsedMsRaw: Long) {
        val elapsed = elapsedMsRaw.coerceAtLeast(0L)

        val save = target.save()

        target.scale(
            target.width / 1080f,
            target.height / 1920f
        )

        drawBackground(target, elapsed)

        val introProgress = (
            elapsed / 2200f
        ).coerceIn(0f, 1f)

        drawDisc(target, elapsed, introProgress)
        drawIntroText(target, elapsed, introProgress)
        drawMetadata(target, elapsed, introProgress)
        drawLyrics(target, elapsed, introProgress)

        if (showSafeZones) {
            drawSafeZones(target)
        }

        target.restoreToCount(save)
    }

    // ---------------------------------------------------------
    // CORES EXTRAÍDAS DA CAPA
    // ---------------------------------------------------------

    private fun palette(): Palette {
        val image = cover ?: return cachedPalette

        if (cachedCover === image) return cachedPalette

        cachedCover = image

        try {
            val sample = Bitmap.createScaledBitmap(
                image,
                32,
                32,
                true
            )

            val buckets = mutableMapOf<Int, MutableList<Int>>()

            for (y in 0 until sample.height) {
                for (x in 0 until sample.width) {
                    val color = sample.getPixel(x, y)

                    val r = Color.red(color)
                    val g = Color.green(color)
                    val b = Color.blue(color)

                    val maxChannel = max(r, max(g, b))
                    val minChannel = min(r, min(g, b))

                    if (maxChannel < 55 || maxChannel - minChannel < 28) {
                        continue
                    }

                    val key =
                        ((r / 32) shl 10) or
                        ((g / 32) shl 5) or
                        (b / 32)

                    buckets.getOrPut(key) { mutableListOf() }
                        .add(color)
                }
            }

            val colors = buckets.values
                .sortedByDescending { it.size }
                .take(3)
                .map { group ->
                    val r = group.map { Color.red(it) }.average().toInt()
                    val g = group.map { Color.green(it) }.average().toInt()
                    val b = group.map { Color.blue(it) }.average().toInt()
                    Color.rgb(r, g, b)
                }.toMutableList()

            sample.recycle()

            while (colors.size < 3) {
                colors.add(
                    colors.lastOrNull()
                        ?: Color.rgb(123, 47, 247)
                )
            }

            cachedPalette = Palette(
                colors[0],
                colors[1],
                colors[2]
            )
        } catch (_: Exception) {
            // Mantém a paleta anterior se a leitura falhar.
        }

        return cachedPalette
    }

    // ---------------------------------------------------------
    // FUNDO ANIMADO
    // ---------------------------------------------------------

    private fun drawBackground(c: Canvas, t: Long) {
        val image = cover

        if (image != null && !image.isRecycled) {
            val scale = max(
                1080f / image.width,
                1920f / image.height
            ) * 1.35f

            val w = image.width * scale
            val h = image.height * scale

            val driftX = sin(t / 5200.0).toFloat() * 22f
            val driftY = sin(t / 6100.0).toFloat() * 22f

            rect.set(
                (1080f - w) / 2f + driftX,
                (1920f - h) / 2f + driftY,
                (1080f + w) / 2f + driftX,
                (1920f + h) / 2f + driftY
            )

            c.drawBitmap(image, null, rect, bgPaint)
        } else {
            c.drawColor(Color.rgb(20, 15, 30))
        }

        val colors = palette()

        val p1 = sin(t * Math.PI * 2.0 / 14000.0).toFloat()
        val p2 = sin(t * Math.PI * 2.0 / 17000.0).toFloat()
        val p3 = sin(t * Math.PI * 2.0 / 12000.0).toFloat()

        drawBlob(
            c,
            -80f + 189f * (1f + p1),
            -96f + 162f * (1f + p1),
            486f * (1.1f + .1f * p1),
            colors.c1
        )

        drawBlob(
            c,
            1080f + 378f * (1f + p2),
            768f - 135f * (1f + p2),
            540f * (1f - .15f * p2),
            colors.c2
        )

        drawBlob(
            c,
            54f + 216f * (1f + p3),
            1920f - 384f - 162f * (1f + p3),
            378f * (1.15f + .15f * p3),
            colors.c3
        )

        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                1920f,
                intArrayOf(
                    0x40000000,
                    0x80000000.toInt(),
                    0xA6000000.toInt()
                ),
                floatArrayOf(0f, .5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        c.drawRect(0f, 0f, 1080f, 1920f, shade)
    }

    private fun drawBlob(
        c: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        color: Int
    ) {
        val center = Color.argb(
            205,
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

        val middle = Color.argb(
            100,
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                x,
                y,
                radius,
                intArrayOf(
                    center,
                    middle,
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, .55f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        c.drawCircle(x, y, radius, paint)
    }

    // ---------------------------------------------------------
    // DISCO
    // ---------------------------------------------------------

    private fun drawDisc(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        val eased = smooth(transition)

        val size = 626f + (367f - 626f) * eased

        val cx = 540f + (245f - 540f) * eased
        val cy = 650f + (310f - 650f) * eased

        val rotation = if (t > 2200L) {
            (t - 2200L) * 360f / 16000f
        } else {
            0f
        }

        val save = c.save()
        c.rotate(rotation, cx, cy)

        c.drawCircle(
            cx,
            cy,
            size / 2f + 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x44FFFFFF
            }
        )

        val path = Path().apply {
            addCircle(
                cx,
                cy,
                size / 2f,
                Path.Direction.CW
            )
        }

        val image = cover

        if (image != null && !image.isRecycled) {
            c.save()
            c.clipPath(path)

            rect.set(
                cx - size / 2f,
                cy - size / 2f,
                cx + size / 2f,
                cy + size / 2f
            )

            c.drawBitmap(image, null, rect, coverPaint)
            c.restore()
        } else {
            c.drawCircle(
                cx,
                cy,
                size / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        cx - size / 2,
                        cy - size / 2,
                        cx + size / 2,
                        cy + size / 2,
                        palette().c1,
                        palette().c2,
                        Shader.TileMode.CLAMP
                    )
                }
            )
        }

        c.drawCircle(
            cx,
            cy,
            size * .41f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x22FFFFFF
            }
        )

        c.drawCircle(
            cx,
            cy,
            size * .055f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(9, 9, 13)
            }
        )

        c.drawCircle(
            cx,
            cy,
            size * .062f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x99FFFFFF.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 5f
            }
        )

        c.restoreToCount(save)
    }

    // ---------------------------------------------------------
    // INTRODUÇÃO
    // ---------------------------------------------------------

    private fun drawIntroText(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        val opacity = (
            (1f - smooth(transition)) * 255f
        ).toInt().coerceIn(0, 255)

        if (opacity <= 0) return

        val cleanTitle = title.ifBlank { "Título da música" }
        val cleanArtist = artist.ifBlank { "Nome do artista" }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.CENTER
            alpha = opacity
        }

        var size = 80f

        while (size > 28f) {
            titlePaint.textSize = size
            if (titlePaint.measureText(cleanTitle) <= 940f) break
            size -= 2f
        }

        titlePaint.textSize = size

        c.drawText(
            cleanTitle,
            540f,
            1110f,
            titlePaint
        )

        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            typeface = bold
            textAlign = Paint.Align.CENTER
            textSize = 46f
            alpha = opacity
        }

        c.drawText(
            cleanArtist,
            540f,
            1185f,
            artistPaint
        )
    }

    // ---------------------------------------------------------
    // TÍTULO, ARTISTA E BARRA DE PROGRESSO
    // ---------------------------------------------------------

    private fun drawMetadata(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        val opacity = (
            smooth(transition) * 255f
        ).toInt().coerceIn(0, 255)

        if (opacity <= 0) return

        val left = 485f
        val right = 1010f
        val maxWidth = right - left

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.LEFT
            alpha = opacity
        }

        val cleanTitle = title.ifBlank { "Título da música" }

        var titleSize = 58f

        while (titleSize > 25f) {
            titlePaint.textSize = titleSize
            if (titlePaint.measureText(cleanTitle) <= maxWidth) break
            titleSize -= 1f
        }

        titlePaint.textSize = titleSize

        c.drawText(cleanTitle, left, 235f, titlePaint)

        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            typeface = bold
            textAlign = Paint.Align.LEFT
            alpha = opacity
        }

        val cleanArtist = artist.ifBlank { "Nome do artista" }

        var artistSize = 28f

        while (artistSize > 18f) {
            artistPaint.textSize = artistSize
            if (artistPaint.measureText(cleanArtist) <= maxWidth) break
            artistSize -= 1f
        }

        artistPaint.textSize = artistSize

        c.drawText(cleanArtist, left, 305f, artistPaint)

        val progress = (
            t.toFloat() / max(1L, durationMs)
        ).coerceIn(0f, 1f)

        barPaint.color = 0x55FFFFFF

        rect.set(left, 350f, right, 359f)
        c.drawRoundRect(rect, 8f, 8f, barPaint)

        barPaint.color = Color.WHITE
        rect.right = left + maxWidth * progress

        if (rect.right > rect.left) {
            c.drawRoundRect(rect, 8f, 8f, barPaint)
        }
    }

    // ---------------------------------------------------------
    // LETRAS — COMPORTAMENTO DO HTML ORIGINAL
    // ---------------------------------------------------------

    private fun wrapLyric(text: String): List<String> {
        val maxWidth = 1080f - lyricLeft - lyricRight
        val result = mutableListOf<String>()

        val words = text.trim().split(Regex("\\s+"))
        var current = ""

        lyricPaint.textSize = lyricSize

        for (word in words) {
            val candidate = if (current.isEmpty()) {
                word
            } else {
                "$current $word"
            }

            if (lyricPaint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                result.add(current)
                current = word
            }
        }

        if (current.isNotEmpty()) result.add(current)

        return result.ifEmpty { listOf("") }
    }

    private fun lyricLayouts(): List<LyricLayout> {
        return lyrics.map { lyric ->
            val wrapped = wrapLyric(lyric.text)
            val height =
                wrapped.size * lyricLineHeight +
                lyricPadding

            LyricLayout(
                lyric.text,
                wrapped,
                height
            )
        }
    }

    private fun drawLyrics(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        if (lyrics.isEmpty()) return

        val intro = 2200L
        if (t < intro) return

        val entry = (
            (t - intro) / 850f
        ).coerceIn(0f, 1f)

        val entryEase = smooth(entry)
        val opacity = (entryEase * 255f).toInt()

        val layouts = lyricLayouts()
        if (layouts.isEmpty()) return

        // O HTML usa o tempo global para determinar a linha ativa.
        val current = lyrics.indexOfLast {
            t >= it.timeMs
        }.coerceAtLeast(0)

        val safeCurrent = current.coerceAtMost(layouts.lastIndex)

        // Calcula a posição vertical acumulada de cada linha.
        val offsets = FloatArray(layouts.size)
        var accumulated = 0f

        layouts.forEachIndexed { index, layout ->
            offsets[index] = accumulated
            accumulated += layout.height
        }

        val viewportHeight = 1920f - lyricTop - lyricBottom

        // A linha ativa fica a 30% da altura da zona,
        // exatamente como no HTML original.
        val activeCenter = viewportHeight * .30f

        val currentCenter =
            offsets[safeCurrent] + layouts[safeCurrent].height / 2f

        val targetScroll = activeCenter - currentCenter

        // A deslocação entre linhas é interpolada suavemente
        // durante 600 ms, como a transição CSS original.
        val previousScroll = if (safeCurrent > 0) {
            activeCenter - (
                offsets[safeCurrent - 1] +
                layouts[safeCurrent - 1].height / 2f
            )
        } else {
            0f
        }

        val lineStart = lyrics[safeCurrent].timeMs
        val scrollProgress = (
            (t - lineStart).toFloat() / 600f
        ).coerceIn(0f, 1f)

        val scrollEase = smooth(scrollProgress)

        val scroll = if (safeCurrent > 0) {
            previousScroll +
                (targetScroll - previousScroll) * scrollEase
        } else {
            targetScroll
        }

        val entryOffset = (1f - entryEase) * 54f

        val layer = c.saveLayer(
            0f,
            lyricTop,
            1080f,
            1920f - lyricBottom,
            null
        )

        c.save()
        c.clipRect(
            0f,
            lyricTop,
            1080f,
            1920f - lyricBottom
        )

        layouts.forEachIndexed { index, layout ->
            val active = index == safeCurrent
            val past = index < safeCurrent

            val scale = if (active) 1f else .92f

            val color = when {
                active -> Color.WHITE
                past -> Color.argb(51, 255, 255, 255)
                else -> Color.argb(97, 255, 255, 255)
            }

            val center = offsets[index] + layout.height / 2f

            val y = lyricTop +
                center +
                scroll +
                entryOffset

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = heavy
                textAlign = Paint.Align.LEFT
                textSize = lyricSize
                this.color = color
                alpha = opacity
            }

            val save = c.save()

            // O HTML usa transform-origin: left center.
            c.scale(
                scale,
                scale,
                lyricLeft,
                y
            )

            val firstBaseline =
                y - layout.height / 2f +
                lyricPadding / 2f +
                lyricSize

            layout.lines.forEachIndexed { lineIndex, line ->
                c.drawText(
                    line,
                    lyricLeft,
                    firstBaseline + lineIndex * lyricLineHeight,
                    paint
                )
            }

            c.restoreToCount(save)
        }

        c.restore()

        // Máscara de transparência superior e inferior:
        // transparente, 14%, 82%, transparente.
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                lyricTop,
                0f,
                1920f - lyricBottom,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.BLACK,
                    Color.BLACK,
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, .14f, .82f, 1f),
                Shader.TileMode.CLAMP
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }

        c.drawRect(
            0f,
            lyricTop,
            1080f,
            1920f - lyricBottom,
            mask
        )

        mask.xfermode = null
        c.restoreToCount(layer)
    }

    // ---------------------------------------------------------
    // ANIMAÇÃO
    // ---------------------------------------------------------

    private fun smooth(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    // ---------------------------------------------------------
    // ZONAS SEGURAS
    // ---------------------------------------------------------

    private fun drawSafeZones(c: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x88FFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f
            pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(12f, 10f),
                0f
            )
        }

        c.drawRect(
            0f,
            70f,
            1080f,
            1850f,
            paint
        )

        c.drawRect(
            45f,
            180f,
            1035f,
            1660f,
            paint
        )
    }
}
