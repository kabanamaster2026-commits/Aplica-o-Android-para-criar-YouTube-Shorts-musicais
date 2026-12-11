package com.kabanamaster.km_shorts.km_shorts

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil

object VideoExporter {

    private const val WIDTH = 1080
    private const val HEIGHT = 1920
    private const val FPS = 30
    private const val BITRATE = 8_000_000
    private const val MIME = "video/avc"

    suspend fun export(
        context: Context,
        webView: WebView,
        audioUri: Uri,
        startMs: Long,
        endMs: Long,
        title: String,
        artist: String,
        onProgress: (Float, String) -> Unit
    ): Uri {

        require(endMs > startMs) {
            "O fim do excerto tem de ser posterior ao início."
        }

        val durationMs = endMs - startMs
        val safeName = safeFileName(title, artist)

        val silentVideo = File(
            context.cacheDir,
            "km_video_${System.currentTimeMillis()}.mp4"
        )

        val finalVideo = File(
            context.cacheDir,
            "km_final_${System.currentTimeMillis()}.mp4"
        )

        try {
            onProgress(0f, "A preparar vídeo 1080 × 1920…")

            encodeHtmlVideo(
                webView = webView,
                output = silentVideo,
                durationMs = durationMs,
                onProgress = { value ->
                    onProgress(
                        value * 0.85f,
                        "A renderizar frames: ${(value * 100).toInt()}%"
                    )
                }
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.87f, "A juntar a música ao vídeo…")

            combineAudio(
                context = context,
                videoFile = silentVideo,
                audioUri = audioUri,
                startMs = startMs,
                endMs = endMs,
                outputFile = finalVideo
            )

            currentCoroutineContext().ensureActive()

            onProgress(0.97f, "A guardar o vídeo…")

            val savedUri = saveToGallery(
                context = context,
                file = finalVideo,
                fileName = safeName
            )

            onProgress(1f, "Vídeo guardado com sucesso.")

            return savedUri

        } finally {
            silentVideo.delete()
            finalVideo.delete()
        }
    }

    private suspend fun encodeHtmlVideo(
        webView: WebView,
        output: File,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {

        val durationSeconds = durationMs / 1000.0
        val totalFrames = ceil(durationSeconds * FPS)
            .toInt()
            .coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(
            WIDTH,
            HEIGHT,
            Bitmap.Config.ARGB_8888
        )

        val encoder = MediaCodec.createEncoderByType(MIME)

        val format = MediaFormat.createVideoFormat(
            MIME,
            WIDTH,
            HEIGHT
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            )
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }

        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrack = -1

        try {
            encoder.configure(
                format,
                null,
                null,
                MediaCodec.CONFIGURE_FLAG_ENCODE
            )

            encoder.start()

            muxer = MediaMuxer(
                output.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )

            for (frame in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()

                val seconds = minOf(
                    frame.toDouble() / FPS,
                    durationSeconds
                )

                renderWebFrame(
                    webView = webView,
                    seconds = seconds,
                    bitmap = bitmap
                )

                val yuv = bitmapToNv12(bitmap)

                var inputIndex = -1

                while (inputIndex < 0) {
                    currentCoroutineContext().ensureActive()
                    inputIndex = encoder.dequeueInputBuffer(10_000)
                }

                val inputBuffer = encoder.getInputBuffer(inputIndex)
                    ?: throw IllegalStateException("Buffer de vídeo indisponível.")

                inputBuffer.clear()
                inputBuffer.put(yuv)

                val presentationTimeUs =
                    frame * 1_000_000L / FPS

                encoder.queueInputBuffer(
                    inputIndex,
                    0,
                    yuv.size,
                    presentationTimeUs,
                    0
                )

                val result = drainEncoder(
                    encoder,
                    muxer,
                    muxerStarted,
                    videoTrack,
                    false
                )

                muxerStarted = result.started
                videoTrack = result.track

                onProgress(
                    (frame + 1).toFloat() / totalFrames
                )
            }

            var eosIndex = -1

            while (eosIndex < 0) {
                currentCoroutineContext().ensureActive()
                eosIndex = encoder.dequeueInputBuffer(10_000)
            }

            encoder.queueInputBuffer(
                eosIndex,
                0,
                0,
                totalFrames * 1_000_000L / FPS,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )

            var ended = false

            while (!ended) {
                currentCoroutineContext().ensureActive()

                val result = drainEncoder(
                    encoder,
                    muxer,
                    muxerStarted,
                    videoTrack,
                    true
                )

                muxerStarted = result.started
                videoTrack = result.track
                ended = result.ended
            }

            if (!muxerStarted) {
                throw IllegalStateException(
                    "O codificador não conseguiu produzir vídeo."
                )
            }

        } finally {
            bitmap.recycle()

            try {
                encoder.stop()
            } catch (_: Exception) { }

            try {
                encoder.release()
            } catch (_: Exception) { }

            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) { }
            }

