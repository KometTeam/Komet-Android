package pw.komet.app.frontend.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.core.config.Country
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun SelectCountryScreen(
    countries: List<Country>,
    selectedCountry: Country,
    languageCode: String,
    onSelect: (Country) -> Unit,
    onClose: () -> Unit,
    inSheet: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    var isSearching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    BackHandler(enabled = !inSheet, onBack = onClose)

    val filtered = remember(query, countries) {
        if (query.isEmpty()) countries
        else {
            val q = query.lowercase()
            countries.filter {
                it.ru.lowercase().contains(q) ||
                    it.en.lowercase().contains(q) ||
                    it.phoneCode.contains(q)
            }
        }
    }

    Column(
        modifier = if (inSheet) {
            Modifier.fillMaxWidth().fillMaxHeight(0.85f)
        } else {
            Modifier
                .fillMaxSize()
                .background(cs.surface)
                .safeDrawingPadding()
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = cs.onSurface)
            }
            if (isSearching) {
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 56.dp, end = 56.dp)
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    textStyle = TextStyle(
                        color = cs.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.W400,
                    ),
                    cursorBrush = SolidColor(cs.primary),
                    singleLine = true,
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.select_country_search_hint),
                                    color = cs.onSurfaceVariant,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.W400,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            } else {
                Text(
                    text = stringResource(R.string.select_country_title),
                    color = cs.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W500,
                    fontFamily = UnboundedFontFamily,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            IconButton(
                onClick = {
                    isSearching = !isSearching
                    if (!isSearching) query = ""
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Icon(
                    if (isSearching) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = null,
                    tint = cs.onSurface,
                )
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered, key = { it.code }) { country ->
                val isSelected = country.code == selectedCountry.code
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(country) }
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(56.dp)) {
                        Text(
                            text = country.phoneCode,
                            color = cs.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.W400,
                        )
                    }
                    Text(
                        text = country.displayName(languageCode),
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        fontWeight = if (isSelected) FontWeight.W600 else FontWeight.W400,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Spacer(Modifier.width(16.dp))
                        Icon(Icons.Outlined.Check, contentDescription = null, tint = cs.primary)
                    }
                }
            }
        }
    }
}
