package com.kabanamaster.kmshorts.export

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException

/**
 * Analisa o ficheiro de áudio selecionado e localiza a faixa de áudio.
 * Nesta fase é responsável pela validação de origem e leitura de metadados
 * para o pipeline de exportação. A transcodificação será feita pelo codificador
 * integrado em VideoExporter, quando disponível.
 */
object AudioProcessor {
    data class AudioTrackInfo(
        val trackIndex: Int,
        val mimeType: String,
        val durationUs: Long,
        val sampleRate: Int,
        val channelCount: Int,
        val format: MediaFormat
    )

    @Throws(IOException::class)
    fun inspect(context: Context, source: Uri): AudioTrackInfo {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, source, null)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    return AudioTrackInfo(
                        trackIndex = index,
                        mimeType = mime,
                        durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L),
                        sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0),
                        channelCount = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0),
                        format = format
                    )
                }
            }
            throw IOException("O ficheiro selecionado não contém uma faixa de áudio reconhecida.")
        } finally {
            extractor.release()
        }
    }

    private fun MediaFormat.getLongOrDefault(key: String, fallback: Long): Long =
        runCatching { getLong(key) }.getOrDefault(fallback)

    private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
        runCatching { getInteger(key) }.getOrDefault(fallback)
}
