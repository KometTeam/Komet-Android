package pw.komet.app.frontend.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.security.PinCredential
import pw.komet.app.frontend.widgets.Haptics

/** A digit typed on a hardware keyboard, or null. */
internal fun KeyEvent.digit(): Int? {
    if (type != KeyEventType.KeyDown) return null
    val code = utf16CodePoint
    return if (code in '0'.code..'9'.code) code - '0'.code else null
}

internal fun KeyEvent.isBackspace(): Boolean = type == KeyEventType.KeyDown && key == Key.Backspace

/**
 * The original's `PasscodePrompt`: [header], the dots, a status line (tries left after a miss,
 * the lockout's countdown while it lasts) and the keypad; the code goes to [onSubmit] as soon
 * as its fourth digit is typed.
 */
@Composable
fun PasscodePrompt(
    credential: PinCredential,
    onSubmit: suspend (String) -> Boolean,
    header: @Composable () -> Unit,
    onBiometric: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val blockedUntil by credential.blockedUntil.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }
    var errorTick by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val blocked = blockedUntil != null
    LaunchedEffect(blockedUntil) {
        if (blockedUntil == null) return@LaunchedEffect
        pin = ""
        while (true) {
            now = System.currentTimeMillis()
            credential.refreshLockout()
            delay(1_000)
        }
    }

    fun submit() {
        checking = true
        scope.launch {
            val ok = runCatching { onSubmit(pin) }.getOrDefault(false)
            checking = false
            if (ok) return@launch
            Haptics.error(view)
            pin = ""
            wrong = true
            errorTick++
        }
    }

    fun type(digit: Int) {
        if (checking || blocked || pin.length >= PinCredential.LENGTH) return
        pin += digit
        wrong = false
        if (pin.length == PinCredential.LENGTH) submit()
    }

    fun erase() {
        if (!checking && pin.isNotEmpty()) pin = pin.dropLast(1)
    }

    val status = when {
        blockedUntil != null -> {
            val seconds = ((blockedUntil!! - now) / 1000).coerceIn(0, 3600)
            stringResource(R.string.lock_blocked, "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
        }
        wrong -> stringResource(R.string.lock_attempts_left, credential.attemptsLeft)
        else -> ""
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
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
            gapWeight = 3f,
            info = {
            header()
            Spacer(Modifier.height(30.dp))
            PasscodeDots(PinCredential.LENGTH, pin.length, errorTick, cs.primary)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 24.dp), contentAlignment = Alignment.TopCenter) {
                AnimatedContent(status, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "lockStatus") {
                    Text(
                        it,
                        color = if (blocked || wrong) cs.error else cs.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            },
        ) { keySize ->
            PasscodeKeypad(
                onDigit = ::type,
                onBackspace = ::erase,
                enabled = !blocked && !checking,
                canErase = pin.isNotEmpty(),
                keySize = keySize,
                onBiometric = onBiometric,
            )
        }
    }
}
