package pw.komet.app.frontend.auth

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.text
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * Port of `call_out_confirmation_screen.dart`: the number to call from the phone being signed in,
 * which the SDK waits on, with the time left to call (`expires_after_ms`, counted on the boot
 * clock). Running out here shows the refresh at once; the SDK ends the attempt with `timeout` too.
 * Deviation: no "call received" line, since the SDK signs in the moment the server confirms the call.
 */
@Composable
fun CallOutScreen(
    phoneNumber: String,
    callNumber: String?,
    deadline: Long?,
    error: ApiError?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    BackHandler(onBack = onBack)
    val left = rememberTimeLeft(deadline)
    val expired = error == ApiError.Timeout || left == 0L
    var shownNumber by remember { mutableStateOf(callNumber) }
    LaunchedEffect(callNumber) {
        val before = shownNumber
        shownNumber = callNumber
        if (before != null && callNumber != null && callNumber != before) {
            showNotification(context.getString(R.string.call_out_new_number))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                SymbolIcon(Symbols.arrow_back, cs.onSurfaceVariant)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = phoneNumber,
                color = cs.onSurface,
                fontSize = 22.sp,
                fontWeight = FontWeight.W500,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.call_out_description),
                color = cs.outline,
                fontSize = 15.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(24.dp))
            CallNumberCard(
                number = callNumber,
                onCopy = { number ->
                    copyNumber(context, number)
                    showNotification(context.getString(R.string.msg_actions_copied))
                },
            )
            Spacer(Modifier.height(16.dp))
            CallOutStatusLine(left = left, expired = expired, waiting = callNumber == null && error == null)
            Column(Modifier.animateContentSize(tween(250)).fillMaxWidth()) {
                if (error != null && error != ApiError.Timeout) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = error.text(context),
                        color = cs.error,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.W500,
                        lineHeight = 19.sp,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            CallOutAction(
                number = callNumber,
                failed = error != null || expired,
                onDial = { number ->
                    if (!dial(context, number)) showNotification(context.getString(R.string.text_entity_dial_failed))
                },
                onRefresh = onRefresh,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Milliseconds left until [deadline], ticking each second; null when there is no deadline. */
@Composable
private fun rememberTimeLeft(deadline: Long?): Long? {
    var left by remember(deadline) { mutableStateOf(deadline?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0) }) }
    LaunchedEffect(deadline) {
        if (deadline == null) return@LaunchedEffect
        while (true) {
            val now = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            left = now
            if (now == 0L) break
            delay(now % 1_000 + 1)
        }
    }
    return left
}

@Composable
private fun CallOutStatusLine(left: Long?, expired: Boolean, waiting: Boolean) {
    val text = when {
        expired -> stringResource(R.string.call_out_expired)
        waiting || left == null -> null
        else -> stringResource(R.string.call_out_timer, formatLeft(left))
    } ?: return
    Text(text = text, color = MaterialTheme.colorScheme.outline, fontSize = 14.sp, lineHeight = 19.sp)
}

private fun formatLeft(millis: Long): String {
    val seconds = (millis + 999) / 1_000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun CallNumberCard(number: String?, onCopy: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerHigh)
            .clickable(enabled = number != null) { number?.let(onCopy) }
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        AnimatedContent(
            targetState = number,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
            label = "callNumber",
        ) { value ->
            if (value == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = cs.primary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.call_out_waiting_number), color = cs.onSurfaceVariant, fontSize = 15.sp)
                }
            } else {
                Column {
                    Text(
                        text = value,
                        color = cs.onSurface,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.W600,
                        letterSpacing = 0.5.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.call_out_tap_to_copy), color = cs.outline, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun CallOutAction(number: String?, failed: Boolean, onDial: (String) -> Unit, onRefresh: () -> Unit) {
    val busy = number == null && !failed
    Button(
        onClick = {
            when {
                failed -> onRefresh()
                number != null -> onDial(number)
            }
        },
        enabled = !busy,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        val cs = MaterialTheme.colorScheme
        if (busy) {
            CircularProgressIndicator(color = cs.onPrimary, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                SymbolIcon(if (failed) Symbols.refresh else Symbols.call, cs.onPrimary, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (failed) {
                        stringResource(R.string.call_out_refresh)
                    } else {
                        stringResource(R.string.call_out_dial, number.orEmpty())
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun dial(context: Context, number: String): Boolean = runCatching {
    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

private fun copyNumber(context: Context, number: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(number, number))
}
