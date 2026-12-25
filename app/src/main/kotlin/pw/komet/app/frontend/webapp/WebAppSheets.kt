package pw.komet.app.frontend.webapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import pw.komet.app.ui.theme.UnboundedFontFamily

/** One of MAX's confirmation sheets around a mini app: phone, closing, biometry, access, download. */
internal data class WebAppQuestion(
    val title: String,
    val subtitle: String?,
    val accept: String,
    val decline: String,
    val destructive: Boolean = false,
)

/** Shows one question at a time and answers it; a newer question dismisses the older one. */
@Stable
internal class WebAppAsker {
    internal var current by mutableStateOf<Pair<WebAppQuestion, CompletableDeferred<Boolean>>?>(null)
        private set

    suspend fun ask(question: WebAppQuestion): Boolean {
        val answer = CompletableDeferred<Boolean>()
        current?.second?.complete(false)
        current = question to answer
        return try {
            answer.await()
        } finally {
            if (current?.second === answer) current = null
        }
    }

    fun answer(value: Boolean) {
        current?.second?.complete(value)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebAppQuestionSheet(asker: WebAppAsker) {
    val (question, _) = asker.current ?: return
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = { asker.answer(false) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        ) {
            Text(
                question.title,
                color = cs.onSurface,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            question.subtitle?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = cs.onSurfaceVariant, fontSize = 15.sp, lineHeight = 20.25.sp)
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { asker.answer(false) }, modifier = Modifier.weight(1f)) {
                    Text(question.decline, color = cs.onSurface, maxLines = 1)
                }
                Button(
                    onClick = { asker.answer(true) },
                    modifier = Modifier.weight(1f),
                    colors = if (question.destructive) {
                        ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Text(question.accept, maxLines = 1)
                }
            }
        }
    }
}
