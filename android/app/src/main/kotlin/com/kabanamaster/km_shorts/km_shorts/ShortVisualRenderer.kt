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
 * Renderizador de preview e frames do MP4.
 * A composição das letras e do cabeçalho é baseada em assets/shorts_preview.html.
 */
class ShortVisualRenderer(
    var cover: Bitmap?,
    var title: String,
    var artist: String,
    var lyrics: List<LyricLine>,
    var durationMs: Long,
    var showSafeZones: Boolean = false
) {
    private val heavy = Typeface.create("sans-serif-black", Typeface.BOLD)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Palette(val c1: Int, val c2: Int, val c3: Int)
    private data class LyricLayout(val lines: List<String>, val height: Float)

    private var cachedCover: Bitmap? = null
    private var cachedPalette = Palette(
        Color.rgb(255, 77, 109), Color.rgb(123, 47, 247), Color.rgb(255, 179, 71)
    )

    // HTML: letras top 58cqw, bottom 42cqw; padding horizontal 6cqw/16cqw.
    private val lyricTop = 626.4f
    private val lyricBottom = 453.6f
    private val lyricLeft = 64.8f
    private val lyricRight = 172.8f
    private val lyricSize = 77.76f
    private val lyricLineHeight = lyricSize * 1.15f
    private val lyricPadding = 47.52f

    fun draw(target: Canvas, elapsedMsRaw: Long) {
        val t = elapsedMsRaw.coerceAtLeast(0L)
        val save = target.save()
        target.scale(target.width / 1080f, target.height / 1920f)

        drawBackground(target, t)
        val introProgress = (t / 2200f).coerceIn(0f, 1f)
        drawIntroCard(target, introProgress)
        drawDiscAndMetadata(target, t, introProgress)
        drawLyrics(target, t)

        if (showSafeZones) drawSafeZones(target)
        target.restoreToCount(save)
    }

    private fun palette(): Palette {
        val image = cover ?: return cachedPalette
        if (cachedCover === image) return cachedPalette
        cachedCover = image

        try {
            val sample = Bitmap.createScaledBitmap(image, 32, 32, true)
            val buckets = mutableMapOf<Int, MutableList<Int>>()

            for (y in 0 until sample.height) {
                for (x in 0 until sample.width) {
                    val color = sample.getPixel(x, y)
                    val r = Color.red(color)
                    val g = Color.green(color)
                    val b = Color.blue(color)
                    val mx = max(r, max(g, b))
                    val mn = min(r, min(g, b))

                    if (mx < 55 || mx - mn < 28) continue

                    val key = ((r / 32) shl 10) or ((g / 32) shl 5) or (b / 32)
                    buckets.getOrPut(key) { mutableListOf() }.add(color)
                }
            }

            val colors = buckets.values
                .sortedByDescending { it.size }
                .take(3)
                .map { group ->
                    Color.rgb(
                        group.map { Color.red(it) }.average().toInt(),
                        group.map { Color.green(it) }.average().toInt(),
                        group.map { Color.blue(it) }.average().toInt()
                    )
                }
                .toMutableList()

            sample.recycle()

            while (colors.size < 3) {
                colors.add(colors.lastOrNull() ?: Color.rgb(123, 47, 247))
            }

            cachedPalette = Palette(colors[0], colors[1], colors[2])
        } catch (_: Exception) {
        }

        return cachedPalette
    }

    private fun drawBackground(c: Canvas, t: Long) {
        val image = cover

        if (image != null && !image.isRecycled) {
            val scale = max(1080f / image.width, 1920f / image.height) * 1.35f
            val w = image.width * scale
            val h = image.height * scale
            val dx = sin(t / 5200.0).toFloat() * 22f
            val dy = sin(t / 6100.0).toFloat() * 22f

            rect.set(
                (1080f - w) / 2 + dx,
                (1920f - h) / 2 + dy,
                (1080f + w) / 2 + dx,
                (1920f + h) / 2 + dy
            )

            c.drawBitmap(image, null, rect, bitmapPaint)
        } else {
            c.drawColor(Color.rgb(20, 15, 30))
        }

        val p = palette()
        val a = sin(t * Math.PI * 2 / 14000.0).toFloat()
        val b = sin(t * Math.PI * 2 / 17000.0).toFloat()
        val d = sin(t * Math.PI * 2 / 12000.0).toFloat()

        blob(c, -80f + 189f * (1 + a), -96f + 162f * (1 + a), 486f * (1.1f + .1f * a), p.c1)
        blob(c, 1080f + 378f * (1 + b), 768f - 135f * (1 + b), 540f * (1f - .15f * b), p.c2)
        blob(c, 54f + 216f * (1 + d), 1920f - 384f - 162f * (1 + d), 378f * (1.15f + .15f * d), p.c3)

        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, 1920f,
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

    private fun blob(c: Canvas, x: Float, y: Float, radius: Float, color: Int) {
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
                intArrayOf(center, middle, Color.TRANSPARENT),
                floatArrayOf(0f, .55f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        c.drawCircle(x, y, radius, paint)
    }

    private fun drawIntroCard(c: Canvas, progress: Float) {
        val opacity = ((1f - smooth(progress)) * 255).toInt().coerceIn(0, 255)
        if (opacity <= 0) return

        val image = cover
        val size = 626f
        val cx = 540f
        val cy = 650f

        val path = Path().apply {
            addRoundRect(
                cx - size / 2,
                cy - size / 2,
                cx + size / 2,
                cy + size / 2,
                170f,
                170f,
                Path.Direction.CW
            )
        }

        c.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x33FFFFFF
            }
        )

        if (image != null && !image.isRecycled) {
            c.save()
            c.clipPath(path)

            rect.set(
                cx - size / 2,
                cy - size / 2,
                cx + size / 2,
                cy + size / 2
            )

            c.drawBitmap(image, null, rect, bitmapPaint)
            c.restore()
        } else {
            c.drawPath(
                path,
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

        val cleanTitle = title.ifBlank { "Título da música" }
        val cleanArtist = artist.ifBlank { "Nome do artista" }

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.CENTER
            alpha = opacity
        }

        var ts = 86f

        while (ts > 28f) {
            tp.textSize = ts
            if (tp.measureText(cleanTitle) <= 970f) break
            ts -= 2f
        }

        tp.textSize = ts
        c.drawText(cleanTitle, 540f, 1110f, tp)

        val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            typeface = bold
            textAlign = Paint.Align.CENTER
            textSize = 49.7f
            alpha = opacity
        }

        fitText(ap, cleanArtist, 950f, 28f)
        c.drawText(cleanArtist, 540f, 1185f, ap)
    }

    private fun drawDiscAndMetadata(c: Canvas, t: Long, transition: Float) {
        val eased = smooth(transition)

        val discSize = 367.2f
        val cx = 248.4f + (245f - 248.4f) * eased
        val cy = 334.8f + (310f - 334.8f) * eased
        val size = discSize + (367f - discSize) * eased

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

        val circle = Path().apply {
            addCircle(cx, cy, size / 2f, Path.Direction.CW)
        }

        val image = cover

        if (image != null && !image.isRecycled) {
            c.save()
            c.clipPath(circle)

            rect.set(
                cx - size / 2,
                cy - size / 2,
                cx + size / 2,
                cy + size / 2
            )

            c.drawBitmap(image, null, rect, bitmapPaint)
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

        val opacity = (smooth(transition) * 255).toInt().coerceIn(0, 255)
        if (opacity == 0) return

        // Bloco de título e artista centrado, seguindo a proporção do HTML.
        val left = 485f
        val right = 907.2f
        val centerX = (left + right) / 2f
        val width = right - left

        val cleanTitle = title.ifBlank { "Título da música" }
        val cleanArtist = artist.ifBlank { "Nome do artista" }

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.CENTER
            alpha = opacity
        }

        var titleSize = 97.2f // 9cqw

        while (titleSize > 34f) {
            tp.textSize = titleSize
            if (tp.measureText(cleanTitle) <= width) break
            titleSize -= 1f
        }

        tp.textSize = titleSize
        c.drawText(cleanTitle, centerX, 300f, tp)

        val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            typeface = bold
            textAlign = Paint.Align.CENTER
            alpha = opacity
        }

        var artistSize = titleSize * (4.4f / 9f)

        while (artistSize > 28f) {
            ap.textSize = artistSize
            if (ap.measureText(cleanArtist) <= width) break
            artistSize -= 1f
        }

        ap.textSize = artistSize
        c.drawText(cleanArtist, centerX, 355f, ap)

        val progress = (t.toFloat() / max(1L, durationMs)).coerceIn(0f, 1f)

        barPaint.color = 0x55FFFFFF
        rect.set(left, 400f, right, 409f)
        c.drawRoundRect(rect, 8f, 8f, barPaint)

        barPaint.color = Color.WHITE
        rect.right = left + width * progress

        if (rect.right > rect.left) {
            c.drawRoundRect(rect, 8f, 8f, barPaint)
        }
    }

    private fun fitText(
        paint: Paint,
        text: String,
        maxWidth: Float,
        minSize: Float
    ) {
        var size = paint.textSize

        while (size > minSize) {
            paint.textSize = size
            if (paint.measureText(text) <= maxWidth) return
            size -= 1f
        }

        paint.textSize = minSize
    }

    private fun wrapLyric(text: String): List<String> {
        val width = 1080f - lyricLeft - lyricRight
        val result = mutableListOf<String>()
        val words = text.trim().split(Regex("\\s+"))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = heavy
            textSize = lyricSize
        }

        var line = ""

        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"

            if (paint.measureText(candidate) <= width || line.isEmpty()) {
                line = candidate
            } else {
                result.add(line)
                line = word
            }
        }

        if (line.isNotEmpty()) result.add(line)

        return result.ifEmpty { listOf("") }
    }

    private fun lyricLayouts(): List<LyricLayout> = lyrics.map { lyric ->
        val wrapped = wrapLyric(lyric.text)
        LyricLayout(
            wrapped,
            wrapped.size * lyricLineHeight + lyricPadding
        )
    }

    private fun drawLyrics(c: Canvas, t: Long) {
        if (lyrics.isEmpty() || t < 2200L) return

        val entryProgress = ((t - 2200L) / 850f).coerceIn(0f, 1f)
        val entryEase = smooth(entryProgress)
        val opacity = (entryEase * 255f).toInt()

        val layouts = lyricLayouts()
        if (layouts.isEmpty()) return

        // Mantém -1 antes da primeira marca temporal, tal como o HTML.
        val current = lyrics.indexOfLast {
            t >= it.timeMs
        }

        // Calcula a posição vertical acumulada de cada linha.
        val offsets = FloatArray(layouts.size)
        var accumulated = 0f

        layouts.forEachIndexed { index, layout ->
            offsets[index] = accumulated
            accumulated += layout.height
        }

        // HTML: top 58cqw e bottom 42cqw.
        // Em 1080x1920, a área de letras tem 840 px de altura.
        val viewportHeight = 1920f - lyricTop - lyricBottom
        val activeCenter = viewportHeight * .30f

        val safeCurrent = current.coerceIn(0, layouts.lastIndex)

        val targetScroll = if (current >= 0) {
            activeCenter - (
                offsets[safeCurrent] + layouts[safeCurrent].height / 2f
            )
        } else {
            0f
        }

        val previousScroll = if (current > 0) {
            activeCenter - (
                offsets[current - 1] + layouts[current - 1].height / 2f
            )
        } else {
            0f
        }

        val lineStart = if (current >= 0) {
            lyrics[safeCurrent].timeMs
        } else {
            0L
        }

        val scrollProgress = (
            (t - lineStart).toFloat() / 600f
        ).coerceIn(0f, 1f)

        val scrollEase = smooth(scrollProgress)

        val scroll = if (current >= 0) {
            previousScroll + (targetScroll - previousScroll) * scrollEase
        } else {
            0f
        }

        // HTML: translateY(5cqw) na entrada.
        val entranceOffset = (1f - entryEase) * 54f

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
            val active = index == current
            val past = index < current

            val scale = if (active) 1f else .92f

            val color = when {
                active -> Color.WHITE
                past -> Color.argb(51, 255, 255, 255)
                else -> Color.argb(97, 255, 255, 255)
            }

            val center = offsets[index] + layout.height / 2f
            val y = lyricTop + center + scroll + entranceOffset

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = heavy
                textAlign = Paint.Align.LEFT
                textSize = lyricSize
                this.color = color
                alpha = opacity
            }

            val save = c.save()
            c.scale(scale, scale, lyricLeft, y)

            val firstBaseline =
                y - layout.height / 2f + lyricPadding / 2f + lyricSize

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

        // Gradiente-máscara do HTML:
        // transparente em 0%, opaco entre 14%-82%, fade no fim.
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

    private fun smooth(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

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

        c.drawRect(0f, 70f, 1080f, 1850f, paint)
        c.drawRect(45f, 180f, 1035f, 1660f, paint)
    }
}
