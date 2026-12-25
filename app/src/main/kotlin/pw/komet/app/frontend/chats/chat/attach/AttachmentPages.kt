package pw.komet.app.frontend.chats.chat.attach

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import androidx.compose.ui.res.stringResource

/**
 * The shape every non-gallery tab takes: a circled icon, two lines and one button.
 *
 * A tab whose action this port does not have yet passes [onTap] as null, and the button is
 * simply disabled — which is exactly what the original draws when its host supplies no
 * callback, so an unfinished tab needs no invented copy.
 */
@Composable
fun AttachActionPage(
    icon: Int,
    title: String,
    subtitle: String,
    buttonLabel: String,
    bottomReserve: Dp,
    onTap: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = bottomReserve),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Box(
                modifier = Modifier.size(72.dp).background(cs.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(icon, color = cs.onPrimaryContainer, size = 34.dp)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                color = cs.onSurface,
                fontSize = 17.sp,
                lineHeight = 20.4.sp,
                fontWeight = FontWeight.W600,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 15.6.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { onTap?.invoke() }, enabled = onTap != null) {
                Text(buttonLabel)
            }
        }
    }
}

/** What the original shows for a tab it has no page for. */
@Composable
fun AttachPlaceholderPage(bottomReserve: Dp) {
    val cs = MaterialTheme.colorScheme
    CenteredMessage(bottomReserve) {
        SymbolIcon(Symbols.construction, color = cs.onSurfaceVariant, size = 48.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.attach_sheet_section_in_progress),
            color = cs.onSurfaceVariant,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun GalleryDeniedPage(bottomReserve: Dp, onAllow: () -> Unit, onSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    CenteredMessage(bottomReserve) {
        SymbolIcon(Symbols.no_photography, color = cs.onSurfaceVariant, size = 48.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.attach_sheet_no_gallery_access_title),
            color = cs.onSurface,
            fontSize = 16.sp,
            lineHeight = 19.2.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.attach_sheet_no_gallery_access_subtitle),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 15.6.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = onAllow) {
                Text(stringResource(R.string.attach_sheet_allow))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onSettings) {
                Text(stringResource(R.string.attach_sheet_settings))
            }
        }
    }
}

@Composable
fun GalleryEmptyPage(bottomReserve: Dp) {
    val cs = MaterialTheme.colorScheme
    CenteredMessage(bottomReserve) {
        Text(
            text = stringResource(R.string.attach_sheet_no_images_found),
            color = cs.onSurfaceVariant,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CenteredMessage(bottomReserve: Dp, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = bottomReserve),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            content()
        }
    }
}
