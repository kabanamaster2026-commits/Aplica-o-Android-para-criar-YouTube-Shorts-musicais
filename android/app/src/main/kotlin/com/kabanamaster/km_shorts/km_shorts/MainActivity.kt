                        .padEnd(3, '0')
                        .take(3)
                        .ifBlank { "0" }
                        .toLong()

                    result.add(
                        LyricLine(
                            minutes * 60000L +
                                seconds * 1000L +
                                fraction,
                            text
                        )
                    )
                }
            }
        }
    }

    return result.sortedBy { it.timeMs }
}

private fun parseTime(value: String): Long? {

    val match = Regex(
        """^(?:(\d+):)?(\d{1,2}):(\d{2})(?:[.,](\d{1,3}))?$"""
    ).matchEntire(value.trim()) ?: return null

    val hours = match.groupValues[1]
        .takeIf { it.isNotBlank() }
        ?.toLongOrNull() ?: 0L

    val minutes =
        match.groupValues[2].toLongOrNull() ?: return null

    val seconds =
        match.groupValues[3].toLongOrNull() ?: return null

    val millis = match.groupValues[4]
        .padEnd(3, '0')
        .take(3)
        .ifBlank { "0" }
        .toLongOrNull() ?: 0L

    if (seconds > 59 || (hours > 0 && minutes > 59)) {
        return null
    }

    return hours * 3600000L +
        minutes * 60000L +
        seconds * 1000L +
        millis
}

private fun formatTime(ms: Long): String {

    val value = ms.coerceAtLeast(0L)

    return String.format(
        Locale.US,
        "%02d:%02d.%03d",
        value / 60000L,
        (value % 60000L) / 1000L,
        value % 1000L
    )
}

private fun displayName(
    context: Context,
    uri: Uri
): String {

    var name = "Música"

    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->

        if (cursor.moveToFirst()) {

            val index = cursor.getColumnIndex(
                OpenableColumns.DISPLAY_NAME
            )

            if (index >= 0) {
                name = cursor.getString(index) ?: name
            }
        }
    }

    return name
}
