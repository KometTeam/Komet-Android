package pw.komet.app.frontend.chats.chat

import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.frontend.widgets.ContentLottie
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import pw.komet.app.frontend.widgets.unclippedBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.Poll
import pw.komet.app.data.chats.PollAnswer
import pw.komet.app.data.chats.PollVoterQuery
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.openExternalUrl
import kotlin.math.roundToInt

/**
 * The STICKER, as the original's `sticker_bubble.dart`: a 150dp picture with no bubble behind
 * it and the time on a chip in its corner — the chip is the one media wears here. A sticker
 * that names a Lottie plays it on a loop over the still, which stays until the animation is in.
 * A tap opens its pack; a long press is the message's.
 */
@Composable
internal fun StickerContent(
    sticker: StickerAttach,
    message: ChatMessage,
    isMe: Boolean,
    otherReadTime: Long,
    onTap: () -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val origin = remember { LayoutRef(Offset.Zero) }
    Box(
        Modifier
            .size(StickerSize)
            .onGloballyPositioned { origin.value = it.unclippedBounds().topLeft }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { currentOnTap() }, onLongPress = { currentOnLongPress(origin.value + it) })
            },
    ) {
        val lottieUrl = sticker.lottieUrl
        val composition = lottieUrl?.let { rememberLottieComposition(LottieCompositionSpec.Url(it)).value }
        if (composition != null) {
            ContentLottie(composition = composition, modifier = Modifier.size(StickerSize), cacheKey = lottieUrl)
        } else if (sticker.url != null) {
            AsyncImage(
                model = sticker.url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(StickerSize),
            )
        }
        MediaMetaChip(
            message = message,
            isMe = isMe,
            otherReadTime = otherReadTime,
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
        )
    }
}

/**
 * The original's `_buildJumboAnimojiContent`: one to four animoji at 96, 76, 64 or 56 dp, two
 * apart, with the time on the media chip in the corner. A long press is the message's.
 */
@Composable
internal fun JumboAnimojiContent(
    urls: List<String>,
    fallback: String,
    message: ChatMessage,
    isMe: Boolean,
    otherReadTime: Long,
    onLongPress: (Offset) -> Unit,
) {
    val size = when (urls.size) {
        1 -> 96.dp
        2 -> 76.dp
        3 -> 64.dp
        else -> 56.dp
    }
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val origin = remember { LayoutRef(Offset.Zero) }
    Box(
        Modifier
            .onGloballyPositioned { origin.value = it.unclippedBounds().topLeft }
            .pointerInput(Unit) { detectTapGestures(onLongPress = { currentOnLongPress(origin.value + it) }) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            urls.forEach { url -> AnimojiAnimation(url, fallback, Modifier.size(size)) }
        }
        MediaMetaChip(
            message = message,
            isMe = isMe,
            otherReadTime = otherReadTime,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
        )
    }
}

/**
 * The POLL, a port of `poll_bubble.dart` over `poll_view.dart`. The message names the poll
 * only, so the card asks `PollRepository` for it as it appears. Until the account has voted it
 * lists the answers — one tap votes in a single-choice poll, a multiple-choice one collects
 * ticks for its vote button; then the results replace them: over 640 ms the marks slide away
 * and the percentages come in (the first 55%), and the bars fill (from 42% on), both easing
 * out. Results seen again are drawn settled, without the reveal.
 */
