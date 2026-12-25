package pw.komet.app.frontend.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun CodeConfirmationScreen(
    phoneNumber: String,
    onBack: () -> Unit,
    onSubmitCode: suspend (String) -> String?,
    onResend: suspend () -> String?,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var code by rememberSaveable { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorEpoch by remember { mutableIntStateOf(0) }
    var shakeEpoch by remember { mutableIntStateOf(0) }
    var timerEpoch by remember { mutableIntStateOf(0) }
    var timerSeconds by remember { mutableIntStateOf(30) }
    var isFocused by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    val recovering = false

    val focusRequester = remember { FocusRequester() }
    val shakeOffset = remember { Animatable(0f) }
    val hasError = errorMessage != null

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        delay(350)
        focusRequester.requestFocus()
    }

    LaunchedEffect(timerEpoch) {
        timerSeconds = 30
        while (timerSeconds > 0) {
            delay(1000)
            timerSeconds--
        }
    }

    LaunchedEffect(errorEpoch) {
        if (errorMessage != null) {
            delay(3000)
            if (errorMessage != null) {
                errorMessage = null
                code = ""
            }
        }
    }

    LaunchedEffect(shakeEpoch) {
        if (shakeEpoch > 0) {
            shakeOffset.snapTo(0f)
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 500
                    -8f at 50
                    8f at 150
                    -8f at 250
                    8f at 350
                    -4f at 450
                    0f at 500
                },
            )
        }
    }

    fun showError(message: String) {
        errorMessage = message
        errorEpoch++
        shakeEpoch++
    }

    fun verifyCode() {
        if (code.length != 6 || verifying || recovering) return
        verifying = true
        scope.launch {
            val error = onSubmitCode(code)
            verifying = false
            if (error != null) showError(error)
        }
    }

    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = phoneNumber,
                color = cs.onSurface,
                fontSize = 22.sp,
                fontWeight = FontWeight.W500,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.code_confirmation_sms_sent),
                color = cs.outline,
                fontSize = 15.sp,
                fontWeight = FontWeight.W400,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier.graphicsLayer {
                    translationX = shakeOffset.value * density
                },
            ) {
                Row {
                    repeat(6) { index ->
                        val cellFocused = code.length == index && isFocused
                        val hasValue = code.length > index
                        val char = if (hasValue) code[index].toString() else ""

                        val borderColor by animateColorAsState(
                            targetValue = when {
                                hasError && hasValue -> cs.error
                                cellFocused -> cs.primary
                                hasValue -> cs.outlineVariant
                                else -> Color.Transparent
                            },
                            animationSpec = tween(200),
                            label = "borderColor",
                        )
                        val cellColor by animateColorAsState(
                            targetValue = if (hasError && hasValue) {
                                cs.error.copy(alpha = 0.1f)
                            } else {
                                cs.surfaceContainerHigh
                            },
                            animationSpec = tween(200),
                            label = "cellColor",
                        )

                        Box(
                            modifier = Modifier
                                .padding(end = if (index == 5) 0.dp else 10.dp)
                                .size(width = 44.dp, height = 54.dp)
                                .background(cellColor, RoundedCornerShape(8.dp))
                                .border(1.5.dp, borderColor, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = char,
                                transitionSpec = {
                                    (scaleIn(tween(100)) + fadeIn(tween(100)))
                                        .togetherWith(scaleOut(tween(100)) + fadeOut(tween(100)))
                                },
                                label = "char",
                            ) { value ->
                                Text(
                                    text = value,
                                    color = if (hasError && hasValue) cs.error else cs.onSurface,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.W600,
                                )
                            }
                        }
                    }
                }
                BasicTextField(
                    value = code,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(6)
                        if (hasError) errorMessage = null
                        code = digits
                        if (digits.length == 6) verifyCode()
                    },
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0f)
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
                    textStyle = TextStyle(color = Color.Transparent),
                    cursorBrush = SolidColor(Color.Transparent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.animateContentSize(
                    tween(250, easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)),
                ),
            ) {
                errorMessage?.let {
                    Text(
                        text = it,
                        color = cs.error,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.W500,
                        lineHeight = 18.9.sp,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            val resendColor by animateColorAsState(
                targetValue = if (timerSeconds > 0) cs.outline else cs.tertiary,
                animationSpec = tween(200),
                label = "resendColor",
            )
            Text(
                text = if (timerSeconds > 0) {
                    stringResource(R.string.code_resend_in_seconds, timerSeconds)
                } else {
                    stringResource(R.string.code_resend_sms)
                },
                color = resendColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.W400,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    if (timerSeconds == 0 && !verifying) {
                        timerEpoch++
                        scope.launch {
                            val error = onResend()
                            if (error != null) showError(error)
                        }
                    }
                },
            )
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer {
                    val lift = imeInsets.getBottom(this) - navBarInsets.getBottom(this)
                    translationY = -lift.coerceAtLeast(0).toFloat()
                },
            ) {
                Text(
                    text = stringResource(R.string.code_confirmation_2fa_warning),
                    color = cs.error.copy(alpha = 0.5f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W400,
                    lineHeight = 17.55.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(16.dp))
                FloatingActionButton(
                    onClick = { if (code.length == 6) verifyCode() },
                    containerColor = if (code.length == 6) cs.primaryContainer else cs.surfaceContainerHighest,
                    contentColor = if (code.length == 6) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    shape = RoundedCornerShape(50),
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
