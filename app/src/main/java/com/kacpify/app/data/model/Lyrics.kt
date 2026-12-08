package com.kacpify.app.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class SyncedLyricLine(
    val timeMs: Long,
    val text: String
)

@Immutable
data class LyricsResult(
    val syncedLines: List<SyncedLyricLine> = emptyList(),
    val plainLyrics: String? = null,
    val source: String = ""
) {
    val hasSynced: Boolean get() = syncedLines.isNotEmpty()
    val hasAny: Boolean get() = syncedLines.isNotEmpty() || !plainLyrics.isNullOrBlank()
}

object LrcParser {
    private val lineTimestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")

    fun parse(lrcContent: String?): List<SyncedLyricLine> {
        if (lrcContent.isNullOrBlank()) return emptyList()
        val lines = mutableListOf<SyncedLyricLine>()
        for (rawLine in lrcContent.lineSequence()) {
            val matches = lineTimestampRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val text = rawLine.replace(lineTimestampRegex, "").trim()
            for (match in matches) {
                val min = match.groupValues[1].toLongOrNull() ?: continue
                val sec = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val totalMs = min * 60_000L + sec * 1_000L + ms
                lines.add(SyncedLyricLine(timeMs = totalMs, text = text.ifEmpty { "♪" }))
            }
        }
        return lines.sortedBy { it.timeMs }
    }
}
