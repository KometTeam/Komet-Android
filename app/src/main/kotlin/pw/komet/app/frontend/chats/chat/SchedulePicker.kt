package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.ui.theme.UnboundedFontFamily
import java.util.Calendar

private const val DAY_COUNT = 366
private val RowHeight = 40.dp
private val WheelHeight = 190.dp

/**
 * The "send later" wheels: day, hour, minute, as in the original. The choice is read from the
 * scroll position itself, so there is no separate selection to keep in step with it.
 */
@Composable
internal fun SchedulePickerSheet(
    title: String,
    initialMillis: Long?,
    onPick: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val today = remember { startOfToday() }
    val base = remember(initialMillis) { initialMillis?.takeIf { it > now() } ?: (now() + MINUTE) }
    val baseCalendar = remember(base) { Calendar.getInstance().apply { timeInMillis = base } }

    val dayState = rememberLazyListState(daysBetween(today, base).coerceIn(0, DAY_COUNT - 1))
    val hourState = rememberLazyListState(baseCalendar.get(Calendar.HOUR_OF_DAY))
    val minuteState = rememberLazyListState(baseCalendar.get(Calendar.MINUTE))

    val selected by remember {
        derivedStateOf {
            momentOf(today, dayState.selectedIndex, hourState.selectedIndex, minuteState.selectedIndex)
        }
    }

    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
        Text(
            text = title,
            color = cs.onSurface,
            fontSize = 18.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.W600,
            fontFamily = UnboundedFontFamily,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.height(WheelHeight)) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(RowHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.primary.copy(alpha = 0.07f)),
            )
            Row(Modifier.fillMaxWidth()) {
                val dayLabels = dayLabels(today)
                Wheel(
                    state = dayState,
                    count = DAY_COUNT,
                    label = dayLabels,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.weight(3f),
                )
                Wheel(
                    state = hourState,
                    count = 24,
                    label = ::pad2,
                    alignment = Alignment.Center,
                    modifier = Modifier.weight(1f),
                )
                Wheel(
                    state = minuteState,
                    count = 60,
                    label = ::pad2,
                    alignment = Alignment.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { onPick(selected) },
            enabled = selected > now(),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = confirmLabel(selected, dayState.selectedIndex),
                fontSize = 16.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.W600,
            )
        }
    }
}

@Composable
private fun Wheel(
    state: LazyListState,
    count: Int,
    label: (Int) -> String,
    alignment: Alignment,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    LazyColumn(
        state = state,
        modifier = modifier.height(WheelHeight),
        flingBehavior = rememberSnapFlingBehavior(state),
        contentPadding = PaddingValues(vertical = (WheelHeight - RowHeight) / 2),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        items(count) { index ->
            Box(
                Modifier.height(RowHeight).fillMaxWidth().padding(horizontal = 14.dp),
                contentAlignment = alignment,
            ) {
                Text(
                    text = label(index),
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The row resting in the middle of the wheel; the scroll offset decides, nothing else. */
private val LazyListState.selectedIndex: Int
    get() = if (firstVisibleItemScrollOffset > 0) firstVisibleItemIndex + 1 else firstVisibleItemIndex

@Composable
private fun dayLabels(today: Long): (Int) -> String {
    val todayLabel = stringResource(R.string.date_today)
    val tomorrowLabel = stringResource(R.string.date_tomorrow)
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val months = stringArrayResource(R.array.months_short)
    return remember(today, todayLabel, tomorrowLabel) {
        { index ->
            when (index) {
                0 -> todayLabel
                1 -> tomorrowLabel
                else -> {
                    val day = Calendar.getInstance().apply {
                        timeInMillis = today
                        add(Calendar.DAY_OF_YEAR, index)
                    }
                    val weekday = weekdays[day.get(Calendar.DAY_OF_WEEK) - 1]
                    "$weekday, ${day.get(Calendar.DAY_OF_MONTH)} ${months[day.get(Calendar.MONTH)]}."
                }
            }
        }
    }
}

@Composable
private fun confirmLabel(millis: Long, dayIndex: Int): String {
    val months = stringArrayResource(R.array.months_short)
    val calendar = Calendar.getInstance().apply { timeInMillis = millis }
    val clock = "%02d:%02d".format(
        calendar.get(Calendar.HOUR_OF_DAY),
        calendar.get(Calendar.MINUTE),
    )
    val day = when (dayIndex) {
        0 -> stringResource(R.string.schedule_day_today)
        1 -> stringResource(R.string.schedule_day_tomorrow)
        else -> "${calendar.get(Calendar.DAY_OF_MONTH)} ${months[calendar.get(Calendar.MONTH)]}"
    }
    return stringResource(R.string.schedule_send_at, day, clock)
}

private fun pad2(value: Int): String = "%02d".format(value)

private fun now(): Long = System.currentTimeMillis()

private const val MINUTE = 60_000L

private fun startOfToday(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun daysBetween(startOfToday: Long, millis: Long): Int {
    val target = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val start = Calendar.getInstance().apply { timeInMillis = startOfToday }
    var days = 0
    while (start.timeInMillis < target.timeInMillis && days < DAY_COUNT) {
        start.add(Calendar.DAY_OF_YEAR, 1)
        days++
    }
    return days
}

private fun momentOf(startOfToday: Long, dayIndex: Int, hour: Int, minute: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = startOfToday
        add(Calendar.DAY_OF_YEAR, dayIndex)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }.timeInMillis
