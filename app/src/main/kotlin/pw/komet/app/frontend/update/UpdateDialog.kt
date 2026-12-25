package pw.komet.app.frontend.update

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.core.update.AppUpdate
import pw.komet.app.core.update.UpdateChecker
import pw.komet.app.core.update.UpdateInstallStatus
import pw.komet.app.core.update.UpdateInstaller
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily
import kotlin.math.roundToInt

/**
 * The original's `showUpdateDialog` and its progress dialog, as a bottom sheet like the proxy
 * one (owner's choice; the original's is a centred dialog): the version and what is new,
 * Update, then Later and Skip (this version is not offered again by itself). Update turns the
 * button into the download's progress, the sheet holding on until the APK is handed to the
 * installer; a failure says so — the original then opens its downloads page, which is
 * private here, so the notice is all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(update: AppUpdate, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val failed = stringResource(R.string.update_download_failed)
    val allowInstall = stringResource(R.string.update_allow_install)
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val holding by rememberUpdatedState(downloading)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !holding },
    )

    if (downloading) {
        LaunchedEffect(update) {
            val ready = UpdateInstaller.downloaded(context, update)
            val status = if (ready != null) {
                UpdateInstaller.install(context, ready)
            } else {
                UpdateInstaller.downloadAndInstall(context, update) { progress = it }
            }
            when (status) {
                UpdateInstallStatus.Started -> Unit
                UpdateInstallStatus.NeedsPermission -> showNotification(allowInstall)
                else -> showNotification(failed)
            }
            downloading = false
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!downloading) onDismiss() },
        sheetState = sheetState,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.update_available_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.update_available_body, update.version),
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 18.9.sp,
            )
            if (update.notes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.update_whats_new),
                    color = cs.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.W600,
                    letterSpacing = 0.4.sp,
                )
                Spacer(Modifier.height(6.dp))
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    Text(update.notes, color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.2.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            AnimatedContent(
                targetState = downloading,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                label = "update",
            ) { busy ->
                if (busy) {
                    Column(Modifier.fillMaxWidth().height(96.dp)) {
                        Text(stringResource(R.string.update_downloading), color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W600)
                        Spacer(Modifier.height(16.dp))
                        val bar = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(8.dp))
                        if (progress > 0f) {
                            LinearProgressIndicator(progress = { progress }, modifier = bar, trackColor = cs.surfaceContainerHighest)
                        } else {
                            LinearProgressIndicator(modifier = bar, trackColor = cs.surfaceContainerHighest)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("${(progress * 100).roundToInt()}%", color = cs.onSurfaceVariant, fontSize = 13.sp)
                    }
                } else {
                    Column(Modifier.fillMaxWidth().height(96.dp)) {
                        Button(
                            onClick = { downloading = true },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.update_action), fontSize = 15.sp) }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_later), color = cs.onSurfaceVariant) }
                            TextButton(onClick = {
                                UpdateChecker.skip(context, update.tag)
                                onDismiss()
                            }) { Text(stringResource(R.string.update_skip), color = cs.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}

/** The original's startup prompt: once per start of the signed-in app, quiet unless something newer is out. */
@Composable
fun StartupUpdatePrompt() {
    val context = LocalContext.current
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    LaunchedEffect(Unit) { update = UpdateChecker.check(context) }
    update?.let { UpdateSheet(it) { update = null } }
}
