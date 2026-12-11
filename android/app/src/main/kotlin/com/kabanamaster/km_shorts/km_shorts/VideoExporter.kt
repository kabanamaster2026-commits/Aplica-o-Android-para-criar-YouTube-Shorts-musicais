
package com.kabanamaster.km_shorts.km_shorts

import android.content.ContentValues
import android.content.Context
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
import java.io.File
import java.io.FileInputStream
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
        val frameCount = ceil(durationMs / 1000.0 * FPS).toInt()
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

            saveToGallery(context, finalFile, title, artist)

        } finally {
            tempVideo.delete()
            finalFile.delete()
        }
    }

    private fun renderVideo(
        webView: WebView,
        outputFile: File,
        frameCount: Int,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            WIDTH,
            HEIGHT
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            )
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(
            MediaFormat.MIMETYPE_VIDEO_AVC
        )

        encoder.configure(
            format,
            null,
            null,
            MediaCodec.CONFIGURE_FLAG_ENCODE
        )
        encoder.start()

        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrack = -1

        try {
            muxer = MediaMuxer(
                outputFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )

            val bufferInfo = MediaCodec.BufferInfo()

            val bitmap = android.graphics.Bitmap.createBitmap(
                WIDTH,
                HEIGHT,
                android.graphics.Bitmap.Config.ARGB_8888
            )

            val canvas = android.graphics.Canvas(bitmap)

            for (frame in 0 until frameCount) {
                val timeSeconds = frame.toDouble() / FPS

                webView.evaluateJavascript(
                    "window.kmRenderFrame($timeSeconds);",
                    null
                )

                webView.draw(canvas)

                val inputIndex = encoder.dequeueInputBuffer(10_000)

                if (inputIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputIndex)
                        ?: throw IllegalStateException(
                            "Buffer de vídeo indisponível."
                        )

                    inputBuffer.clear()

                    val yuv = bitmapToNV12(bitmap)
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
                }

                drainEncoder(
                    encoder = encoder,
                    muxer = muxer!!,
                    bufferInfo = bufferInfo,
                    muxerStarted = muxerStarted,
                    onFormatChanged = { track ->
                        videoTrack = track
                        muxerStarted = true
                    }
                )

                if (frame % 3 == 0) {
                    onProgress(
                        0.05f + 0.65f *
                            (frame.toFloat() / frameCount.coerceAtLeast(1))
                    )
                }
            }

            val endInputIndex = encoder.dequeueInputBuffer(10_000)

            if (endInputIndex >= 0) {
                encoder.queueInputBuffer(
                    endInputIndex,
                    0,
                    0,
                    durationMs * 1000L,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }

            var finished = false

            while (!finished) {
                val outputIndex = encoder.dequeueOutputBuffer(
                    bufferInfo,
                    10_000
                )

                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            videoTrack = muxer!!.addTrack(
                                encoder.outputFormat
                            )
                            muxer!!.start()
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

                            muxer!!.writeSampleData(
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

            bitmap.recycle()
            onProgress(0.72f)

        } finally {
            try {
                encoder.stop()
            } catch (_: Exception) {
            }

            encoder.release()

            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {
                }
            }

            muxer?.release()
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        muxerStarted: Boolean,
        onFormatChanged: (Int) -> Unit
    ) {
        val outputIndex = encoder.dequeueOutputBuffer(
            bufferInfo,
            0
        )

        when {
            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val track = muxer.addTrack(encoder.outputFormat)
                muxer.start()
                onFormatChanged(track)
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
                        0,
                        outputBuffer,
                        bufferInfo
                    )
                }

                encoder.releaseOutputBuffer(
                    outputIndex,
                    false
                )
            }
        }
    }

    private fun bitmapToNV12(
        bitmap: android.graphics.Bitmap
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

                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)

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

            // Sequência de vídeo sem áudio.
            val videoSequence =
                EditedMediaItemSequence.withVideoFrom(
                    listOf(videoItem)
                )

            // Sequência de áudio sem vídeo.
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
