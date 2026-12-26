package pw.komet.app.frontend.contacts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import pw.komet.app.backend.Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.Countries
import pw.komet.app.core.config.Country
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.auth.PhoneVisualTransformation
import pw.komet.app.frontend.auth.SelectCountryScreen
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import androidx.core.os.ConfigurationCompat

private const val NAME_LIMIT = 60

/**
 * "New contact", the original's `add_contact_sheet.dart`: a centred card with the number and
 * the name, one CONTACT_ADD_BY_PHONE (41), and a "not found" face for a number nobody uses.
 * The number always starts as Russian (owner's choice) — not the server's guess of where the
 * device is, which put an Estonian code first on a phone in Russia.
 */
@Composable
fun AddContactCard(onDismiss: () -> Unit, onAdded: (ContactRepository.AddResult.Added) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val languageCode = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.language.orEmpty()
    val server by Api.server.collectAsState()
    LaunchedEffect(Unit) {
        if (Api.server.value == null) Api.probe(context)
    }
    val countries = remember(server) { Countries.registration(context, server?.regCountryCodes, server?.location) }
    var country by remember {
        mutableStateOf(countries.firstOrNull { it.code == "RU" } ?: Countries.default(context))
    }
    var digits by remember { mutableStateOf("") }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.add_contact_error)
    val valid = country.acceptsLength(digits.length) && firstName.isNotBlank()

    ContactSheet(onDismiss) {
        AnimatedContent(
            targetState = notFound,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using SizeTransform(clip = false) },
            label = "addContact",
        ) { missing ->
            if (missing != null) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.add_contact_not_found, missing),
                        color = cs.onSurface,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.W700,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.add_contact_not_found_subtitle), color = cs.onSurfaceVariant, fontSize = 14.sp)
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { notFound = null }) {
                        Text(stringResource(R.string.add_contact_search_other))
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.add_contact_title),
                        color = cs.onSurface,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.W700,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { picking = true }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(flagOf(country.code), fontSize = 18.sp)
                            Spacer(Modifier.width(6.dp))
                            Text(country.phoneCode, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W500)
                            SymbolIcon(Symbols.keyboard_arrow_down, color = cs.onSurfaceVariant, size = 20.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        CardField(
                            value = digits,
                            hint = country.phoneMaskHint,
                            onValue = { value -> digits = value.filter(Char::isDigit).take(country.phoneDigits) },
                            keyboard = KeyboardType.Phone,
                            transformation = PhoneVisualTransformation(country),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CardDivider()
                    NameField(firstName, stringResource(R.string.add_contact_first_name)) { firstName = it }
                    CardDivider()
                    NameField(lastName, stringResource(R.string.add_contact_last_name)) { lastName = it }
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        onClick = {
                            saving = true
                            val phone = "+" + (country.phoneCode + digits).filter(Char::isDigit)
                            scope.launch {
                                val result = account.contacts.addByPhone(phone, firstName, lastName)
                                saving = false
                                when (result) {
                                    is ContactRepository.AddResult.Added -> onAdded(result)
                                    ContactRepository.AddResult.NotFound -> notFound = country.phoneCode + " " + country.formatPhone(digits).trim()
                                    ContactRepository.AddResult.Failed -> showNotification(failed)
                                }
                            }
                        },
                        enabled = valid && !saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (saving) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.add_contact_save), fontSize = 16.sp, fontWeight = FontWeight.W600)
                        }
                    }
                }
            }
        }
    }
    if (picking) {
        CountrySheet(
            countries = countries,
            selected = country,
            languageCode = languageCode,
            onSelect = { picked ->
                if (picked != country) digits = ""
                country = picked
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

/**
 * The original's `edit_contact_sheet.dart`: the names this account keeps for a contact, and
 * removing it. Deviation: the local-only contact photo is not ported.
 */
@Composable
fun EditContactCard(
    contactId: Long,
    name: String,
    onDismiss: () -> Unit,
    onRemoved: () -> Unit,
    firstName: String? = null,
    lastName: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    /**
     * The halves the server keeps, when known: cut at the first space, "Anna Maria" became first
     * name "Anna" and last name "Maria", and a save wrote that back.
     */
    val initialFirst = remember(name, firstName) { firstName ?: name.substringBefore(' ').trim() }
    val initialLast = remember(name, firstName, lastName) {
        if (firstName != null) lastName.orEmpty() else name.substringAfter(' ', "").trim()
    }
    var first by remember { mutableStateOf(initialFirst) }
    var last by remember { mutableStateOf(initialLast) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val saveFailed = stringResource(R.string.edit_contact_error)
    val deleteFailed = stringResource(R.string.contact_delete_failed)
    val deleted = stringResource(R.string.contact_deleted)
    val changed = first.trim() != initialFirst || last.trim() != initialLast

    CardDialog(onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            NameField(first, stringResource(R.string.edit_contact_first_name), clearable = true) { first = it }
            CardDivider()
            NameField(last, stringResource(R.string.edit_contact_last_name), clearable = true) { last = it }
            Spacer(Modifier.height(12.dp))
            TextButton(
                onClick = {
                    saving = true
                    scope.launch {
                        val ok = account.contacts.rename(contactId, first.ifBlank { initialFirst }, last)
                        saving = false
                        if (ok) onDismiss() else showNotification(saveFailed)
                    }
                },
                enabled = changed && !saving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.edit_contact_save), fontSize = 16.sp, fontWeight = FontWeight.W600)
            }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.edit_contact_delete), color = cs.error, fontSize = 16.sp, fontWeight = FontWeight.W600)
            }
        }
    }
    if (confirmDelete) {
        DeleteContactConfirm(
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    if (account.contacts.remove(contactId)) {
                        showNotification(deleted)
                        onRemoved()
                    } else {
                        showNotification(deleteFailed)
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
fun DeleteContactConfirm(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmCard(
        title = stringResource(R.string.edit_contact_delete_confirm_title),
        message = stringResource(R.string.edit_contact_delete_confirm_body),
        confirmLabel = stringResource(R.string.edit_contact_delete),
        cancelLabel = stringResource(R.string.edit_contact_delete_cancel),
        destructive = true,
        onConfirm = { onConfirm() },
        onDismiss = onDismiss,
    )
}

/**
 * "New contact" sits on a sheet at the bottom, by the owner's choice — the original's is the
 * centred card the edit form below still uses. The keyboard pushes it up with the fields.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ContactSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 16.dp),
            content = content,
        )
    }
}

/** The country list on a sheet of its own over the contact sheet, bottom-anchored as well. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CountrySheet(
    countries: List<Country>,
    selected: Country,
    languageCode: String,
    onSelect: (Country) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        SelectCountryScreen(
            countries = countries,
            selectedCountry = selected,
            languageCode = languageCode,
            onSelect = onSelect,
            onClose = onDismiss,
            inSheet = true,
        )
    }
}

/** `showBlurredCard`: centred, 380 dp at most, 22 dp corners, growing in from 94 %. */
@Composable
private fun CardDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val scale = 0.94f + 0.06f * appear.value
                    scaleX = scale
                    scaleY = scale
                    alpha = appear.value
                }
                .clip(RoundedCornerShape(22.dp))
                .background(cs.surfaceContainerHigh)
                .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 12.dp),
            content = content,
        )
    }
}

@Composable
private fun NameField(value: String, hint: String, clearable: Boolean = false, onValue: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardField(
            value = value,
            hint = hint,
            onValue = { onValue(it.take(NAME_LIMIT)) },
            modifier = Modifier.weight(1f),
        )
        if (clearable && value.isNotEmpty()) {
            IconButton(onClick = { onValue("") }) { SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 18.dp) }
        } else if (!clearable) {
            Text("${value.length}/$NAME_LIMIT", color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CardField(
    value: String,
    hint: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    transformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.padding(vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, color = cs.outline, fontSize = 16.sp)
        BasicTextField(
            value = value,
            onValueChange = onValue,
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            visualTransformation = transformation,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CardDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

private fun flagOf(code: String): String =
    if (code.length != 2) "" else code.uppercase().map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("")
