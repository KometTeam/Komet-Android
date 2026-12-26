package pw.komet.app.ui.format

/** "m:ss", and "h:mm:ss" from an hour up: a long voice or video must not read as 618:40. */
fun formatSeconds(seconds: Long): String {
    val total = seconds.coerceAtLeast(0L)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val rest = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, rest) else "%d:%02d".format(minutes, rest)
}

fun formatDurationMillis(millis: Long): String = formatSeconds(millis / 1000)
