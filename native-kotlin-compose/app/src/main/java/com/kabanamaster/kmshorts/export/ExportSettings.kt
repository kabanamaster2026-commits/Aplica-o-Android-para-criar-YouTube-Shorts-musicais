package com.kabanamaster.kmshorts.export

/**
 * Configuração de exportação do KM Shorts.
 * Mantém os valores da exportação separados da interface.
 */
data class ExportSettings(
    val width: Int = 1080,
    val height: Int = 1920,
    val framesPerSecond: Int = 30,
    val videoBitrate: Int = 12_000_000,
    val audioBitrate: Int = 192_000,
    val outroDurationMs: Long = 2_000L,
    val useOutroCard: Boolean = true
) {
    init {
        require(width > 0 && height > 0) { "A resolução deve ser positiva." }
        require(framesPerSecond == 30 || framesPerSecond == 60) {
            "A exportação suporta 30 ou 60 FPS."
        }
        require(videoBitrate >= 2_000_000) { "O bitrate de vídeo é demasiado baixo." }
        require(audioBitrate >= 64_000) { "O bitrate de áudio é demasiado baixo." }
        require(outroDurationMs >= 0L) { "A duração do cartão final não pode ser negativa." }
    }

    companion object {
        val YouTubeShorts1080p = ExportSettings()
        val YouTubeShorts1080p60 = ExportSettings(framesPerSecond = 60, videoBitrate = 18_000_000)
    }
}
