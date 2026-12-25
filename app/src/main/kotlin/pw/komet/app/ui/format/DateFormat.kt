package pw.komet.app.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import java.util.Calendar

/** Month names come from resources, not the platform formatter, to match the original. */
@Composable
fun formatClock(millis: Long): String {
    if (millis <= 0L) return ""
    val calendar = calendarAt(millis)
    return "%02d:%02d".format(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE))
}

@Composable
fun formatCallDate(millis: Long): String {
    if (millis <= 0L) return ""
    val months = stringArrayResource(R.array.months_short)
    val calendar = calendarAt(millis)
    return "${calendar.get(Calendar.DAY_OF_MONTH)} ${months[calendar.get(Calendar.MONTH)]}"
}

/** "29.08.2026" — the original's `formatDateNumeric`. */
fun formatDateNumeric(millis: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = millis }
    return "%02d.%02d.%d".format(calendar.get(Calendar.DAY_OF_MONTH), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.YEAR))
}

/** "29 авг 2026" — the original's `formatDateWords`. */
@Composable
fun formatDateWords(millis: Long): String {
    val months = stringArrayResource(R.array.months_short)
    val calendar = calendarAt(millis)
    return "${calendar.get(Calendar.DAY_OF_MONTH)} " +
        "${months[calendar.get(Calendar.MONTH)]} ${calendar.get(Calendar.YEAR)}"
}

/** "29 авг 2026, 12:30" — the wording the original uses when it names a moment. */
@Composable
fun formatDateTimeWords(millis: Long): String = "${formatDateWords(millis)}, ${formatClock(millis)}"

fun isToday(millis: Long): Boolean {
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val now = Calendar.getInstance()
    return then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
}

@Composable
fun formatChatListTime(millis: Long): String {
    if (millis <= 0L) return ""
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val months = stringArrayResource(R.array.months_short)
    val clock = formatClock(millis)
    val calendar = calendarAt(millis)
    val now = calendarAt(System.currentTimeMillis())
    val daysApart = daysBetween(calendar, now)
    return when {
        daysApart == 0 -> clock
        daysApart in 1..6 -> weekdays[calendar.get(Calendar.DAY_OF_WEEK) - 1]
        else -> "${calendar.get(Calendar.DAY_OF_MONTH)} ${months[calendar.get(Calendar.MONTH)]}"
    }
}

@Composable
fun formatDaySeparator(millis: Long): String {
    val calendar = calendarAt(millis)
    val now = calendarAt(System.currentTimeMillis())
    val daysApart = daysBetween(calendar, now)
    if (daysApart == 0) return stringResource(R.string.date_today)
    if (daysApart == 1) return stringResource(R.string.date_yesterday)
    val months = stringArrayResource(R.array.months_genitive)
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    val month = months[calendar.get(Calendar.MONTH)]
    return if (calendar.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
        "$day $month"
    } else {
        "$day $month ${calendar.get(Calendar.YEAR)}"
    }
}

@Composable
fun formatLastSeen(millis: Long): String {
    if (millis <= 0L) return stringResource(R.string.chat_info_last_seen)
    val now = System.currentTimeMillis()
    val minutes = ((now - millis) / 60_000L).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.last_seen_just_now)
        minutes < 60 -> stringResource(R.string.last_seen_minutes_ago, minutes)
        minutes < 60 * 24 -> stringResource(R.string.last_seen_hours_ago, minutes / 60)
        minutes < 60 * 24 * 7 -> stringResource(R.string.last_seen_days_ago, minutes / (60 * 24))
        else -> stringResource(R.string.last_seen_on_date, formatDaySeparator(millis))
    }
}

@Composable
private fun calendarAt(millis: Long): Calendar =
    remember(millis) { Calendar.getInstance().apply { timeInMillis = millis } }

private fun daysBetween(from: Calendar, to: Calendar): Int {
    val start = startOfDay(from)
    val end = startOfDay(to)
    return ((end - start) / 86_400_000L).toInt()
}

private fun startOfDay(calendar: Calendar): Long {
    val copy = calendar.clone() as Calendar
    copy.set(Calendar.HOUR_OF_DAY, 0)
    copy.set(Calendar.MINUTE, 0)
    copy.set(Calendar.SECOND, 0)
    copy.set(Calendar.MILLISECOND, 0)
    return copy.timeInMillis
}