@Composable
internal fun PollContent(
    attach: PollAttach,
    message: ChatMessage,
    chatId: Long,
    myId: Long,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    onSenderTap: (Long) -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val repository = LocalAccountSession.current.polls
    val sourceChat = message.forwarded?.chatId ?: chatId
    val sourceMessage = message.forwarded?.messageId ?: message.id
    LaunchedEffect(attach.pollId, sourceChat, sourceMessage) {
        if (attach.draft == null) repository.fetch(sourceChat, sourceMessage, attach.pollId)
    }
    val polls by repository.polls.collectAsStateWithLifecycle()
    val poll = attach.draft ?: polls[attach.pollId]

    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val voteFailed = stringResource(R.string.poll_vote_failed)
    val selected = remember(attach.pollId) { mutableStateListOf<Long>() }
    var voting by remember(attach.pollId) { mutableStateOf(false) }
    var justVoted by remember(attach.pollId) { mutableStateOf(false) }
    val reveal = remember(attach.pollId) { Animatable(0f) }
    val showResults = poll != null && poll.votedBy(myId)

    LaunchedEffect(showResults) {
        if (!showResults) return@LaunchedEffect
        if (justVoted) {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(REVEAL_MILLIS, easing = androidx.compose.animation.core.LinearEasing))
        } else {
            reveal.snapTo(1f)
        }
    }

    fun vote(answers: List<Long>) {
        if (voting || answers.isEmpty()) return
        voting = true
        scope.launch {
            val ok = repository.vote(sourceChat, sourceMessage, attach.pollId, answers)
            voting = false
            if (ok) {
                justVoted = true
                selected.clear()
            } else {
                showNotification(voteFailed)
            }
        }
    }

    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 4.dp),
    ) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier.padding(bottom = 4.dp).clickableNoRipple { onSenderTap(message.senderId) },
            )
        }
        Column(Modifier.widthIn(min = 220.dp, max = 280.dp)) {
            Text(
                text = poll?.title?.ifEmpty { null } ?: attach.title ?: message.text.ifEmpty { null }
                    ?: stringResource(R.string.attach_sheet_poll),
                color = textColor,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.W600,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (poll == null) stringResource(R.string.poll_loading) else pollSubtitle(poll),
                color = dimColor,
                fontSize = 12.sp,
                lineHeight = 14.4.sp,
            )
            Spacer(Modifier.height(10.dp))
            if (poll != null && showResults) {
                poll.answers.forEach { answer ->
                    val query = if (attach.draft == null) poll.voterQuery(sourceChat, sourceMessage, answer.answerId) else null
                    PollResultRow(answer, poll, accent, textColor, dimColor, query, onLongPress) { reveal.value }
                }
            } else if (poll != null) {
                poll.answers.forEach { answer ->
                    val ticked = answer.answerId in selected
                    PollChoiceRow(
                        answer = answer,
                        multiple = poll.isMultiple,
                        ticked = ticked,
                        voting = voting,
                        accent = accent,
                        textColor = textColor,
                        dimColor = dimColor,
                        onLongPress = onLongPress,
                    ) {
                        if (voting || attach.draft != null) return@PollChoiceRow
                        if (poll.isMultiple) {
                            if (ticked) selected.remove(answer.answerId) else selected.add(answer.answerId)
                        } else {
                            vote(listOf(answer.answerId))
                        }
                    }
                }
                if (poll.isMultiple) {
                    PollVoteButton(
                        enabled = selected.isNotEmpty() && !voting && attach.draft == null,
                        voting = voting,
                        accent = accent,
                        dimColor = dimColor,
                        onLongPress = onLongPress,
                    ) { vote(selected.sorted()) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
    }
}

@Composable
private fun pollSubtitle(poll: Poll): String {
    val kind = stringResource(if (poll.isMultiple) R.string.poll_multiple_choice else R.string.poll_single_choice)
    if (poll.total == 0) return kind
    return "$kind · ${pluralStringResource(R.plurals.poll_votes, poll.total, poll.total)}"
}

@Composable
private fun PollChoiceRow(
    answer: PollAnswer,
    multiple: Boolean,
    ticked: Boolean,
    voting: Boolean,
    accent: Color,
    textColor: Color,
    dimColor: Color,
    onLongPress: (Offset) -> Unit,
    onTap: () -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(bottom = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .tapWithBounds(onLongPress = onLongPress, onTap = { onTap() })
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(
            when {
                !multiple -> Symbols.radio_button_unchecked
                ticked -> Symbols.check_box
                else -> Symbols.check_box_outline_blank
            },
            color = if (ticked) accent else dimColor,
            size = 20.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = answer.text,
            color = textColor,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        if (voting && !multiple) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = dimColor, strokeWidth = 1.8.dp)
        }
    }
}

@Composable
private fun PollVoteButton(
    enabled: Boolean,
    voting: Boolean,
    accent: Color,
    dimColor: Color,
    onLongPress: (Offset) -> Unit,
    onTap: () -> Unit,
) {
    Box(
        modifier = Modifier
            .padding(top = 4.dp)
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(dimColor.copy(alpha = 0.12f))
            .tapWithBounds(onLongPress = onLongPress, onTap = { if (enabled) onTap() }),
        contentAlignment = Alignment.Center,
    ) {
        if (voting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
        } else {
            Text(
                text = stringResource(R.string.poll_vote),
                color = if (enabled) accent else accent.copy(alpha = 0.38f),
                fontSize = 14.sp,
                fontWeight = FontWeight.W500,
            )
        }
    }
}

/**
 * One answer's result. [progress] is read in layout and drawing only, so the reveal does not
 * recompose the card on every frame.
 */
@Composable
private fun PollResultRow(
    answer: PollAnswer,
    poll: Poll,
    accent: Color,
    textColor: Color,
    dimColor: Color,
    query: PollVoterQuery?,
    onLongPress: (Offset) -> Unit,
    progress: () -> Float,
) {
    val share = if (poll.total > 0) answer.voteCount.toFloat() / poll.total else 0f
    val value = if (answer.rate > 0) (answer.rate / 100.0).toFloat().coerceIn(0f, 1f) else share
    val percent = (if (answer.rate > 0) answer.rate else share * 100.0).roundToInt()
    val target = if (query != null) {
        var showingVoters by rememberSaveable(query) { mutableStateOf(false) }
        if (showingVoters) PollVotersSheet(query, answer) { showingVoters = false }
        val label = stringResource(R.string.poll_show_voters)
        Modifier.fillMaxWidth()
            .heightIn(min = PollResultTouchHeight)
            .clip(MaterialTheme.shapes.small)
            .tapWithBounds(onLongPress) { showingVoters = true }
            .clearAndSetSemantics {
                contentDescription = "${answer.text}, $percent%"
                role = Role.Button
                onClick(label) {
                    showingVoters = true
                    true
                }
            }
    } else Modifier
    Column(target.padding(bottom = 8.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val lead = (30.dp.toPx() * (1f - morph(progress()))).roundToInt()
                        val placeable = measurable.measure(constraints.copy(minWidth = 0))
                        layout(lead, placeable.height) { placeable.place(0, 0) }
                    }
                    .graphicsLayer { alpha = (1f - morph(progress()) * 1.8f).coerceIn(0f, 1f) },
            ) {
                SymbolIcon(
                    when {
                        poll.isMultiple && answer.mine -> Symbols.check_box
                        poll.isMultiple -> Symbols.check_box_outline_blank
                        answer.mine -> Symbols.radio_button_checked
                        else -> Symbols.radio_button_unchecked
                    },
                    color = if (answer.mine) accent else dimColor,
                    size = 20.dp,
                )
            }
            Text(
                text = answer.text,
                color = textColor,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minWidth = 0))
                        val width = (placeable.width * morph(progress())).roundToInt()
                        layout(width, placeable.height) { placeable.place(width - placeable.width, 0) }
                    }
                    .graphicsLayer { alpha = morph(progress()) },
            ) {
                Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (answer.mine) {
                        SymbolIcon(Symbols.check_circle, color = accent, size = 14.dp, fill = true)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = "$percent%",
                        color = dimColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W600,
                    )
                    if (query != null) SymbolIcon(Symbols.chevron_right, color = dimColor, size = 16.dp)
                }
            }
        }
        val track = dimColor.copy(alpha = 0.2f)
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, (placeable.height * morph(progress())).roundToInt()) {
                        placeable.place(0, 0)
                    }
                }
                .clipToBounds()
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(6.dp)
                .drawBehind {
                    val t = progress()
                    val width = size.width * morph(t)
                    val radius = CornerRadius(4.dp.toPx())
                    val bar = Path().apply { addRoundRect(RoundRect(0f, 0f, width, size.height, radius)) }
                    clipPath(bar) {
                        drawRect(track, size = Size(width, size.height))
                        drawRect(accent, size = Size(width * (value * fill(t)).coerceIn(0f, 1f), size.height))
                    }
                },
        )
    }
}

