package com.kabanamaster.kmshorts.export

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ponto único de entrada para exportação.
 *
 * O contrato já permite que a interface forneça imagem/capa, letras, título,
 * artista, duração e settings. O pipeline de codificação (MediaCodec + EGL
 * para vídeo e transcodificação AAC de áudio) deve ser ligado nesta classe.
 *
 * Esta etapa NÃO cria um MP4 e retorna erro de forma explícita, evitando
 * disponibilizar um ficheiro vazio ou simulado como se fosse uma exportação.
 */
class VideoExporter(
    private val context: Context,
    private val settings: ExportSettings = ExportSettings.YouTubeShorts1080p
) {
    data class ExportRequest(
        val audioUri: Uri,
        val coverBitmap: Bitmap?,
        val title: String,
        val artist: String,
        val lyrics: List<VideoRenderer.TimedLyric>,
        val startMs: Long,
        val endMs: Long,
        val outputFile: File
    )

    sealed class ExportResult {
        data class NotReady(val reason: String) : ExportResult()
        data class Failed(val reason: String, val cause: Throwable? = null) : ExportResult()
        data class Completed(val file: File) : ExportResult()
    }

    suspend fun export(request: ExportRequest): ExportResult = withContext(Dispatchers.IO) {
        try {
            require(request.endMs > request.startMs) {
                "O fim do excerto tem de ser posterior ao início."
            }
            require(request.outputFile.parentFile?.exists() == true) {
                "A pasta de destino não existe."
            }
            AudioProcessor.inspect(context, request.audioUri)
            ExportResult.NotReady(
                "O pipeline de codificação H.264/AAC e muxagem ainda não foi integrado. " +
                    "A validação do áudio foi concluída, mas não foi criado nenhum MP4."
            )
        } catch (error: Throwable) {
            ExportResult.Failed(error.message ?: "Falha na preparação da exportação.", error)
        }
    }
}
