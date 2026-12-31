package pw.komet.app.frontend.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import pw.komet.app.backend.SessionState
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.core.config.Country
import pw.komet.app.core.storage.Settings
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.ui.theme.UnboundedFontFamily

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoginScreen(
    country: Country,
    phoneDigits: String,
    requesting: Boolean,
    languageCode: String,
    onPhoneChange: (String) -> Unit,
    onPickCountry: () -> Unit,
    onPickLocale: (String) -> Unit,
    onCodeRequested: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val notPorted = stringResource(R.string.feature_not_ported)
    val notPortedNamed = stringResource(R.string.feature_not_ported_named)
    val cs = MaterialTheme.colorScheme

    val isTosRead by Settings.isTosRead(context).collectAsState(initial = false)

    val isPhoneValid = country.acceptsLength(phoneDigits.length)
    val sessionState by Api.state.collectAsState()
    val isOnline = sessionState == SessionState.ONLINE

    var phoneError by remember { mutableStateOf<String?>(null) }
    var errorEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(errorEpoch) {
        if (phoneError != null) {
            kotlinx.coroutines.delay(4000)
            phoneError = null
        }
    }
    fun showPhoneError(message: String) {
        phoneError = message
        errorEpoch++
    }

    var logoTapCount by remember { mutableIntStateOf(0) }
    var logoTapEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(logoTapEpoch) {
        if (logoTapCount > 0) {
            kotlinx.coroutines.delay(600)
            logoTapCount = 0
        }
    }

    var showTos by rememberSaveable { mutableStateOf(false) }
    var showLanguageSheet by rememberSaveable { mutableStateOf(false) }
    var showSecuritySheet by rememberSaveable { mutableStateOf(false) }
    var showServerSheet by rememberSaveable { mutableStateOf(false) }
    var showProxySheet by rememberSaveable { mutableStateOf(false) }
    var showOtherMethodsSheet by rememberSaveable { mutableStateOf(false) }
    var showConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    val swipeUpConnection = remember(imeInsets, density) {
        object : NestedScrollConnection {
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (imeInsets.getBottom(density) <= 0 && available.y < -500f) showTos = true
                return Velocity.Zero
            }
        }
    }

    val phoneBringIntoView = remember { BringIntoViewRequester() }
    var phoneFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { imeInsets.getBottom(density) }
            .distinctUntilChanged()
            .collectLatest { bottom ->
                if (bottom > 0 && phoneFocused) {
                    kotlinx.coroutines.delay(80)
                    phoneBringIntoView.bringIntoView()
                }
            }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))
            .nestedScroll(swipeUpConnection),
    ) {
        val minHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minHeight)
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(44.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier)
                Row {
                    IconButton(onClick = { showSecuritySheet = true }, enabled = !requesting) {
                        Icon(
                            Icons.Outlined.AdminPanelSettings,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { showLanguageSheet = true }) {
                        Icon(
                            Icons.Outlined.Language,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(74.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.komet),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(cs.onSurface),
                    modifier = Modifier
                        .height(80.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            logoTapCount++
                            logoTapEpoch++
                            if (logoTapCount >= 7) {
                                logoTapCount = 0
                                showNotification(notPorted)
                            }
                        },
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.login_title),
                    color = cs.onSurface,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.W500,
                    fontFamily = UnboundedFontFamily,
                    textAlign = TextAlign.Center,
                    lineHeight = 40.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.login_subtitle),
                    color = cs.onSurfaceVariant,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W400,
                    lineHeight = 22.4.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(48.dp))
            LoginInputField(
                label = stringResource(R.string.login_country),
                modifier = Modifier.clickable(
                    enabled = !requesting,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onPickCountry,
                ),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = country.displayName(languageCode),
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W400,
                    )
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(40.dp))
            LoginInputField(
                label = stringResource(R.string.login_phone_number),
                modifier = Modifier.bringIntoViewRequester(phoneBringIntoView),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = country.phoneCode,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W400,
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(cs.outlineVariant),
                    )
                    Spacer(Modifier.width(12.dp))
                    BasicTextField(
                        value = phoneDigits,
                        readOnly = requesting,
                        onValueChange = { raw ->
                            onPhoneChange(raw.filter { it.isDigit() }.take(country.phoneDigits))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { phoneFocused = it.isFocused },
                        textStyle = TextStyle(
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W400,
                        ),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        visualTransformation = PhoneVisualTransformation(country),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (phoneDigits.isEmpty()) {
                                    Text(
                                        text = country.phoneMaskHint,
                                        color = cs.outline,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.W400,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.animateContentSize(tween(250, easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)))) {
                phoneError?.let {
                    Text(
                        text = it,
                        color = cs.error,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W400,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { showOtherMethodsSheet = true }) {
                Text(
                    text = stringResource(R.string.login_other_sign_in_methods),
                    color = cs.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W400,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                val termsText = buildAnnotatedString {
                    withStyle(SpanStyle(color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.W400)) {
                        append(stringResource(R.string.login_terms_intro))
                    }
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "tos",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = cs.primary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.W400,
                                ),
                            ),
                        ) { showTos = true },
                    ) {
                        append(stringResource(R.string.login_terms_link))
                    }
                }
                Text(
                    text = termsText,
                    lineHeight = 19.6.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 24.dp),
                )
                FloatingActionButton(
                    onClick = {
                        if (requesting || !isPhoneValid) return@FloatingActionButton
                        if (!isOnline) {
                            showNotification(context.getString(R.string.login_connecting))
                            return@FloatingActionButton
                        }
                        if (!isTosRead) {
                            showNotification(context.getString(R.string.login_read_terms_notification))
                            return@FloatingActionButton
                        }
                        showConfirmDialog = true
                    },
                    containerColor = if (isPhoneValid) cs.primaryContainer else cs.surfaceContainerHighest,
                    contentColor = if (isPhoneValid) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.padding(bottom = 16.dp),
                ) {
                    AuthActionIcon(requesting)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showConfirmDialog && !requesting) {
        PhoneConfirmationDialog(
            phone = "${country.phoneCode} ${country.formatPhone(phoneDigits)}",
            onEdit = { showConfirmDialog = false },
            onDone = {
                if (showConfirmDialog && !requesting) {
                    showConfirmDialog = false
                    onCodeRequested("${country.phoneCode} ${country.formatPhone(phoneDigits)}")
                }
            },
            onDismiss = { showConfirmDialog = false },
        )
    }

    if (showTos) {
        TosSheet(
            languageCode = languageCode,
            isTosRead = isTosRead,
            onMarkRead = { scope.launch { Settings.markTosRead(context) } },
            onDismiss = { showTos = false },
        )
    }

    if (showLanguageSheet) {
        LanguageSheet(
            onSelect = { tag ->
                showLanguageSheet = false
                onPickLocale(tag)
            },
            onDismiss = { showLanguageSheet = false },
        )
    }

    if (showSecuritySheet) {
        SecuritySheet(
            onServer = {
                showSecuritySheet = false
                showServerSheet = true
            },
            onProxy = {
                showSecuritySheet = false
                showProxySheet = true
            },
            onAction = { name ->
                showSecuritySheet = false
                showNotification(notPortedNamed.format(name))
            },
            onDismiss = { showSecuritySheet = false },
        )
    }

    if (showServerSheet) {
        ServerSettingsSheet(onDismiss = { showServerSheet = false })
    }

    if (showProxySheet) {
        ProxySettingsSheet(onDismiss = { showProxySheet = false })
    }

    if (showOtherMethodsSheet) {
        OtherMethodsSheet(
            onAction = { name ->
                showOtherMethodsSheet = false
                if (name != null) showNotification(notPortedNamed.format(name))
            },
            onDismiss = { showOtherMethodsSheet = false },
        )
    }
}

