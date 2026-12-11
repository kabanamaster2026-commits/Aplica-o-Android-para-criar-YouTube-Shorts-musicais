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
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil

object VideoExporter {

    private const val WIDTH = 1080
    private const val HEIGHT = 1920
    private const val FPS = 30
    private const val BITRATE = 8_000_000

    suspend fun export(
        context: Context,
        webView: WebView,
        audioUri: Uri,
        startMs: Long,
        endMs: Long,
        title: String,
        artist: String,
        onProgress: (Float) -> Unit
    ): Uri = withContext(Dispatchers.IO) {

        require(endMs > startMs) {
            "O fim do excerto tem de ser posterior ao início."
        }

        val durationMs = endMs - startMs
        val frameCount = ceil(
            durationMs / 1000.0 * FPS
        ).toInt().coerceAtLeast(1)

        val tempVideo = File(
            context.cacheDir,
            "km_video_${System.currentTimeMillis()}.mp4"
        )

        val finalFile = File(
            context.cacheDir,
            safeFileName("$title - $artist - lyrics") + ".mp4"
        )

        try {
            withContext(Dispatchers.Main) {
                renderVideo(
                    webView = webView,
                    outputFile = tempVideo,
                    frameCount = frameCount,
                    durationMs = durationMs,
                    onProgress = onProgress
                )
            }

            combineAudio(
                context = context,
                videoFile = tempVideo,
                audioUri = audioUri,
                startMs = startMs,
                endMs = endMs,
                outputFile = finalFile,
                onProgress = onProgress
            )

            onProgress(0.98f)

            saveToGallery(
                context,
                finalFile,
                title,
                artist
            )

        } finally {
            tempVideo.delete()
            finalFile.delete()
        }
    }

    private suspend fun renderVideo(
        webView: WebView,
        outputFile: File,
        frameCount: Int,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ) {
        require(webView.width > 0 && webView.height > 0) {
            "A pré-visualização não tem dimensões válidas."
        }

        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            WIDTH,
            HEIGHT
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(
            MediaFormat.MIMETYPE_VIDEO_AVC
        )

        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrack = -1
        var inputFinished = false

        val bufferInfo = MediaCodec.BufferInfo()

        val bitmap = Bitmap.createBitmap(
            WIDTH,
            HEIGHT,
            Bitmap.Config.ARGB_8888
        )

        val canvas = Canvas(bitmap)

        try {
            encoder.configure(
                format,
                null,
                null,
                MediaCodec.CONFIGURE_FLAG_ENCODE
            )

            encoder.start()

            muxer = MediaMuxer(
                outputFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )

            val sourceWidth = webView.width
            val sourceHeight = webView.height

            val scaleX = WIDTH.toFloat() / sourceWidth
            val scaleY = HEIGHT.toFloat() / sourceHeight

            val frameDurationUs = 1_000_000L / FPS

            for (frame in 0 until frameCount) {

                val timeSeconds = frame.toDouble() / FPS

                renderWebFrame(
                    webView,
                    timeSeconds
                )

                bitmap.eraseColor(Color.BLACK)

                canvas.save()
                canvas.scale(scaleX, scaleY)
                webView.draw(canvas)
                canvas.restore()

                val yuv = bitmapToNV12(bitmap)

                var inputIndex = -1

                while (inputIndex < 0) {
                    inputIndex = encoder.dequeueInputBuffer(10_000)

                    drainEncoder(
                        encoder,
                        muxer,
                        bufferInfo,
                        onFormatChanged = { track ->
                            videoTrack = track
                            muxerStarted = true
                        },
                        muxerStarted = muxerStarted,
                        trackIndex = videoTrack
                    )
                }

                val inputBuffer = encoder.getInputBuffer(inputIndex)
                    ?: throw IllegalStateException(
                        "Buffer de vídeo indisponível."
                    )

                inputBuffer.clear()

                if (yuv.size > inputBuffer.capacity()) {
                    throw IllegalStateException(
                        "O buffer do codificador é demasiado pequeno."
                    )
                }

                inputBuffer.put(yuv)

                encoder.queueInputBuffer(
                    inputIndex,
                    0,
                    yuv.size,
                    frame * frameDurationUs,
                    0
                )

                drainEncoder(
                    encoder,
                    muxer,
                    bufferInfo,
                    onFormatChanged = { track ->
                        videoTrack = track
                        muxerStarted = true
                    },
                    muxerStarted = muxerStarted,
                    trackIndex = videoTrack
                )

                if (frame % 3 == 0) {
                    onProgress(
                        0.05f + 0.65f *
                            (frame.toFloat() /
                                frameCount.coerceAtLeast(1))
                    )
                }
            }

            var endIndex = -1

            while (endIndex < 0) {
                endIndex = encoder.dequeueInputBuffer(10_000)
            }

            encoder.queueInputBuffer(
                endIndex,
                0,
                0,
                durationMs * 1000L,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )

            inputFinished = true

            var finished = false

            while (!finished) {

                val outputIndex = encoder.dequeueOutputBuffer(
                    bufferInfo,
                    10_000
                )

                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {

                        if (!muxerStarted) {
                            videoTrack = muxer.addTrack(
                                encoder.outputFormat
                            )

                            muxer.start()
                            muxerStarted = true
                        }
                    }

                    outputIndex >= 0 -> {

                        val outputBuffer =
                            encoder.getOutputBuffer(outputIndex)

                        if (
                            bufferInfo.size > 0 &&
                            outputBuffer != null &&
                            muxerStarted
                        ) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(
                                bufferInfo.offset + bufferInfo.size
                            )

                            muxer.writeSampleData(
                                videoTrack,
                                outputBuffer,
                                bufferInfo
                            )
                        }

                        if (
                            bufferInfo.flags and
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        ) {
                            finished = true
                        }

                        encoder.releaseOutputBuffer(
                            outputIndex,
                            false
                        )
                    }
                }
            }

