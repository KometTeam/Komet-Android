package pw.komet.app.frontend.auth

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.core.config.ServerConfig
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily
import pw.komet.app.backend.SessionState

/**
 * Where the client connects. Applying reconnects right away and says whether the new endpoint
 * answered, so a typo is visible before the phone number is typed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerSettingsSheet(onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val invalid = stringResource(R.string.server_invalid_host_or_port)

    var host by remember { mutableStateOf(ServerConfig.defaultHost) }
    var port by remember { mutableStateOf(ServerConfig.defaultPort.toString()) }
    var trustMincifry by remember { mutableStateOf(ServerConfig.defaultTrustMincifryCa) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val endpoint = ServerConfig.loadEndpoint(context)
        host = endpoint.host
        port = endpoint.port.toString()
        trustMincifry = endpoint.trustMincifryCa
    }

    /** The endpoint is read when the socket opens, so it only takes effect on a reconnect. */
    suspend fun reconnect() {
        showNotification(reconnectAndProbe(context))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.server_settings_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(16.dp))
            EndpointField(
                label = stringResource(R.string.server_host_label),
                value = host,
                enabled = !busy,
                numeric = false,
                onChange = { host = it },
            )
            Spacer(Modifier.height(12.dp))
            EndpointField(
                label = stringResource(R.string.server_port_label),
                value = port,
                enabled = !busy,
                numeric = true,
                onChange = { entered -> port = entered.filter(Char::isDigit).take(5) },
            )
            Spacer(Modifier.height(16.dp))
            SettingSwitch(
                title = stringResource(R.string.server_trust_mincifry_title),
                subtitle = stringResource(R.string.server_trust_mincifry_subtitle),
                checked = trustMincifry,
                enabled = !busy,
                warn = false,
                onChange = { trustMincifry = it },
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    val number = port.toIntOrNull()
                    val address = host.trim()
                    if (address.isEmpty() || number == null || number !in 1..65535) {
                        showNotification(invalid)
                        return@Button
                    }
                    busy = true
                    scope.launch {
                        ServerConfig.saveEndpoint(
                            context = context,
                            host = address,
                            port = number,
                            trustMincifryCa = trustMincifry,
                        )
                        reconnect()
                        busy = false
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = cs.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(stringResource(R.string.server_apply), fontSize = 15.sp)
                }
            }
            TextButton(
                onClick = {
                    busy = true
                    scope.launch {
                        ServerConfig.resetEndpoint(context)
                        host = ServerConfig.defaultHost
                        port = ServerConfig.defaultPort.toString()
                        trustMincifry = ServerConfig.defaultTrustMincifryCa
                        reconnect()
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.server_use_default), fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    warn: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (warn && checked) cs.error else cs.onSurface,
                fontSize = 15.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = if (warn && checked) cs.error else cs.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
internal fun EndpointField(
    label: String,
    value: String,
    enabled: Boolean,
    numeric: Boolean,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    secret: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(
            text = label,
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        TextField(
            value = value,
            onValueChange = onChange,
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    secret -> KeyboardType.Password
                    numeric -> KeyboardType.Number
                    else -> KeyboardType.Uri
                },
            ),
            placeholder = placeholder?.let { { Text(it, color = cs.onSurfaceVariant.copy(alpha = 0.6f), fontSize = 15.sp) } },
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
            shape = RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = cs.surfaceContainerHighest,
                unfocusedContainerColor = cs.surfaceContainerHighest,
                disabledContainerColor = cs.surfaceContainerHighest,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal const val RECONNECT_TIMEOUT_MILLIS = 15_000L

/**
 * Drops the connection, so the endpoint and proxy are read afresh, and asks the server for its
 * handshake: what is said is how long it took to answer, or that it did not.
 */
internal suspend fun reconnectAndProbe(context: Context): String {
    Api.disconnect()
    val probe = Api.probe(context, RECONNECT_TIMEOUT_MILLIS) ?: return context.getString(R.string.server_reconnect_failed)
    val millis = probe.roundTripMs.toLongOrNull()
    return if (millis == null) context.getString(R.string.server_settings_saved) else context.getString(R.string.server_probe_answered, millis)
}
