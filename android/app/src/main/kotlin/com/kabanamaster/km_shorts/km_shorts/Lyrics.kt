package com.kabanamaster.km_shorts.km_shorts

import kotlin.math.max

data class LyricLine(val timeMs: Long, val text: String)

object LyricsParser {
    private val stamp = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")

    fun containsTimestamps(text: String): Boolean = stamp.containsMatchIn(text)

    fun parse(text: String, segmentStartMs: Long, segmentEndMs: Long): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        text.lineSequence().forEach { raw ->
            val matches = stamp.findAll(raw).toList()
            if (matches.isNotEmpty()) {
                val lyric = stamp.replace(raw, "").trim()
                if (lyric.isNotBlank()) matches.forEach { match ->
                    val min = match.groupValues[1].toLongOrNull() ?: 0L
                    val sec = match.groupValues[2].toLongOrNull() ?: 0L
                    val fraction = match.groupValues.getOrNull(3).orEmpty().padEnd(3, '0').take(3)
                    val ms = (min * 60 + sec) * 1000 + (fraction.toLongOrNull() ?: 0L)
                    if (ms in segmentStartMs..segmentEndMs) lines += LyricLine(ms - segmentStartMs, lyric)
                }
            }
        }
        if (lines.isNotEmpty()) return lines.sortedBy { it.timeMs }
        val plain = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (plain.isEmpty() || containsTimestamps(text)) return emptyList()
        val duration = max(1000L, segmentEndMs - segmentStartMs)
        return plain.mapIndexed { index, line -> LyricLine(index * duration / plain.size, line) }
    }
}
