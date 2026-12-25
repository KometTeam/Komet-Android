package pw.komet.app.frontend.stories

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.stories.Story
import pw.komet.app.data.stories.StoryAudience
import pw.komet.app.data.stories.StoryAudienceConflict
import pw.komet.app.data.stories.selectedAudience
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification

private enum class AudienceStatus { Loading, Ready, Saving, Conflict, ReadFailed }

@Composable
internal fun StoryAudienceDialog(story: Story, onSaved: (Story) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stories = LocalAccountSession.current.stories
    val config by stories.config.collectAsStateWithLifecycle()
    val notify = LocalShowNotification.current
    val failed = stringResource(R.string.story_action_failed)
    var status by remember(story.id) { mutableStateOf(AudienceStatus.Loading) }
    var readAttempt by remember(story.id) { mutableIntStateOf(0) }
    var original by remember(story.id) { mutableStateOf<Story?>(null) }
    var selected by remember(story.id) { mutableStateOf(story.selectedAudience()) }
    var excluded by remember(story.id) { mutableStateOf(emptySet<Long>()) }
    var choosingContacts by remember(story.id) { mutableStateOf(false) }
    LaunchedEffect(stories, story.id, readAttempt) {
        status = AudienceStatus.Loading
        try {
            val current = stories.ownStoryForEdit(story)
            original = current
            selected = current.selectedAudience()
            excluded = current.blacklistIds.orEmpty().toSet()
            status = AudienceStatus.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = AudienceStatus.ReadFailed
        }
    }
    val initial = original
    val ready = status == AudienceStatus.Ready
    if (choosingContacts && config.blacklistEnabled) {
        StoryExclusionPicker(excluded.toLongArray(), config.maxBlacklistSize, onCancel = { choosingContacts = false }) {
            excluded = it.toSet()
            choosingContacts = false
        }
        return
    }
    AlertDialog(
        onDismissRequest = { if (status != AudienceStatus.Saving) onDismiss() },
        title = { Text(stringResource(R.string.story_edit_audience)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (initial != null) {
                    Column(Modifier.selectableGroup()) {
                        for (choice in StoryAudience.entries) {
                            Row(
                                Modifier.fillMaxWidth().selectable(
                                    selected = choice == selected, enabled = ready, role = Role.RadioButton,
                                    onClick = { selected = choice },
                                ).heightIn(min = 48.dp).padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = choice == selected, onClick = null, enabled = ready)
                                Text(
                                    stringResource(if (choice == StoryAudience.Contacts) R.string.story_composer_contacts else R.string.security_privacy_all),
                                    Modifier.padding(start = 12.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                    if (config.blacklistEnabled) {
                        TextButton(enabled = ready, onClick = { choosingContacts = true }) {
                            Text(stringResource(R.string.story_publish_excluded_count, excluded.size))
                        }
                    }
                }
                when (status) {
                    AudienceStatus.Loading, AudienceStatus.Saving -> CircularProgressIndicator()
                    AudienceStatus.Conflict, AudienceStatus.ReadFailed -> {
                        Text(stringResource(if (status == AudienceStatus.Conflict) R.string.story_audience_conflict else R.string.story_audience_read_failed))
                        TextButton(onClick = { readAttempt++ }) { Text(stringResource(R.string.story_audience_reload)) }
                    }
                    AudienceStatus.Ready -> Unit
                }
            }
        },
        confirmButton = {
            val changed = initial != null && (selected != initial.selectedAudience() || excluded != initial.blacklistIds.orEmpty().toSet())
            TextButton(enabled = ready && changed, onClick = {
                if (status == AudienceStatus.Ready && initial != null) {
                    status = AudienceStatus.Saving
                    scope.launch {
                        try {
                            onSaved(stories.editAudience(initial, selected, excluded))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: StoryAudienceConflict) {
                            status = AudienceStatus.Conflict
                        } catch (_: Exception) {
                            status = AudienceStatus.Ready
                            notify(failed)
                        }
                    }
                }
            }) { Text(stringResource(R.string.edit_profile_save)) }
        },
        dismissButton = {
            TextButton(enabled = status != AudienceStatus.Saving, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
