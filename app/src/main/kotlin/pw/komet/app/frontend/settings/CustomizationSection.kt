package pw.komet.app.frontend.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

enum class CustomizationCategory(val icon: Int, val label: Int) {
    Theme(Symbols.dark_mode, R.string.theme_settings_title),
    Appearance(Symbols.styler, R.string.appearance_title),
    Wallpaper(Symbols.wallpaper, R.string.settings_chat_wallpaper),
    Fonts(Symbols.text_fields, R.string.font_settings_title),
    AppIcon(Symbols.apps, R.string.settings_app_icon),
}

@Composable
fun CustomizationSection(onOpen: (CustomizationCategory) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val chevronTurns by animateFloatAsState(
        targetValue = if (expanded) 0.5f else 0f,
        animationSpec = tween(200),
        label = "chevronTurns",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cs.surfaceContainerHigh),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 20.dp, vertical = 17.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SymbolIcon(codepoint = Symbols.palette, color = cs.onSurfaceVariant, size = 22.dp)
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.settings_customization),
                    modifier = Modifier.weight(1f),
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W500,
                )
                SymbolIcon(
                    codepoint = Symbols.expand_more,
                    color = cs.outline,
                    size = 22.dp,
                    modifier = Modifier.rotate(chevronTurns * 360f),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(220)),
            ) {
                Column {
                    CustomizationCategory.entries.forEachIndexed { index, category ->
                        SettingsDivider()
                        SettingsNavTile(
                            icon = category.icon,
                            label = stringResource(category.label),
                            isLast = index == CustomizationCategory.entries.lastIndex,
                            onTap = { onOpen(category) },
                        )
                    }
                }
            }
        }
    }
}
