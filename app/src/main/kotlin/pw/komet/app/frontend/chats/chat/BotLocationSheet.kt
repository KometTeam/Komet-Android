package pw.komet.app.frontend.chats.chat

import android.location.Location
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.ui.theme.UnboundedFontFamily
import java.util.Locale
import kotlin.math.roundToInt

/**
 * A bot's REQUEST_GEO_LOCATION button: the place is shown before it goes, and goes only on Send.
 * Deviation, the owner's: MAX opens a place picker on a map; Komet has no map, so this is the
 * current position, which [onRefresh] takes again. [location] is null while a fix is coming.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotLocationSheet(location: Location?, onSend: (Location) -> Unit, onRefresh: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.attach_sheet_share_location_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
                if (location == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.padding(start = 12.dp))
                        Text(stringResource(R.string.bot_location_locating), color = cs.onSurfaceVariant, fontSize = 14.sp)
                    }
                } else {
                    Column {
                        Text(
                            String.format(Locale.ROOT, "%.6f, %.6f", location.latitude, location.longitude),
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W500,
                        )
                        if (location.hasAccuracy()) {
                            Text(
                                stringResource(R.string.bot_location_accuracy, location.accuracy.roundToInt()),
                                color = cs.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { location?.let(onSend) },
                enabled = location != null,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.attach_sheet_send_location_button), fontSize = 15.sp) }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_info_action_cancel), color = cs.onSurfaceVariant) }
                TextButton(onClick = onRefresh, enabled = location != null) {
                    Text(stringResource(R.string.bot_location_refresh), color = cs.onSurfaceVariant)
                }
            }
        }
    }
}
