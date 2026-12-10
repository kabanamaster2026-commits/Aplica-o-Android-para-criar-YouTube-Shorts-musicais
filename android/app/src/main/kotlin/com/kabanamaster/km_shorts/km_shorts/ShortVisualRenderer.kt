
package com.kabanamaster.km_shorts.km_shorts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Shader.TileMode
import android.graphics.Typeface
import android.os.Build
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renderizador partilhado pela pré-visualização e pela exportação MP4.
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

    private val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 105
    }

    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val heavy = Typeface.create("sans-serif-black", Typeface.BOLD)

    private val bgPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )

    private val coverPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    )

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = heavy
        textAlign = Paint.Align.CENTER
    }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun draw(target: Canvas, elapsedMsRaw: Long) {
        val elapsedMs = elapsedMsRaw.coerceIn(
            0L,
            max(1L, durationMs)
        )

        val save = target.save()

        target.scale(
            target.width / 1080f,
            target.height / 1920f
        )

        drawBackground(target, elapsedMs)

        val intro = (elapsedMs / 1000f).coerceIn(0f, 1f)
        val eased = intro * intro * (3f - 2f * intro)

        drawDisc(target, elapsedMs, eased)
        drawIntroText(target, eased)
        drawMetadata(target, elapsedMs, eased)
        drawLyrics(target, elapsedMs, eased)

        if (showSafeZones) {
            drawSafeZones(target)
        }

        target.restoreToCount(save)
    }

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
            val driftY = cos(t / 6100.0).toFloat() * 22f

            rect.set(
                (1080f - w) / 2f + driftX,
                (1920f - h) / 2f + driftY,
                (1080f + w) / 2f + driftX,
                (1920f + h) / 2f + driftY
            )

            // O desfoque é aplicado ao RenderNode, não ao Paint.
            if (Build.VERSION.SDK_INT >= 31) {

                val node = android.graphics.RenderNode(
                    "km-background-blur"
                )

                node.setPosition(0, 0, 1080, 1920)

                val nodeCanvas = node.beginRecording(
                    1080,
                    1920
                )

                nodeCanvas.drawBitmap(
                    image,
                    null,
                    rect,
                    bgPaint
                )

                node.endRecording()

                node.setRenderEffect(
                    RenderEffect.createBlurEffect(
                        42f,
                        42f,
                        TileMode.CLAMP
                    )
                )

                c.drawRenderNode(node)

                node.setRenderEffect(null)

            } else {

                // Alternativa para Android anterior à versão 12.
                c.drawBitmap(
                    image,
                    null,
                    rect,
                    bgPaint
                )
            }

        } else {
            c.drawColor(Color.rgb(38, 23, 54))
        }

        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                1920f,
                intArrayOf(
                    0x99000000.toInt(),
                    0x99000000.toInt(),
                    0xCC000000.toInt()
                ),
                floatArrayOf(0f, .52f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        c.drawRect(
            0f,
            0f,
            1080f,
            1920f,
            shade
        )
    }

    private fun drawDisc(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        val size = 626f + (367f - 626f) * transition

        val startCx = 540f
        val startCy = 650f

        val endCx = 245f
        val endCy = 310f

        val cx = startCx + (endCx - startCx) * transition
        val cy = startCy + (endCy - startCy) * transition

        val rotation = if (t > 1000L) {
            (t - 1000L) * 360f / 16000f
        } else {
            0f
        }

        val save = c.save()

        c.rotate(rotation, cx, cy)

        val path = Path().apply {
            addCircle(
                cx,
                cy,
                size / 2f,
                Path.Direction.CW
            )
        }

        c.drawCircle(
            cx,
            cy,
            size / 2f + 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x44FFFFFF
            }
        )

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

            c.drawBitmap(
                image,
                null,
                rect,
                coverPaint
            )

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
                        0xFFFF4D6D.toInt(),
                        0xFF7B2FF7.toInt(),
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
                color = 0xFF09090D.toInt()
                style = Paint.Style.FILL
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

    private fun drawIntroText(
        c: Canvas,
        transition: Float
    ) {
        val opacity = ((1f - transition) * 255)
            .toInt()
            .coerceIn(0, 255)

        if (opacity == 0) return

        val cleanTitle = title.ifBlank {
            "Título da música"
        }

        val cleanArtist = artist.ifBlank {
            "Nome do artista"
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.CENTER
            alpha = opacity
        }

        var size = 86f

        while (size > 34f) {
            titlePaint.textSize = size

            if (titlePaint.measureText(cleanTitle) <= 940f) {
                break
            }

            size -= 2f
        }

        titlePaint.textSize = size

        titlePaint.textScaleX = min(
            1f,
            940f / max(1f, titlePaint.measureText(cleanTitle))
        )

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
            alpha = opacity
            textSize = 48f
        }

        c.drawText(
            cleanArtist,
            540f,
            1185f,
            artistPaint
        )
    }

    private fun drawMetadata(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        val opacity = (transition * 255)
            .toInt()
            .coerceIn(0, 255)

        // Corrigido: a variável correta é opacity.
        if (opacity == 0) return

        val left = 485f
        val right = 1010f
        val maxWidth = right - left

        val cleanTitle = title.ifBlank {
            "Título da música"
        }

        val cleanArtist = artist.ifBlank {
            "Nome do artista"
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = heavy
            textAlign = Paint.Align.LEFT
            alpha = opacity
        }

        var titleSize = 88f

        while (titleSize > 30f) {
            titlePaint.textSize = titleSize

            if (titlePaint.measureText(cleanTitle) <= maxWidth) {
                break
            }

            titleSize -= 2f
        }

        titlePaint.textSize = titleSize

        titlePaint.textScaleX = min(
            1f,
            maxWidth / max(1f, titlePaint.measureText(cleanTitle))
        )

        c.drawText(
            cleanTitle,
            left,
            235f,
            titlePaint
        )

        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD9FFFFFF.toInt()
            typeface = bold
            textAlign = Paint.Align.LEFT
            alpha = opacity
        }

        var artistSize = 48f

        while (artistSize > 24f) {
            artistPaint.textSize = artistSize

            if (artistPaint.measureText(cleanArtist) <= maxWidth) {
                break
            }

            artistSize -= 2f
        }

        artistPaint.textSize = artistSize

        artistPaint.textScaleX = min(
            1f,
            maxWidth / max(1f, artistPaint.measureText(cleanArtist))
        )

        c.drawText(
            cleanArtist,
            left,
            305f,
            artistPaint
        )

        val progress = (
            t.toFloat() / max(1L, durationMs)
        ).coerceIn(0f, 1f)

        barPaint.color = 0x55FFFFFF

        rect.set(
            left,
            350f,
            right,
            360f
        )

        c.drawRoundRect(
            rect,
            8f,
            8f,
            barPaint
        )

        barPaint.color = Color.WHITE
        rect.right = left + maxWidth * progress

        c.drawRoundRect(
            rect,
            8f,
            8f,
            barPaint
        )
    }

    private fun drawLyrics(
        c: Canvas,
        t: Long,
        transition: Float
    ) {
        if (transition <= 0f || lyrics.isEmpty()) return

        val elapsed = t - 1000L

        if (elapsed < 0) return

        val current = lyrics.indexOfLast {
            it.timeMs <= elapsed
        }.coerceAtLeast(0)

        val nextTime = lyrics.getOrNull(current + 1)?.timeMs
            ?: durationMs

        val currentTime = lyrics[current].timeMs

        val lineProgress = (
            (elapsed - currentTime).toFloat() /
                max(1L, nextTime - currentTime)
            ).coerceIn(0f, 1f)

        val virtualIndex = current + lineProgress

        val centerY = 1120f
        val gap = 170f

        for (i in max(0, current - 3)..min(lyrics.lastIndex, current + 3)) {

            val line = lyrics[i].text
            val y = centerY + (i - virtualIndex) * gap

            if (y < 650f || y > 1630f) continue

            val active = i == current

            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = heavy
                textAlign = Paint.Align.CENTER
                textSize = if (active) 76f else 66f
                color = if (active) Color.WHITE else 0x66FFFFFF
            }

            var scale = 1f
            val measured = p.measureText(line)

            if (measured > 900f) {
                scale = 900f / measured
            }

            val save = c.save()

            c.translate(540f, y)
            c.scale(scale, 1f)

            c.drawText(
                line,
                0f,
                0f,
                p
            )

            if (active) {

                val width = p.measureText(line)
                val clipWidth = width * lineProgress

                c.save()

                c.clipRect(
                    -width / 2f,
                    -100f,
                    -width / 2f + clipWidth,
                    24f
                )

                p.color = 0xFFCE91FF.toInt()

                c.drawText(
                    line,
                    0f,
                    0f,
                    p
                )

                c.restore()
            }

            c.restoreToCount(save)
        }
    }

    private fun drawSafeZones(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            p
        )

        c.drawRect(
            45f,
            180f,
            1035f,
            1660f,
            p
        )
    }
}
