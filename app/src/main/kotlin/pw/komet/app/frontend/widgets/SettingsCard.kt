package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cs.surfaceContainerHigh),
    ) {
        Column(content = content)
    }
}

@Composable
fun SettingsDivider() {
    val cs = MaterialTheme.colorScheme
    HorizontalDivider(
        modifier = Modifier.padding(start = 58.dp),
        thickness = 1.dp,
        color = cs.outlineVariant.copy(alpha = 0.35f),
    )
}

@Composable
fun SettingsNavTile(
    label: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    tintColor: Color? = null,
    isLast: Boolean = false,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    onTap: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val shape = if (isLast) RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp) else RoundedCornerShape(0.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onTap ?: {})
            .padding(horizontal = 20.dp, vertical = if (subtitle == null) 17.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else if (icon != null) {
            SymbolIcon(codepoint = icon, color = tintColor ?: cs.onSurfaceVariant, size = 22.dp)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                color = tintColor ?: cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W500,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, color = cs.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        if (trailing != null) {
            trailing()
            if (showChevron) Spacer(Modifier.width(8.dp))
        }
        if (showChevron) SymbolIcon(codepoint = Symbols.chevron_right, color = cs.outline, size = 20.dp)
    }
}

@Composable
fun SettingsToggleTile(
    icon: Int,
    label: String,
    value: Boolean,
    onChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val opacity by animateFloatAsState(if (enabled) 1f else 0.4f, tween(200), label = "toggleOpacity")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(opacity)
            .clickable(enabled = enabled) { onChanged(!value) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(codepoint = icon, color = cs.onSurfaceVariant, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W500,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(text = subtitle, color = cs.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = value, onCheckedChange = if (enabled) onChanged else null)
    }
}