@Composable
private fun LoginInputField(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .border(1.5.dp, cs.primary, RoundedCornerShape(50))
                .padding(horizontal = 16.dp),
        ) {
            content()
        }
        Box(
            modifier = Modifier
                .offset(x = 20.dp, y = (-10).dp)
                .background(cs.surface)
                .padding(horizontal = 8.dp),
        ) {
            Text(
                text = label,
                color = cs.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.W400,
            )
        }
    }
}

@Composable
internal fun AuthActionIcon(busy: Boolean) {
    if (busy) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
    } else {
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null)
    }
}

@Composable
private fun PhoneConfirmationDialog(
    phone: String,
    onEdit: () -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .background(cs.surfaceContainerHigh, RoundedCornerShape(10.dp))
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 24.dp)) {
                Text(
                    text = stringResource(R.string.login_confirm_phone_title),
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W500,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = phone,
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.W500,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onEdit) {
                    Text(
                        text = stringResource(R.string.login_edit),
                        color = cs.primary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W500,
                    )
                }
                TextButton(onClick = onDone) {
                    Text(
                        text = stringResource(R.string.login_done),
                        color = cs.primary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W600,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TosSheet(
    languageCode: String,
    isTosRead: Boolean,
    onMarkRead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val body = remember(languageCode) {
        val file = if (languageCode == "ru") "tos_ru.txt" else "tos_en.txt"
        context.assets.open(file).bufferedReader().use { it.readText() }
    }
    val scrollState = rememberScrollState()
    var progress by remember { mutableStateOf(if (isTosRead) 1f else 0f) }
    var read by remember { mutableStateOf(isTosRead) }

    LaunchedEffect(scrollState.value, scrollState.maxValue) {
        if (read) return@LaunchedEffect
        if (scrollState.maxValue > 0) {
            val p = (scrollState.value.toFloat() / scrollState.maxValue).coerceIn(0f, 1f)
            if (p >= 0.99f) {
                read = true
                progress = 1f
                onMarkRead()
            } else {
                progress = p
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight(0.7f)
                .padding(24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.login_terms_of_use),
                    color = cs.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W500,
                    fontFamily = UnboundedFontFamily,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = null, tint = cs.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState),
            ) {
                Text(
                    text = body,
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W400,
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(32.dp))
            }
            Spacer(Modifier.height(16.dp))
            val done = progress >= 1f
            val trackPadding by animateDpAsState(if (done) 56.dp else 0.dp, tween(300), label = "trackPadding")
            val checkAlpha by animateFloatAsState(if (done) 1f else 0f, tween(300), label = "checkAlpha")
            val checkOffset by animateDpAsState(if (done) 0.dp else 20.dp, tween(300), label = "checkOffset")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = trackPadding)
                        .height(4.dp)
                        .background(cs.surfaceContainerHighest, RoundedCornerShape(2.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(cs.primary, RoundedCornerShape(2.dp)),
                    )
                }
                if (checkAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .offset(x = checkOffset)
                            .alpha(checkAlpha)
                            .size(40.dp)
                            .background(cs.primaryContainer, CircleShape)
                            .clickable(enabled = done, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSheet(onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(Modifier.padding(vertical = 24.dp, horizontal = 16.dp)) {
            Text(
                text = stringResource(R.string.login_language),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
            )
            SheetListItem(icon = null, text = stringResource(R.string.language_name_ru)) { onSelect("ru") }
            SheetListItem(icon = null, text = stringResource(R.string.language_name_en)) { onSelect("en") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecuritySheet(
    onServer: () -> Unit,
    onProxy: () -> Unit,
    onAction: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(Modifier.padding(vertical = 24.dp, horizontal = 16.dp)) {
            val spoof = stringResource(R.string.login_spoof_redacted)
            val proxy = stringResource(R.string.login_proxy)
            val server = stringResource(R.string.login_change_server)
            SheetListItem(Icons.Outlined.Security, spoof) { onAction(spoof) }
            SheetListItem(Icons.Outlined.VpnLock, proxy, onClick = onProxy)
            SheetListItem(Icons.Outlined.Dns, server, onClick = onServer)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OtherMethodsSheet(onAction: (String?) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(Modifier.padding(vertical = 24.dp, horizontal = 16.dp)) {
            val token = stringResource(R.string.login_sign_in_with_token)
            val qr = stringResource(R.string.login_sign_in_with_qr)
            SheetListItem(Icons.Outlined.QrCode2, qr) { onAction(qr) }
            SheetListItem(Icons.Outlined.Key, token) { onAction(token) }
        }
    }
}

@Composable
private fun SheetListItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    text: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = cs.onSurface)
            Spacer(Modifier.width(16.dp))
        }
        Text(
            text = text,
            color = cs.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.W500,
        )
    }
}
