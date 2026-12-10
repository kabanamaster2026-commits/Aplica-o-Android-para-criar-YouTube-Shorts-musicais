
package com.kabanamaster.km_shorts.km_shorts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MimeTypes
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ShortVideoExporter {

    @OptIn(UnstableApi::class)
    suspend fun export(
        context: Context,
        audioUri: Uri,
        cover: Bitmap,
        title: String,
        artist: String,
        lyrics: List<LyricLine>,
        startMs: Long,
        endMs: Long,
        onStarted: () -> Unit = {}
    ): File = withContext(Dispatchers.Main) {

        require(endMs > startMs) {
            "O excerto selecionado não é válido."
        }

        val duration = endMs - startMs

        val output = File(
            context.cacheDir,
            "KM_Shorts_${System.currentTimeMillis()}.mp4"
        )

        if (output.exists()) {
            output.delete()
        }

        val blank = Bitmap.createBitmap(
            1080,
            1920,
            Bitmap.Config.ARGB_8888
        )

        Canvas(blank).drawColor(Color.BLACK)

        val still = File(context.cacheDir, "km_base_frame.png")

        still.outputStream().use {
            blank.compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        blank.recycle()

        val renderer = ShortVisualRenderer(
            cover,
            title,
            artist,
            lyrics,
            duration
        )

        val overlay = object : CanvasOverlay(true) {

            override fun onDraw(
                canvas: Canvas,
                presentationTimeUs: Long
            ) {
                renderer.draw(
                    canvas,
                    presentationTimeUs / 1000L
                )
            }
        }

        val overlayEffect = OverlayEffect(listOf(overlay))

        val imageItem = MediaItem.Builder()
            .setUri(Uri.fromFile(still))
            .setImageDurationMs(duration)
            .build()

        val video = EditedMediaItem.Builder(imageItem)
            .setFrameRate(30)
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(overlayEffect)
                )
            )
            .build()

        val audioItem = MediaItem.Builder()
            .setUri(audioUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            )
            .build()

        val audio = EditedMediaItem.Builder(audioItem)
            .setRemoveVideo(true)
            .build()

        // Compatibilidade com a versão Media3 1.6.1
        val videoSequence = EditedMediaItemSequence.Builder(
            listOf(video)
        ).build()

        val audioSequence = EditedMediaItemSequence.Builder(
            listOf(audio)
        ).build()

        val composition = Composition.Builder(
            videoSequence,
            audioSequence
        ).build()

        val finished = CompletableDeferred<File>()

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {

                override fun onCompleted(
                    composition: Composition,
                    exportResult: ExportResult
                ) {
                    if (output.exists() && output.length() > 0L) {
                        finished.complete(output)
                    } else {
                        finished.completeExceptionally(
                            IllegalStateException("O MP4 ficou vazio.")
                        )
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    finished.completeExceptionally(exportException)
                }
            })
            .build()

        onStarted()

        transformer.start(
            composition,
            output.absolutePath
        )

        try {
            finished.await()
        } finally {
            still.delete()
        }
    }
}
