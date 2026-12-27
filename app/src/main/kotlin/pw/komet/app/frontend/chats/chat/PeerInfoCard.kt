package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import java.util.Calendar
import java.util.Locale
import pw.komet.app.R
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.core.config.Countries

/**
 * Who a stranger is: the country of their number and the month they joined, both from their
 * contact card. Telegram's `UserInfoCell`, shown at the start of a dialog with someone not in
 * the address book (deviation: the original shows nothing; MAX shows the same two facts on
 * an incoming call only).
 */
@Immutable
data class PeerCard(val country: String?, val registeredAt: Long?, val commonGroups: Int = 0) {
    companion object {
        fun of(contact: ContactPayload, commonGroups: Int = 0): PeerCard? {
            val country = contact.country?.trim()?.uppercase()?.takeIf { it.length == 2 && it.all(Char::isLetter) }
            val registered = contact.registrationTime.longValue()?.takeIf { it > 0 }?.let(::millis)
            if (country == null && registered == null && commonGroups == 0) return null
            return PeerCard(country, registered, commonGroups)
        }

        /** A time in seconds is taken as such: no account was created before 1973. */
        private fun millis(value: Long): Long = if (value < 100_000_000_000L) value * 1000 else value

        fun flagOf(code: String): String = buildString {
            code.uppercase().forEach { appendCodePoint(0x1F1E6 + (it - 'A')) }
        }
    }
}

@Composable
internal fun PeerInfoCard(name: String, card: PeerCard, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val language = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.language ?: "en"
    val months = stringArrayResource(R.array.months_full)
    val rows = buildList {
        card.country?.let { code ->
            val country = Countries.byCode(context, code)?.displayName(language)
                ?: Locale("", code).getDisplayCountry(Locale(language)).ifEmpty { code }
            add(stringResource(R.string.peer_card_phone) to "${PeerCard.flagOf(code)} $country")
        }
        card.registeredAt?.let { time ->
            val calendar = Calendar.getInstance().apply { timeInMillis = time }
            add(stringResource(R.string.contact_profile_info_registration) to "${months[calendar.get(Calendar.MONTH)]} ${calendar.get(Calendar.YEAR)}")
        }
        if (card.commonGroups > 0) {
            add(stringResource(R.string.peer_common_groups) to pluralStringResource(
                R.plurals.peer_common_group_count, card.commonGroups, card.commonGroups,
            ))
        }
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = name,
                color = cs.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.peer_card_not_contact),
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 3.dp, bottom = 11.dp),
                textAlign = TextAlign.Center,
            )
            Row {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    rows.forEach { (key, _) ->
                        Text(text = key, color = cs.onSurfaceVariant, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
                    }
                }
                Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    rows.forEach { (_, value) ->
                        Text(
                            text = value,
                            color = cs.onSurface,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
