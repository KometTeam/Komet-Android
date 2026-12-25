package pw.komet.app.frontend.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.security.PinCredential
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * The original's `PasscodeSetupScreen`: the code typed twice, the padlock closing as the
 * second round starts. Digits typed during the short pause after the fourth are carried into
 * the repeat, so a fast typist loses nothing; a mismatch starts over with a shake.
 */
@Composable
fun PasscodeSetupScreen(title: String, onSave: suspend (String) -> Unit, onDone: () -> Unit, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var carry by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var mismatch by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorTick by remember { mutableIntStateOf(0) }
    val awaitingConfirmation = !confirming && pin.length == PinCredential.LENGTH

    fun advance() {
        scope.launch {
            delay(140)
            if (!confirming) {
                first = pin
                pin = carry
                carry = ""
                confirming = true
                if (pin.length == PinCredential.LENGTH) advance()
                return@launch
            }
            if (pin != first) {
                Haptics.error(view)
                first = ""
                pin = ""
                confirming = false
                mismatch = true
                errorTick++
                return@launch
            }
            saving = true
            onSave(pin)
            onDone()
        }
    }

    fun type(digit: Int) {
        if (saving) return
        if (awaitingConfirmation) {
            if (carry.length < PinCredential.LENGTH) carry += digit
            return
        }
        if (pin.length >= PinCredential.LENGTH) return
        pin += digit
        mismatch = false
        if (pin.length == PinCredential.LENGTH) advance()
    }

    fun erase() {
        if (awaitingConfirmation) {
            carry = carry.dropLast(1)
            return
        }
        if (!saving && pin.isNotEmpty()) pin = pin.dropLast(1)
    }

    val closed by animateFloatAsState(if (confirming) 1f else 0f, tween(420, easing = EaseOutBack), label = "setupLock")
    val heading = stringResource(if (confirming) R.string.passcode_repeat else R.string.passcode_create)
    val hint = stringResource(if (mismatch) R.string.passcode_mismatch else R.string.passcode_digits_hint)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().navigationBarsPadding()) {
        KometTopBar(title = title, onBack = onBack)
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .focusRequester(focus)
                .onKeyEvent { event ->
                    event.digit()?.let { type(it); return@onKeyEvent true }
                    if (event.isBackspace()) { erase(); true } else false
                }
                .focusable(),
        ) {
            PasscodeArrangement(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                gapWeight = 4f,
                info = {
                LockGlyph(closed, cs.primary, cs.surface, Modifier.size(72.dp))
                Spacer(Modifier.height(30.dp))
                AnimatedContent(heading, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) }, label = "setupTitle") {
                    Text(it, color = cs.onSurface, fontSize = 21.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
                }
                Spacer(Modifier.height(8.dp))
                Text(hint, color = if (mismatch) cs.error else cs.onSurfaceVariant, fontSize = 13.5.sp)
                Spacer(Modifier.height(30.dp))
                PasscodeDots(PinCredential.LENGTH, pin.length, errorTick, cs.primary)
                },
            ) { keySize ->
                PasscodeKeypad(onDigit = ::type, onBackspace = ::erase, enabled = !saving, canErase = pin.isNotEmpty(), keySize = keySize)
            }
        }
    }
}