private val PollResultTouchHeight = 48.dp

private fun morph(t: Float): Float = EaseOutCubic.transform((t / 0.55f).coerceIn(0f, 1f))

private fun fill(t: Float): Float = EaseOutCubic.transform(((t - 0.42f) / 0.58f).coerceIn(0f, 1f))

/**
 * The CONTACT card, a port of `contact_bubble.dart`: avatar, name, whether the person is
 * already a contact, an add button while they are not, and a button to their profile.
 */
@Composable
internal fun ContactCardContent(
    contact: ContactCardAttach,
    message: ChatMessage,
    myId: Long,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    onSenderTap: (Long) -> Unit,
    onOpenProfile: (Long) -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val contacts = observedContacts()
    val repository = LocalAccountSession.current.contacts
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val added = stringResource(R.string.nfc_contact_added)
    val failed = stringResource(R.string.add_contact_error)
    val id = contact.contactId
    val name = contact.displayName ?: stringResource(R.string.contact_bubble_fallback)
    val isContact = id != null && (id == myId || id in contacts.savedContactIds)
    var adding by remember(id) { mutableStateOf(false) }
    val buttonColor = if (isMe) Color.Black.copy(alpha = 0.16f) else cs.onSurface.copy(alpha = 0.08f)

    Column(
        modifier = Modifier
            .width(320.dp)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 3.dp),
    ) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier.padding(bottom = 4.dp).clickableNoRipple { onSenderTap(message.senderId) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ContactAvatar(name = name, size = 48.dp, avatarUrl = contact.photoUrl)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = textColor,
                    fontSize = 15.sp,
                    lineHeight = 17.25.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        if (isContact) R.string.contact_bubble_already_added else R.string.contact_bubble_new,
                    ),
                    color = dimColor,
                    fontSize = 12.sp,
                    lineHeight = 13.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (id != null && !isContact) {
                Spacer(Modifier.width(6.dp))
                ContactActionButton(
                    icon = Symbols.person_add,
                    color = buttonColor,
                    foreground = textColor,
                    loading = adding,
                    onLongPress = onLongPress,
                ) {
                    if (adding) return@ContactActionButton
                    adding = true
                    scope.launch {
                        val ok = repository.add(id, contact.nameForAdd, contact.phone.orEmpty().filter(Char::isDigit))
                        adding = false
                        showNotification(if (ok) added else failed)
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            ContactActionButton(
                icon = Symbols.chat_bubble,
                color = buttonColor,
                foreground = if (id == null) textColor.copy(alpha = 0.38f) else textColor,
                loading = false,
                onLongPress = onLongPress,
            ) { if (id != null) onOpenProfile(id) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
    }
}

@Composable
private fun ContactActionButton(
    icon: Int,
    color: Color,
    foreground: Color,
    loading: Boolean,
    onLongPress: (Offset) -> Unit,
    onTap: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(color)
            .tapWithBounds(onLongPress = onLongPress, onTap = { onTap() }),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(17.dp), color = foreground, strokeWidth = 2.dp)
        } else {
            SymbolIcon(icon, color = foreground, size = 20.dp, fill = true)
        }
    }
}

