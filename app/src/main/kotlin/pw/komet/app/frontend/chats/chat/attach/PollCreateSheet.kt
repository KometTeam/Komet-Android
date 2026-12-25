package pw.komet.app.frontend.chats.chat.attach

import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.Poll
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/** What the poll sheet hands back: the trimmed question and the answers that were filled in. */
data class PollDraft(
    val title: String,
    val answers: List<String>,
    val multiple: Boolean,
    val anonymous: Boolean,
) {
    /**
     * The send's `settings` in the server's bits ([Poll]). Deviation: the original packs
     * `multiple` as 1 and `anonymous` as 4, which MAX reads as anonymous and re-voting.
     */
    val settings: Int get() = (if (anonymous) Poll.ANONYMOUS else 0) or (if (multiple) Poll.MULTIPLE else 0)

    companion object {
        const val MAX_ANSWERS = 10
        const val QUESTION_LIMIT = 300
        const val ANSWER_LIMIT = 100

        /** Null until there is a question and at least two answers. */
        fun of(question: String, answers: List<String>, multiple: Boolean, anonymous: Boolean): PollDraft? {
            val title = question.trim()
            val filled = answers.map(String::trim).filter(String::isNotEmpty)
            if (title.isEmpty() || filled.size < 2) return null
            return PollDraft(title, filled, multiple, anonymous)
        }
    }
}

/**
 * The original's `showCreatePollSheet`: the question, two to ten answers (each removable once
 * there are more than two), "multiple answers" and "anonymous voting" (on by default), and
 * Create, which stays disabled until the poll is whole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PollCreateSheet(onDismiss: () -> Unit, onCreate: (PollDraft) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }
    val answers = remember { mutableStateListOf("", "") }
    var multiple by remember { mutableStateOf(false) }
    var anonymous by remember { mutableStateOf(true) }
    val draft = PollDraft.of(question, answers, multiple, anonymous)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 24.dp)
                }
                Text(
                    stringResource(R.string.poll_create_title),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = cs.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.W600,
                    fontFamily = UnboundedFontFamily,
                )
                TextButton(
                    enabled = draft != null,
                    onClick = {
                        val made = draft ?: return@TextButton
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            onDismiss()
                            onCreate(made)
                        }
                    },
                ) {
                    Text(stringResource(R.string.poll_create_submit))
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            ) {
                item(key = "question") {
                    PollField(
                        value = question,
                        onValueChange = { question = it.take(PollDraft.QUESTION_LIMIT) },
                        hint = stringResource(R.string.poll_create_question_hint),
                        fontSize = 16,
                        singleLine = false,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(R.string.poll_create_answers_title),
                        color = cs.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W600,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                itemsIndexed(answers) { index, answer ->
                    Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            PollField(
                                value = answer,
                                onValueChange = { answers[index] = it.take(PollDraft.ANSWER_LIMIT) },
                                hint = stringResource(R.string.poll_create_option_hint, index + 1),
                                fontSize = 15,
                                singleLine = true,
                            )
                        }
                        if (answers.size > 2) {
                            Box(
                                Modifier.size(48.dp).clip(CircleShape).clickable { answers.removeAt(index) },
                                contentAlignment = Alignment.Center,
                            ) {
                                SymbolIcon(Symbols.remove_circle, color = cs.onSurfaceVariant, size = 24.dp)
                            }
                        }
                    }
                }
                item(key = "options") {
                    if (answers.size < PollDraft.MAX_ANSWERS) {
                        TextButton(onClick = { answers.add("") }) {
                            SymbolIcon(Symbols.add, color = cs.primary, size = 20.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.poll_create_add_option))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    PollSwitch(stringResource(R.string.poll_create_multiple_answers), multiple) { multiple = it }
                    PollSwitch(stringResource(R.string.poll_create_anonymous), anonymous) { anonymous = it }
                }
            }
        }
    }
}

@Composable
private fun PollField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    fontSize: Int,
    singleLine: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        placeholder = { Text(hint, color = cs.onSurfaceVariant, fontSize = fontSize.sp) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        textStyle = TextStyle(fontSize = fontSize.sp, color = cs.onSurface),
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHighest,
            unfocusedContainerColor = cs.surfaceContainerHighest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = cs.primary,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PollSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalView.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                Haptics.handleMove(haptics)
                onChange(!value)
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = cs.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = value,
            onCheckedChange = {
                Haptics.handleMove(haptics)
                onChange(it)
            },
        )
    }
}
