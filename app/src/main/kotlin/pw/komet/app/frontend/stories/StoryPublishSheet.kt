package pw.komet.app.frontend.stories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.materialkolor.rememberDynamicColorScheme
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.data.stories.STORY_LIFETIMES
import pw.komet.app.data.stories.StoryAudience
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** The recorder keeps the draft alive underneath this last, dismissible step. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryPublishSheet(
    audience: StoryAudience,
    hours: Int,
    exclusionLabel: String?,
    exclusionsEnabled: Boolean,
    busy: Boolean,
    loadingConfig: Boolean,
    awaitingConfirmation: Boolean,
    publishEnabled: Boolean,
    error: String?,
    onAudience: (StoryAudience) -> Unit,
    onLifetime: (Int) -> Unit,
    onExclusions: () -> Unit,
    onPublish: () -> Unit,
    onDismiss: () -> Unit,
) {
    val holding by rememberUpdatedState(busy)
    val state = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !holding },
    )
    val scope = rememberCoroutineScope()
    val colors = rememberDynamicColorScheme(seedColor = MaterialTheme.colorScheme.primary, isDark = true, isAmoled = false)
    MaterialTheme(colorScheme = colors) {
        ModalBottomSheet(
            onDismissRequest = { if (!holding) onDismiss() },
            sheetState = state,
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
        ) {
            StoryPublishContent(
                audience, hours, exclusionLabel, exclusionsEnabled, busy, loadingConfig, awaitingConfirmation, publishEnabled, error,
                onAudience, onLifetime, onExclusions, onPublish,
                onBack = {
                    scope.launch {
                        state.hide()
                        if (!state.isVisible && !holding) onDismiss()
                    }
                },
            )
        }
    }
}

@Composable
private fun StoryPublishContent(
    audience: StoryAudience,
    hours: Int,
    exclusionLabel: String?,
    exclusionsEnabled: Boolean,
    busy: Boolean,
    loadingConfig: Boolean,
    awaitingConfirmation: Boolean,
    publishEnabled: Boolean,
    error: String?,
    onAudience: (StoryAudience) -> Unit,
    onLifetime: (Int) -> Unit,
    onExclusions: () -> Unit,
    onPublish: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val editable = !busy && !awaitingConfirmation
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.story_share_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                val backLabel = stringResource(R.string.tab_bar_back)
                IconButton(onClick = onBack, enabled = !busy) {
                    SymbolIcon(Symbols.close, colors.onSurfaceVariant, Modifier.clearAndSetSemantics { contentDescription = backLabel })
                }
            }
            Text(
                stringResource(R.string.story_publish_audience),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Column(Modifier.selectableGroup()) {
                for (choice in StoryAudience.entries) {
                    val everyone = choice == StoryAudience.Everyone
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = choice == audience, enabled = editable, role = Role.RadioButton, onClick = { onAudience(choice) })
                            .heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(40.dp), shape = CircleShape,
                            color = if (everyone) colors.primaryContainer else colors.tertiaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                SymbolIcon(
                                    if (everyone) Symbols.language else Symbols.group,
                                    if (everyone) colors.onPrimaryContainer else colors.onTertiaryContainer,
                                    Modifier.clearAndSetSemantics {},
                                )
                            }
                        }
                        Text(
                            stringResource(if (everyone) R.string.security_privacy_all else R.string.story_composer_contacts),
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        )
                        RadioButton(selected = choice == audience, onClick = null, enabled = editable)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
            if (exclusionLabel != null) {
                ShareOption(Symbols.visibility_off, exclusionLabel, enabled = editable && exclusionsEnabled, onClick = onExclusions)
            }
            var choosingDuration by rememberSaveable(editable) { mutableStateOf(false) }
            ShareOption(
                Symbols.schedule, stringResource(R.string.story_share_duration), value = stringResource(R.string.story_publish_hours, hours),
                enabled = editable, expanded = choosingDuration, onClick = { choosingDuration = !choosingDuration },
            )
            val motionMillis = if (AppearanceConfig.motion) 200 else 0
            AnimatedVisibility(
                visible = choosingDuration && editable,
                enter = expandVertically(tween(motionMillis), expandFrom = Alignment.Top),
                exit = shrinkVertically(tween(motionMillis), shrinkTowards = Alignment.Top),
            ) {
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    for (lifetime in STORY_LIFETIMES) {
                        val selected = hours == lifetime
                        Row(
                            Modifier.fillMaxWidth().selectable(selected, enabled = editable && choosingDuration, role = Role.RadioButton) {
                                onLifetime(lifetime)
                                choosingDuration = false
                            }.heightIn(min = 48.dp).padding(start = 40.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.story_publish_hours, lifetime), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            RadioButton(selected = selected, onClick = null, enabled = editable)
                        }
                    }
                }
            }
            if (loadingConfig || awaitingConfirmation && !busy) {
                Text(
                    stringResource(if (loadingConfig) R.string.story_share_loading_settings else R.string.story_publish_check),
                    Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (error != null) {
                Text(
                    error, Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Button(
            enabled = publishEnabled && !busy, onClick = onPublish,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.onSurfaceVariant, strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
            }
            Text(stringResource(if (busy) R.string.story_share_publishing else R.string.story_composer_publish))
        }
    }
}

@Composable
private fun ShareOption(icon: Int, title: String, enabled: Boolean, onClick: () -> Unit, value: String? = null, expanded: Boolean? = null) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                if (enabled && expanded != null) {
                    if (expanded) collapse { onClick(); true } else expand { onClick(); true }
                }
            }
            .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, colors.onSurfaceVariant, Modifier.clearAndSetSemantics {}, size = 22.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            value?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge) }
        }
        val endIcon = when {
            expanded != null -> Symbols.expand_more
            LocalLayoutDirection.current == LayoutDirection.Rtl -> Symbols.chevron_left
            else -> Symbols.chevron_right
        }
        SymbolIcon(endIcon, colors.onSurfaceVariant, Modifier.rotate(if (expanded == true) 180f else 0f).clearAndSetSemantics {}, size = 20.dp)
    }
}

@Preview(name = "Share story", locale = "ru", widthDp = 360, showBackground = true)
@Composable
private fun ShareStoryPreview() {
    MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            StoryPublishContent(
                StoryAudience.Contacts, 24, stringResource(R.string.story_publish_excluded_count, 2), true, false, false, false, true, null,
                {}, {}, {}, {}, {},
            )
        }
    }
}
