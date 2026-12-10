
package com.kabanamaster.kmshorts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class RenderLyricLine(
    val timeMs: Long,
    val text: String
)

data class ShortVisualConfig(
    val title: String,
    val artist: String,
    val coverUri: Uri?,
    val lyrics: List<RenderLyricLine>,
    val width: Int = 1080,
    val height: Int = 1920,
    val fontSize: Float = 78f,
    val lyricPosition: Float = 0.58f,
    val backgroundBlur: Float = 18f,
    val darkness: Float = 0.78f,
    val lineSpacing: Float = 22f,
    val highlightActive: Boolean = true,
    val titleAtEnd: Boolean = true,
    val animationStyle: String = "Suave"
)

class ShortVisualRenderer(
    private val context: Context,
    private val config: ShortVisualConfig
) {
    private val width = config.width
    private val height = config.height

    private val white = Color.WHITE
    private val muted = Color.argb(115, 255, 255, 255)

    private val paint = Paint(
        Paint.ANTI_ALIAS_FLAG or
            Paint.FILTER_BITMAP_FLAG
    )

    private val cover: Bitmap? = loadCover()

    init {
        require(width > 0 && height > 0) {
            "A resolução do vídeo é inválida."
        }
    }

    private fun loadCover(): Bitmap? {
        val uri = config.coverUri ?: return null

        return runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            }
        }.getOrNull()
    }

    /**
     * Desenha um fotograma completo.
     *
     * timeMs representa o tempo relativo ao início do excerto,
     * não o tempo total da música.
     */
    fun renderFrame(timeMs: Long): Bitmap {
        val output = Bitmap.createBitmap(
            width,
            height,
            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(output)

        drawBackground(canvas, timeMs)
        drawDarkOverlay(canvas)
        drawHeader(canvas, timeMs)
        drawLyrics(canvas, timeMs)
        drawFooter(canvas)

        return output
    }

    private fun drawBackground(
        canvas: Canvas,
        timeMs: Long
    ) {
        canvas.drawColor(Color.rgb(11, 10, 16))

        val seconds = timeMs / 1000f

        val x1 = width * (
            -0.10f + 0.10f * sin(seconds * 0.35f)
        )

        val y1 = height * (
            0.13f + 0.07f * cos(seconds * 0.28f)
        )

        val x2 = width * (
            0.95f + 0.12f * cos(seconds * 0.24f)
        )

        val y2 = height * (
            0.47f + 0.09f * sin(seconds * 0.31f)
        )

        val x3 = width * (
            0.30f + 0.12f * sin(seconds * 0.42f)
        )

        val y3 = height * (
            1.02f + 0.04f * cos(seconds * 0.38f)
        )

        drawGlow(
            canvas,
            x1,
            y1,
            width * 0.58f,
            Color.rgb(255, 77, 109)
        )

        drawGlow(
            canvas,
            x2,
            y2,
            width * 0.62f,
            Color.rgb(123, 47, 247)
        )

        drawGlow(
            canvas,
            x3,
            y3,
            width * 0.48f,
            Color.rgb(255, 179, 71)
        )

        drawCoverBackground(canvas)
    }

    private fun drawGlow(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        color: Int
    ) {
        paint.shader = RadialGradient(
            x,
            y,
            radius,
            intArrayOf(
                Color.argb(
                    125,
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                ),
                Color.argb(
                    48,
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                ),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )

        canvas.drawRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            paint
        )

        paint.shader = null
    }

    private fun drawCoverBackground(canvas: Canvas) {
        val bitmap = cover ?: return

        val scale = max(
            width.toFloat() / bitmap.width,
            height.toFloat() / bitmap.height
        )

        val drawWidth = bitmap.width * scale
        val drawHeight = bitmap.height * scale

        val left = (width - drawWidth) / 2f
        val top = (height - drawHeight) / 2f

        paint.alpha = 65
        paint.colorFilter = android.graphics.ColorMatrixColorFilter(
            android.graphics.ColorMatrix().apply {
                setSaturation(0.35f)
            }
        )

        if (android.os.Build.VERSION.SDK_INT >= 31) {
            paint.setRenderEffect(
                android.graphics.RenderEffect.createBlurEffect(
                    config.backgroundBlur.coerceIn(0f, 40f) * 2f,
                    config.backgroundBlur.coerceIn(0f, 40f) * 2f,
                    android.graphics.Shader.TileMode.CLAMP
                )
            )
        } else {
            paint.maskFilter = BlurMaskFilter(
                config.backgroundBlur.coerceIn(0f, 40f) * 2f,
                BlurMaskFilter.Blur.NORMAL
            )
        }

        canvas.drawBitmap(
            bitmap,
            null,
            RectF(
                left,
                top,
                left + drawWidth,
                top + drawHeight
            ),
            paint
        )

        paint.alpha = 255
        paint.colorFilter = null
        paint.maskFilter = null

        if (android.os.Build.VERSION.SDK_INT >= 31) {
            paint.setRenderEffect(null)
        }
    }

    private fun drawDarkOverlay(canvas: Canvas) {
        val darkness = config.darkness.coerceIn(0f, 0.95f)

        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            height.toFloat(),
            intArrayOf(
                Color.argb(150, 0, 0, 0),
                Color.argb(
                    (darkness * 255).toInt(),
                    0,
                    0,
                    0
                ),
                Color.argb(220, 0, 0, 0)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        canvas.drawRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            paint
        )

        paint.shader = null
    }

    private fun drawHeader(
        canvas: Canvas,
        timeMs: Long
    ) {
        val seconds = timeMs / 1000f
        val rotation = (seconds * 22.5f) % 360f

        val centerX = width * 0.22f
        val centerY = height * 0.115f
        val discRadius = width * 0.17f

        paint.color = Color.rgb(8, 8, 10)
        paint.style = Paint.Style.FILL

        canvas.drawCircle(
            centerX,
            centerY,
            discRadius,
            paint
        )

        paint.color = Color.rgb(95, 91, 103)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f

        canvas.drawCircle(
            centerX,
            centerY,
            discRadius,
            paint
        )

        paint.style = Paint.Style.FILL

        val bitmap = cover

        if (bitmap != null) {
            val save = canvas.save()

            canvas.rotate(
                rotation,
                centerX,
                centerY
            )

            val radius = discRadius * 0.70f

            val destination = RectF(
                centerX - radius,
                centerY - radius,
                centerX + radius,
                centerY + radius
            )

            val path = Path().apply {
                addCircle(
                    centerX,
                    centerY,
                    radius,
                    Path.Direction.CW
                )
            }

            canvas.save()
            canvas.clipPath(path)

            canvas.drawBitmap(
                bitmap,
                null,
                destination,
                paint
            )

            canvas.restore()
            canvas.restoreToCount(save)
        }

        paint.color = Color.rgb(20, 20, 25)

        canvas.drawCircle(
            centerX,
            centerY,
            discRadius * 0.12f,
            paint
        )

        val textX = width * 0.43f
        val textWidth = width * 0.49f

        val titlePaint = textPaint(
            width * 0.055f,
            white,
            Typeface.BOLD
        )

        drawSingleLine(
            canvas,
            config.title.ifBlank { "Nova música" },
            textX,
            height * 0.105f,
            textWidth,
            titlePaint
        )

        val artistPaint = textPaint(
            width * 0.027f,
            Color.LTGRAY,
            Typeface.NORMAL
        )

        drawSingleLine(
            canvas,
            config.artist.ifBlank { "Artista" },
            textX,
            height * 0.137f,
            textWidth,
            artistPaint
        )

        paint.color = Color.argb(65, 255, 255, 255)

        canvas.drawRoundRect(
            RectF(
                textX,
                height * 0.158f,
                width * 0.93f,
                height * 0.161f
            ),
            8f,
            8f,
            paint
        )
    }

    private fun drawLyrics(
        canvas: Canvas,
        timeMs: Long
    ) {
        val lines = config.lyrics

        if (lines.isEmpty()) {
            val emptyPaint = textPaint(
                config.fontSize,
                white,
                Typeface.BOLD
            )

            drawCenteredText(
                canvas,
                "A TUA MÚSICA.\nA TUA HISTÓRIA.",
                width / 2f,
                height * config.lyricPosition,
                width * 0.82f,
                emptyPaint
            )

            return
        }

        val activeIndex = lines.indexOfLast {
            it.timeMs <= timeMs
        }.coerceAtLeast(0)

        val first = max(0, activeIndex - 2)
        val last = min(lines.lastIndex, activeIndex + 3)

        val centerY = height * config.lyricPosition

        val lineHeight = config.fontSize * 1.15f +
            config.lineSpacing

        for (index in first..last) {
            val current = index == activeIndex

            val distance = index - activeIndex

            val animationOffset = when (
                config.animationStyle
            ) {
                "Deslizar" -> {
                    distance * lineHeight
                }

                "Dissolver" -> {
                    distance * lineHeight
                }

                else -> {
                    distance * lineHeight
                }
            }

            val alpha = when {
                current -> 255
                kotlin.math.abs(distance) == 1 -> 145
                else -> 85
            }

            val size = when {
                current -> config.fontSize
                else -> config.fontSize * 0.82f
            }

            val color = if (
                current && config.highlightActive
            ) {
                Color.WHITE
            } else {
                Color.argb(alpha, 255, 255, 255)
            }

            val lyricPaint = textPaint(
                size,
                color,
                if (current) Typeface.BOLD else Typeface.BOLD
            )

            val text = lines[index].text

            val layout = StaticLayout.Builder
                .obtain(
                    text,
                    0,
                    text.length,
                    lyricPaint,
                    (width * 0.84f).toInt()
                )
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.12f)
                .build()

            val x = (width - layout.width) / 2f
            val y = centerY + animationOffset -
                layout.height / 2f

            canvas.save()

            if (config.animationStyle == "Dissolver" && current) {
                val progress = (
                    timeMs - lines[index].timeMs
                ).coerceIn(0L, 600L) / 600f

                lyricPaint.alpha = (
                    180 + progress * 75
                ).toInt()
            }

            canvas.translate(x, y)
            layout.draw(canvas)

            canvas.restore()
        }
    }

    private fun drawFooter(canvas: Canvas) {
        val footerPaint = textPaint(
            width * 0.022f,
            Color.argb(165, 255, 255, 255),
            Typeface.BOLD
        )

        footerPaint.letterSpacing = 0.28f

        val footer = "KM SHORTS"

        canvas.drawText(
            footer,
            (width - footerPaint.measureText(footer)) / 2f,
            height * 0.96f,
            footerPaint
        )
    }

    private fun textPaint(
        size: Float,
        color: Int,
        style: Int
    ): TextPaint {
        return TextPaint(
            Paint.ANTI_ALIAS_FLAG or
                Paint.SUBPIXEL_TEXT_FLAG
        ).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(
                "sans-serif",
                style
            )
            textAlign = Paint.Align.LEFT
        }
    }

    private fun drawSingleLine(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        maxWidth: Float,
        textPaint: TextPaint
    ) {
        var visible = text

        while (
            visible.isNotEmpty() &&
            textPaint.measureText(visible) > maxWidth
        ) {
            visible = visible.dropLast(1)
        }

        if (visible != text && visible.isNotEmpty()) {
            visible = visible.dropLast(1) + "…"
        }

        canvas.drawText(
            visible,
            x,
            baseline,
            textPaint
        )
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        maxWidth: Float,
        textPaint: TextPaint
    ) {
        val layout = StaticLayout.Builder
            .obtain(
                text,
                0,
                text.length,
                textPaint,
                maxWidth.toInt()
            )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        canvas.save()
        canvas.translate(
            centerX - layout.width / 2f,
            centerY - layout.height / 2f
        )
        layout.draw(canvas)
        canvas.restore()
    }

    fun release() {
        cover?.let {
            if (!it.isRecycled) it.recycle()
        }
    }
}
