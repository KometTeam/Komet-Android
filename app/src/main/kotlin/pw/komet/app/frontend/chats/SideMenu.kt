package pw.komet.app.frontend.chats

import androidx.activity.compose.BackHandler
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.avatarFill
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.AppThemeMode
import pw.komet.app.core.config.ThemeConfig
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.LocalThemeReveal
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The side menu's position, Telegram's `DrawerLayoutContainer` (as of 9.7, before Telegram took
 * the menu out): [progress] 0 closed to 1 open, the panel sliding in over a still list. A drag
 * follows the finger; let go, it closes when less than half open unless flung right at 3500 px/s
 * or more (and closes on a fling left as fast), over max(200 ms × the way left, 50 ms) on a
 * decelerating curve; the menu button opens it in 250 ms. On the chat list it opens by a drag
 * right that nothing under the finger takes — the folder pager gives it up on its first page —
 * through [connection], the way Telegram skipped scrolling children.
 */
class SideMenuState(private val scope: CoroutineScope) {
    val progress = Animatable(0f)
    var widthPx = 1f
    private var dragging = false

    val isOpen: Boolean get() = progress.value > 0f || progress.isRunning

    fun open() = animateTo(1f, BUTTON_MILLIS)

    fun close() = animateTo(0f, BUTTON_MILLIS)

    fun dragBy(dx: Float) {
        dragging = true
        scope.launch { progress.snapTo((progress.value + dx / widthPx).coerceIn(0f, 1f)) }
    }

    fun release(velocityX: Float, velocityY: Float = 0f) {
        dragging = false
        val back = progress.value < 0.5f && (velocityX < FLING_VELOCITY || abs(velocityX) < abs(velocityY)) ||
            velocityX < 0f && abs(velocityX) >= FLING_VELOCITY
        val target = if (back) 0f else 1f
        val left = abs(target - progress.value)
        animateTo(target, max((DRAG_MILLIS * left).toInt(), MIN_MILLIS))
    }

    private fun animateTo(target: Float, millis: Int) {
        scope.launch { progress.animateTo(target, tween(millis, easing = Decelerate)) }
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || !dragging || available.x == 0f) return Offset.Zero
            dragBy(available.x)
            return Offset(available.x, 0f)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.x <= 0f) return Offset.Zero
            dragBy(available.x)
            return Offset(available.x, 0f)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging) return Velocity.Zero
            release(available.x, available.y)
            return Velocity(available.x, 0f)
        }
    }

    private companion object {
        const val BUTTON_MILLIS = 250
        const val DRAG_MILLIS = 200f
        const val MIN_MILLIS = 50
        const val FLING_VELOCITY = 3500f
        val Decelerate = Easing { 1f - (1f - it) * (1f - it) }
    }
}

/** What the side menu can open; the shell decides how. */
enum class SideMenuItem { Profile, NewChannel, NewGroup, Calls, Contacts, Settings, SavedMessages }

/**
 * The side menu (deviation, the owner's: the original has the bottom bar only), drawn after the
 * owner's reference of a Telegram fork: a panel min(320 dp, the shorter side − 56 dp) wide with its
 * right corners rounded, the account's picture, name and phone with the theme switch beside them,
 * then the items in two groups. Behind it the list darkens up to 0x99 black; a tap there, Back or a
 * drag left closes it.
 */
@Composable
fun SideMenuLayer(state: SideMenuState, onItem: (SideMenuItem) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = min(320f, min(maxWidth.value, maxHeight.value) - 56f).dp
        state.widthPx = with(density) { width.toPx() }
        if (state.progress.value <= 0f && !state.progress.isRunning) return@BoxWithConstraints
        BackHandler { state.close() }
        val drag = rememberDraggableState { state.dragBy(it) }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = state.progress.value }
                .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                .draggable(drag, Orientation.Horizontal, onDragStopped = { state.release(it) })
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.close() },
        )
        Box(
            Modifier
                .fillMaxHeight()
                .width(width)
                .graphicsLayer { translationX = -size.width * (1f - state.progress.value) }
                .clip(RoundedCornerShape(topEnd = PanelCorner, bottomEnd = PanelCorner))
                .background(MaterialTheme.colorScheme.surface)
                .draggable(drag, Orientation.Horizontal, onDragStopped = { state.release(it) }),
        ) {
            SideMenuPanel { item ->
                state.close()
                onItem(item)
            }
        }
    }
}

@Composable
private fun SideMenuPanel(onItem: (SideMenuItem) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val profile by account.profile.profile.collectAsStateWithLifecycle()
    val name = profile?.fullName.orEmpty()
    val phone = profile?.phone?.let { if (it.startsWith("+")) it else "+$it" }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).avatarFill(name),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.firstOrNull()?.uppercase() ?: "?", color = AvatarFill.Letter, fontSize = 28.sp, fontWeight = FontWeight.W600)
                profile?.avatarUrl?.takeIf { it.isNotEmpty() }?.let { url ->
                    AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.weight(1f))
            ThemeSwitch()
        }
        Text(
            text = name,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            color = cs.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.W600,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (phone != null) {
            Text(
                text = phone,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
            )
        }
        Spacer(Modifier.height(20.dp))
        MenuRow(Symbols.account_circle, stringResource(R.string.side_menu_my_profile)) { onItem(SideMenuItem.Profile) }
        MenuRow(Symbols.campaign, stringResource(R.string.chats_create_channel)) { onItem(SideMenuItem.NewChannel) }
        MenuRow(Symbols.group, stringResource(R.string.chats_create_group)) { onItem(SideMenuItem.NewGroup) }
        MenuRow(Symbols.call, stringResource(R.string.calls_title)) { onItem(SideMenuItem.Calls) }
        MenuRow(Symbols.person, stringResource(R.string.contacts_title)) { onItem(SideMenuItem.Contacts) }
        Spacer(Modifier.height(GroupGap))
        MenuRow(Symbols.settings, stringResource(R.string.settings_title)) { onItem(SideMenuItem.Settings) }
        MenuRow(Symbols.bookmark, stringResource(R.string.chat_title_saved_messages)) { onItem(SideMenuItem.SavedMessages) }
        Spacer(Modifier.height(16.dp))
    }
}

/** Sun or moon in a 40 dp disc: the other theme, opened from the button by the theme reveal. */
@Composable
private fun ThemeSwitch() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val reveal = LocalThemeReveal.current
    val scope = rememberCoroutineScope()
    val dark = cs.surface.luminance() < 0.5f
    var center by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(cs.surfaceContainerHighest)
            .onGloballyPositioned { center = it.boundsInRoot().center }
            .clickable {
                val apply = {
                    ThemeConfig.applyMode(if (dark) AppThemeMode.Light else AppThemeMode.Dark)
                    scope.launch { ThemeConfig.persist(context) }
                    Unit
                }
                if (reveal != null) reveal.trigger(center, apply) else apply()
            },
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(if (dark) Symbols.light_mode else Symbols.dark_mode, color = cs.primary, size = 22.dp)
    }
}

@Composable
private fun MenuRow(icon: Int, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = cs.onSurfaceVariant, size = 24.dp)
        Spacer(Modifier.width(24.dp))
        Text(label, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W500, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val SCRIM_ALPHA = 0x99 / 255f
private val PanelCorner = 24.dp
private val GroupGap = 16.dp