            if (!muxerStarted) {
                throw IllegalStateException(
                    "O codificador não iniciou a faixa de vídeo."
                )
            }

            onProgress(0.72f)

        } finally {

            bitmap.recycle()

            try {
                if (inputFinished) {
                    encoder.stop()
                } else {
                    encoder.stop()
                }
            } catch (_: Exception) {
            }

            try {
                encoder.release()
            } catch (_: Exception) {
            }

            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {
                }
            }

            try {
                muxer?.release()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun renderWebFrame(
        webView: WebView,
        seconds: Double
    ) {
        withTimeout(5000L) {
            suspendCancellableCoroutine<Unit> { continuation ->

                webView.evaluateJavascript(
                    """
                    (function() {
                        if (typeof window.kmRenderFrame !== 'function') {
                            return 'KM_RENDER_FUNCTION_MISSING';
                        }

                        window.kmRenderFrame($seconds);

                        return 'KM_FRAME_UPDATED';
                    })();
                    """.trimIndent()
                ) { result ->

                    if (!continuation.isActive) return@evaluateJavascript

                    if (
                        result == "\"KM_FRAME_UPDATED\"" ||
                        result == "null"
                    ) {
                        webView.post {
                            webView.invalidate()

                            webView.post {
                                if (continuation.isActive) {
                                    continuation.resume(Unit)
                                }
                            }
                        }
                    } else {
                        continuation.resumeWithException(
                            IllegalStateException(
                                "O HTML não conseguiu atualizar o fotograma: $result"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        onFormatChanged: (Int) -> Unit,
        muxerStarted: Boolean,
        trackIndex: Int
    ) {
        while (true) {

            val outputIndex = encoder.dequeueOutputBuffer(
                bufferInfo,
                0
            )

            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    return
                }

                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {

                    if (!muxerStarted) {
                        val track = muxer.addTrack(
                            encoder.outputFormat
                        )

                        muxer.start()
                        onFormatChanged(track)
                    }
                }

                outputIndex >= 0 -> {

                    val outputBuffer =
                        encoder.getOutputBuffer(outputIndex)

                    if (
                        bufferInfo.size > 0 &&
                        outputBuffer != null &&
                        muxerStarted &&
                        trackIndex >= 0
                    ) {
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(
                            bufferInfo.offset + bufferInfo.size
                        )

                        muxer.writeSampleData(
                            trackIndex,
                            outputBuffer,
                            bufferInfo
                        )
                    }

                    val endOfStream =
                        bufferInfo.flags and
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0

                    encoder.releaseOutputBuffer(
                        outputIndex,
                        false
                    )

                    if (endOfStream) return
                }
            }
        }
    }

    private fun bitmapToNV12(
        bitmap: Bitmap
    ): ByteArray {

        val width = bitmap.width
        val height = bitmap.height

        val argb = IntArray(width * height)

        bitmap.getPixels(
            argb,
            0,
            width,
            0,
            0,
            width,
            height
        )

        val yuv = ByteArray(width * height * 3 / 2)

        var yIndex = 0
        var uvIndex = width * height

        for (row in 0 until height) {
            for (col in 0 until width) {

                val pixel = argb[row * width + col]

                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)

                val y = (
                    (66 * r + 129 * g + 25 * b + 128) shr 8
                ) + 16

                yuv[yIndex++] = y.coerceIn(0, 255).toByte()

                if (row % 2 == 0 && col % 2 == 0) {

                    val u = (
                        (-38 * r - 74 * g + 112 * b + 128) shr 8
                    ) + 128

                    val v = (
                        (112 * r - 94 * g - 18 * b + 128) shr 8
                    ) + 128

                    yuv[uvIndex++] = u.coerceIn(0, 255).toByte()
                    yuv[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }

        return yuv
    }

    @OptIn(UnstableApi::class)
    private suspend fun combineAudio(
        context: Context,
        videoFile: File,
        audioUri: Uri,
        startMs: Long,
        endMs: Long,
        outputFile: File,
        onProgress: (Float) -> Unit
    ) {
        suspendCancellableCoroutine<Unit> { continuation ->

            val videoItem = EditedMediaItem.Builder(
                MediaItem.fromUri(Uri.fromFile(videoFile))
            )
                .setRemoveAudio(true)
                .build()

            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(audioUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(startMs)
                            .setEndPositionMs(endMs)
                            .build()
                    )
                    .build()
            )
                .setRemoveVideo(true)
                .build()

            val videoSequence =
                EditedMediaItemSequence.withVideoFrom(
                    listOf(videoItem)
                )

            val audioSequence =
                EditedMediaItemSequence.withAudioFrom(
                    listOf(audioItem)
                )

            val composition = Composition.Builder(
                listOf(videoSequence, audioSequence)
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
                transformer.cancel()
            }

            transformer.start(
                composition,
                outputFile.absolutePath
            )

            onProgress(0.75f)
        }
    }

    private fun saveToGallery(
        context: Context,
        file: File,
        title: String,
        artist: String
    ): Uri {

        val values = ContentValues().apply {

            put(
                MediaStore.Video.Media.DISPLAY_NAME,
                safeFileName("$title - $artist - lyrics") + ".mp4"
            )

            put(
                MediaStore.Video.Media.MIME_TYPE,
                "video/mp4"
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/KM Shorts"
                )

                put(
                    MediaStore.Video.Media.IS_PENDING,
                    1
                )
            }
        }

        val collection =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }

        val uri = context.contentResolver.insert(
            collection,
            values
        ) ?: throw IllegalStateException(
            "Não foi possível guardar o vídeo."
        )

        try {

            context.contentResolver.openOutputStream(uri)?.use { output ->

                FileInputStream(file).use { input ->
                    input.copyTo(output)
                }

            } ?: throw IllegalStateException(
                "Não foi possível abrir o destino do vídeo."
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

            return uri

        } catch (error: Exception) {

            context.contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun safeFileName(value: String): String {

        return value
            .replace(Regex("[\\\\/:*?\"<>|]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "KM Shorts" }
    }
}