            try {
                muxer?.release()
            } catch (_: Exception) { }
        }
    }

    private data class DrainResult(
        val started: Boolean,
        val track: Int,
        val ended: Boolean
    )

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        alreadyStarted: Boolean,
        currentTrack: Int,
        waitForEnd: Boolean
    ): DrainResult {

        var started = alreadyStarted
        var track = currentTrack
        var ended = false

        val info = MediaCodec.BufferInfo()

        while (true) {
            val index = encoder.dequeueOutputBuffer(
                info,
                if (waitForEnd) 10_000 else 0
            )

            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (waitForEnd) continue
                    break
                }

                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (started) {
                        throw IllegalStateException(
                            "Formato de vídeo alterado inesperadamente."
                        )
                    }

                    track = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    started = true
                }

                index >= 0 -> {
                    val buffer = encoder.getOutputBuffer(index)

                    if (buffer != null && info.size > 0) {
                        if (!started) {
                            encoder.releaseOutputBuffer(index, false)
                            throw IllegalStateException(
                                "O vídeo não iniciou corretamente."
                            )
                        }

                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)

                        muxer.writeSampleData(
                            track,
                            buffer,
                            info
                        )
                    }

                    if (
                        info.flags and
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    ) {
                        ended = true
                    }

                    encoder.releaseOutputBuffer(index, false)

                    if (ended) break
                }
            }
        }

        return DrainResult(started, track, ended)
    }

    private suspend fun renderWebFrame(
        webView: WebView,
        seconds: Double,
        bitmap: Bitmap
    ) = withContext(Dispatchers.Main) {

        if (webView.width <= 0 || webView.height <= 0) {
            throw IllegalStateException(
                "A pré-visualização ainda não está pronta."
            )
        }

        suspendCancellableCoroutine<Unit> { continuation ->

            webView.evaluateJavascript(
                "window.kmRenderFrame($seconds);"
            ) {

                webView.post {

                    if (!continuation.isActive) {
                        return@post
                    }

                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.BLACK)

                        val scaleX = WIDTH.toFloat() / webView.width
                        val scaleY = HEIGHT.toFloat() / webView.height

                        canvas.scale(scaleX, scaleY)
                        webView.draw(canvas)

                        continuation.resume(Unit)

                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            }
        }
    }

    private fun bitmapToNv12(bitmap: Bitmap): ByteArray {

        val width = bitmap.width
        val height = bitmap.height
        val frameSize = width * height

        val pixels = IntArray(frameSize)

        bitmap.getPixels(
            pixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        val output = ByteArray(frameSize + frameSize / 2)

        var yIndex = 0
        var uvIndex = frameSize

        for (row in 0 until height) {
            for (col in 0 until width) {

                val color = pixels[row * width + col]

                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)

                val y = (
                    (66 * r + 129 * g + 25 * b + 128) shr 8
                    ) + 16

                output[yIndex++] = y.coerceIn(0, 255).toByte()

                if (row % 2 == 0 && col % 2 == 0) {

                    val u = (
                        (-38 * r - 74 * g + 112 * b + 128) shr 8
                        ) + 128

                    val v = (
                        (112 * r - 94 * g - 18 * b + 128) shr 8
                        ) + 128

                    output[uvIndex++] = u.coerceIn(0, 255).toByte()
                    output[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }

        return output
    }

    @OptIn(UnstableApi::class)
    private suspend fun combineAudio(
        context: Context,
        videoFile: File,
        audioUri: Uri,
        startMs: Long,
        endMs: Long,
        outputFile: File
    ) = suspendCancellableCoroutine<Unit> { continuation ->

        val videoItem = EditedMediaItem.Builder(
            MediaItem.fromUri(Uri.fromFile(videoFile))
        ).build()

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()

        val audioMediaItem = MediaItem.Builder()
            .setUri(audioUri)
            .setClippingConfiguration(clipping)
            .build()

        val audioItem = EditedMediaItem.Builder(
            audioMediaItem
        ).build()

        val videoSequence = EditedMediaItemSequence.withVideoFrom(
            listOf(videoItem)
        )

        val audioSequence = EditedMediaItemSequence.withAudioFrom(
            listOf(audioItem)
        )

        val composition = Composition.Builder(
            videoSequence,
            audioSequence
        ).build()

        val transformer = Transformer.Builder(context)
            .addListener(
                object : Transformer.Listener {

                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult
                    ) {
                        if (continuation.isActive) {
                            continuation.resume(Unit)
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                exportException
                            )
                        }
                    }
                }
            )
            .build()

        continuation.invokeOnCancellation {
            try {
                transformer.cancel()
            } catch (_: Exception) { }

            outputFile.delete()
        }

        try {
            transformer.start(
                composition,
                outputFile.absolutePath
            )
        } catch (error: Exception) {
            if (continuation.isActive) {
                continuation.resumeWithException(error)
            }
        }
    }

    private suspend fun saveToGallery(
        context: Context,
        file: File,
        fileName: String
    ): Uri = withContext(Dispatchers.IO) {

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/KM Shorts"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collection = MediaStore.Video.Media.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )

        val uri = context.contentResolver.insert(
            collection,
            values
        ) ?: throw IllegalStateException(
            "Não foi possível criar o ficheiro na galeria."
        )

        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                FileInputStream(file).use { input ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException(
                "Não foi possível guardar o vídeo."
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val completed = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }

                context.contentResolver.update(
                    uri,
                    completed,
                    null,
                    null
                )
            }

            uri

        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun safeFileName(
        title: String,
        artist: String
    ): String {

        fun clean(value: String): String =
            value.trim()
                .replace(Regex("""[\\/:*?"<>|]"""), "")
                .replace(Regex("\\s+"), " ")
                .take(80)

        val name = clean(title).ifBlank { "Musica" }
        val performer = clean(artist).ifBlank { "Artista" }

        return "$name - $performer - lyrics.mp4"
    }
}
