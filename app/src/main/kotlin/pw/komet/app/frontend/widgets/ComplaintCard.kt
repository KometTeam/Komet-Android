package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.complaints.ComplaintReason
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * The original's `showComplaintCard`: the reasons as radio rows (at most 42 % of the screen
 * high, scrolling past it), Close and a destructive Report that stays off until one is chosen
 * and spins while it goes; a sent report closes the card, a refused one leaves it open.
 */
@Composable
fun ComplaintCard(
    loadReasons: suspend () -> List<ComplaintReason>,
    onSend: suspend (Int) -> Boolean,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var reasons by remember { mutableStateOf<List<ComplaintReason>?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var sending by remember { mutableStateOf(false) }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
    LaunchedEffect(Unit) { reasons = loadReasons() }
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.42f).dp

    Dialog(onDismissRequest = { if (!sending) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val scale = 0.94f + 0.06f * appear.value
                    scaleX = scale
                    scaleY = scale
                    alpha = appear.value
                }
                .clip(RoundedCornerShape(22.dp))
                .background(cs.surfaceContainerHigh)
                .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.chat_info_complaint_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.chat_info_complaint_subtitle), color = cs.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            val loaded = reasons
            when {
                loaded == null -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
                loaded.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.chat_info_complaint_empty), color = cs.onSurfaceVariant, fontSize = 14.sp)
                }
                else -> Column(Modifier.heightIn(max = maxListHeight).verticalScroll(rememberScrollState())) {
                    loaded.forEach { reason ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !sending) { selected = reason.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == reason.id, onClick = null, modifier = Modifier.padding(8.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(reason.title, Modifier.weight(1f), color = cs.onSurface, fontSize = 15.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, enabled = !sending) {
                    Text(stringResource(R.string.chat_info_complaint_close), color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = {
                        val reason = selected ?: return@FilledTonalButton
                        sending = true
                        scope.launch { if (onSend(reason)) onDismiss() else sending = false }
                    },
                    enabled = selected != null && !sending,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = cs.errorContainer,
                        contentColor = cs.onErrorContainer,
                    ),
                ) {
                    if (sending) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.chat_info_complaint_send))
                    }
                }
            }
        }
    }
}
