package pw.komet.app.frontend.auth

import pw.komet.app.core.calls.CallManager
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.core.config.ProxyConfig
import pw.komet.app.core.config.ProxySettings
import pw.komet.app.core.config.ProxyType
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.NotificationHost
import pw.komet.app.ui.theme.UnboundedFontFamily
import pw.komet.app.backend.SessionState

/**
 * Port of `proxy_settings_sheet.dart`: none, SOCKS5 or HTTP CONNECT, host, port, and an
 * optional user name and password; the fields fold away while the type is "none". Applying
 * saves ([ProxyConfig]) and reconnects, since the proxy is only read when a socket opens, and
 * says whether the new route answered; with "none" chosen the button turns the proxy off.
 * Reached from Settings and from the login screen's security sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxySettingsSheet(onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        NotificationHost(bottomPadding = 80.dp, modifier = Modifier.fillMaxWidth()) {
            ProxyForm()
        }
    }
}

@Composable
private fun ProxyForm() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val invalid = stringResource(R.string.proxy_invalid_host_or_port)

    val stored = remember { ProxyConfig.load(context) }
    var applied by remember { mutableStateOf(stored) }
    var type by remember { mutableStateOf(stored.type) }
    var host by remember { mutableStateOf(stored.host) }
    var port by remember { mutableStateOf(stored.port.toString()) }
    var username by remember { mutableStateOf(stored.username.orEmpty()) }
    var password by remember { mutableStateOf(stored.password.orEmpty()) }
    var directCalls by remember { mutableStateOf(stored.directCalls) }
    var busy by remember { mutableStateOf(false) }
    val active = type != ProxyType.NONE

    fun reconnect(settings: ProxySettings) {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                if (settings.isEnabled) ProxyConfig.save(context, settings) else ProxyConfig.clear(context)
            }
            applied = settings
            showNotification(reconnectAndProbe(context))
            busy = false
        }
    }

    fun apply() {
        if (!active) {
            type = ProxyType.NONE
            reconnect(ProxySettings())
            return
        }
        val address = host.trim()
        val number = ProxySettings.parsePort(port)
        if (address.isEmpty() || number == null) {
            showNotification(invalid)
            return
        }
        reconnect(
            ProxySettings(
                type = type,
                host = address,
                port = number,
                username = username.trim().ifEmpty { null },
                password = password.trim().ifEmpty { null },
                directCalls = directCalls,
            ),
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        Text(
            stringResource(R.string.proxy_settings_title),
            color = cs.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.W600,
            fontFamily = UnboundedFontFamily,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.proxy_current_state, appliedLabel(applied)),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(20.dp))
        TypeSelector(type, enabled = !busy) { type = it }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.animateContentSize(tween(200))) {
            if (active) {
                EndpointField(
                    label = stringResource(R.string.proxy_host_label),
                    value = host,
                    enabled = !busy,
                    numeric = false,
                    onChange = { host = it },
                    placeholder = "127.0.0.1",
                )
                Spacer(Modifier.height(16.dp))
                EndpointField(
                    label = stringResource(R.string.proxy_port_label),
                    value = port,
                    enabled = !busy,
                    numeric = true,
                    onChange = { entered -> port = entered.filter(Char::isDigit).take(5) },
                    placeholder = if (type == ProxyType.SOCKS5) "1080" else "8080",
                )
                Spacer(Modifier.height(16.dp))
                EndpointField(
                    label = stringResource(R.string.proxy_username_label),
                    value = username,
                    enabled = !busy,
                    numeric = false,
                    onChange = { username = it },
                )
                Spacer(Modifier.height(16.dp))
                EndpointField(
                    label = stringResource(R.string.proxy_password_label),
                    value = password,
                    enabled = !busy,
                    numeric = false,
                    onChange = { password = it },
                    secret = true,
                )
                if (CallManager.supported) {
                    Spacer(Modifier.height(12.dp))
                    DirectCallsSwitch(directCalls, enabled = !busy) { directCalls = it }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = ::apply,
            enabled = !busy && (active || applied.isEnabled),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) {
                CircularProgressIndicator(color = cs.onPrimary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                Text(stringResource(if (active) R.string.proxy_apply else R.string.proxy_disable), fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun DirectCallsSwitch(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.proxy_direct_calls), color = cs.onSurface, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(stringResource(R.string.proxy_direct_calls_hint), color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun appliedLabel(applied: ProxySettings): String {
    if (!applied.isEnabled) return stringResource(R.string.proxy_type_none)
    val type = stringResource(if (applied.type == ProxyType.SOCKS5) R.string.proxy_type_socks_5 else R.string.proxy_type_http)
    return "$type · ${applied.host}:${applied.port}"
}

/** The original's three-way segmented selector: 12 dp track, the chosen one filled with primary. */
@Composable
private fun TypeSelector(selected: ProxyType, enabled: Boolean, onSelect: (ProxyType) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val labels = listOf(
        ProxyType.NONE to stringResource(R.string.proxy_type_none),
        ProxyType.SOCKS5 to stringResource(R.string.proxy_type_socks_5),
        ProxyType.HTTP_CONNECT to stringResource(R.string.proxy_type_http),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainerHighest, RoundedCornerShape(12.dp))
            .padding(4.dp),
    ) {
        labels.forEach { (type, label) ->
            val chosen = type == selected
            val fill by animateColorAsState(if (chosen) cs.primary else Color.Transparent, tween(200), label = "proxyType")
            Box(
                Modifier
                    .weight(1f)
                    .background(fill, RoundedCornerShape(9.dp))
                    .clickable(enabled = enabled) { onSelect(type) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (chosen) cs.onPrimary else cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = if (chosen) FontWeight.W600 else FontWeight.W500,
                )
            }
        }
    }
}