/**
 * The LOCATION, a port of `location_bubble.dart`: a 240dp tile with the pin, the place's name
 * and its address — or the coordinates, or an invitation to open the map — which opens the
 * point in a map app.
 */
@Composable
internal fun LocationContent(
    location: LocationAttach,
    message: ChatMessage,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    onSenderTap: (Long) -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val noMap = stringResource(R.string.location_no_map_app)
    val lat = location.latitude
    val lon = location.longitude
    val coords = if (lat != null && lon != null) "%.6f, %.6f".format(java.util.Locale.US, lat, lon) else null

    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .padding(start = 8.dp, top = 6.dp, end = 8.dp, bottom = 4.dp),
    ) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier.padding(start = 4.dp, bottom = 4.dp).clickableNoRipple { onSenderTap(message.senderId) },
            )
        }
        Row(
            modifier = Modifier
                .width(240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isMe) cs.onPrimaryContainer.copy(alpha = 0.08f) else cs.surfaceContainerHigh)
                .tapWithBounds(onLongPress = onLongPress) {
                    if (lat != null && lon != null && !openMap(context, lat, lon, location.zoom)) {
                        showNotification(noMap)
                    }
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (isMe) cs.onPrimaryContainer.copy(alpha = 0.12f) else cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.location_on, color = if (isMe) cs.onPrimaryContainer else cs.primary, size = 22.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = location.title ?: stringResource(R.string.location_bubble_title),
                    color = textColor,
                    fontSize = 14.sp,
                    lineHeight = 16.8.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = location.address ?: coords ?: stringResource(R.string.location_bubble_open_map),
                    color = dimColor,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
    }
}

/** The original's `openLocationOnMap`: a map app through `geo:`, else Yandex Maps on the web. */
private fun openMap(context: Context, latitude: Double, longitude: Double, zoom: Double?): Boolean {
    val z = (zoom?.takeIf { it.isFinite() } ?: 15.0).coerceIn(1.0, 21.0).roundToInt()
    val native = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?z=$z"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
    return native || openExternalUrl(context, "https://yandex.ru/maps/?pt=$longitude,$latitude&z=$z&l=map")
}

private val StickerSize = 150.dp
private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
private const val REVEAL_MILLIS = 640
