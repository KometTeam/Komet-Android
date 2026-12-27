package pw.komet.app.frontend.chats.info

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import pw.komet.app.R
import androidx.compose.ui.res.stringResource
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.frontend.stories.storyRing
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ScreenTransitionProgress
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

@Stable
internal class ProfilePullState(val maxExpansionPx: Float) {
    var expansionPx by mutableFloatStateOf(0f)
    var avatarTopIsLight by mutableStateOf(false)
    var galleryTopIsLight by mutableStateOf<Boolean?>(null)
    val photoTopIsLight: Boolean get() = galleryTopIsLight ?: avatarTopIsLight

    val progress: Float
        get() = if (maxExpansionPx > 0f) {
            (expansionPx / maxExpansionPx).coerceIn(0f, 1f)
        } else {
            0f
        }

    val actionsOverlayProgress: Float
        get() = ((progress - 0.52f) / 0.48f).coerceIn(0f, 1f)
}

@Composable
internal fun ProfileMorphHeader(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    avatarUrl: String?,
    verified: Boolean,
    width: Dp,
    rawAvatarUrl: String? = null,
    photos: ProfilePhotos?,
    verticalScroll: ScrollableState,
    savedMessages: Boolean = false,
    storyPreview: StoryPreview?,
    onStoryTap: (StoryPreview) -> Unit,
    collapsedHeight: Dp,
    expandedHeight: Dp,
    topInset: Dp,
    pullState: ProfilePullState,
    actionsHeightPx: () -> Float,
    expandedActions: @Composable () -> Unit,
    transition: ScreenTransitionProgress,
    transitionOrigin: ProfileTransitionOrigin?,
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val context = LocalContext.current
    val widthPx = with(density) { width.toPx() }
    val collapsedHeightPx = with(density) { collapsedHeight.toPx() }
    val expandedHeightPx = with(density) { expandedHeight.toPx() }
    val avatarSize = 96.dp
    val avatarPx = with(density) { avatarSize.toPx() }
    val actionsShown by remember(pullState) { derivedStateOf { pullState.actionsOverlayProgress > 0f } }
    val delegateScroll by remember(pullState, verticalScroll) {
        derivedStateOf { pullState.expansionPx > 0f || verticalScroll.isScrollInProgress }
    }
    val avatarStartX = (widthPx - avatarPx) / 2f
    val avatarStartY = with(density) { (topInset + 52.dp).toPx() }
    val titleLeftPx = with(density) { 18.dp.toPx() }
    val collapsedBottomPx = collapsedHeightPx - with(density) { 16.dp.toPx() }
    val expandedBottomPx = expandedHeightPx - with(density) { 18.dp.toPx() }
    val actionsTitleGapPx = with(density) { 8.dp.toPx() }
    var targetAvatar by remember { mutableStateOf<Rect?>(null) }
    var targetName by remember { mutableStateOf<Rect?>(null) }
    var titleWidthPx by remember { mutableIntStateOf(0) }
    var titleHeightPx by remember { mutableIntStateOf(0) }
    var highResolutionEnabled by remember(avatarUrl) { mutableStateOf(false) }
    /**
     * The picture at its own size: [avatarUrl] is a small square of it, and asking that for the
     * screen's width only enlarged a thumbnail — the pulled-down photo came out blurred.
     */
    val highResolutionModel = remember(avatarUrl, rawAvatarUrl, widthPx) {
        (rawAvatarUrl ?: avatarUrl)?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(widthPx.roundToInt())
                .build()
        }
    }
    val topScrim = if (pullState.photoTopIsLight) {
        Color.White.copy(alpha = 0.22f)
    } else {
        Color.Black.copy(alpha = 0.42f)
    }

    LaunchedEffect(avatarUrl, transition) {
        snapshotFlow { transition.value }.first { it >= 0.999f }
        delay(80)
        highResolutionEnabled = true
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(expandedHeight)
            .then(
                if (photos != null && delegateScroll) {
                    Modifier.scrollable(verticalScroll, Orientation.Vertical, reverseDirection = true)
                } else Modifier,
            )
            .drawWithContent {
                clipRect(bottom = collapsedHeightPx + pullState.expansionPx) {
                    this@drawWithContent.drawContent()
                }
            },
    ) {
        Box(
            modifier = Modifier
                .offset((width - avatarSize) / 2f, topInset + 52.dp)
                .size(avatarSize)
                .then(if (transitionOrigin?.avatar == null) Modifier else Modifier.onGloballyPositioned { targetAvatar = it.boundsInRoot() })
                .profileHero(
                    origin = transitionOrigin?.avatar,
                    target = { targetAvatar },
                    progress = { transition.value },
                )
                .graphicsLayer {
                    val t = pullState.progress
                    val targetWidth = avatarPx + (widthPx - avatarPx) * t
                    val targetHeight = avatarPx + (expandedHeightPx - avatarPx) * t
                    scaleX = targetWidth / avatarPx
                    scaleY = targetHeight / avatarPx
                    translationX = -avatarStartX * t
                    translationY = -avatarStartY * t
                    transformOrigin = TransformOrigin(0f, 0f)
                    shape = RoundedCornerShape((48f * (1f - t)).dp)
                    clip = true
                },
        ) {
            if (!avatarUrl.isNullOrEmpty()) {
                val photoModifier = Modifier.profilePhotoBlur(width, expandedHeight, actionsHeightPx, pullState)
                Box(photoModifier.fillMaxSize()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = null,
                        onSuccess = { pullState.avatarTopIsLight = it.result.drawable.photoTopIsLight() },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    if (highResolutionEnabled) {
                        AsyncImage(
                            model = highResolutionModel,
                            contentDescription = null,
                            onSuccess = { pullState.avatarTopIsLight = it.result.drawable.photoTopIsLight() },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                if (photos != null && actionsShown) {
                    ProfilePhotoPager(photos, pullState, width, avatarSize, photoModifier)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = pullState.progress }
                        .drawWithCache {
                            val titleTop = expandedBottomPx - actionsHeightPx() - actionsTitleGapPx - titleHeightPx
                            val titleStop = (titleTop / expandedHeightPx).coerceIn(0.25f, 0.95f)
                            val fadeStart = (titleStop - ProfilePhotoBandHeight.toPx() / expandedHeightPx)
                                .coerceAtLeast(0.22f)
                            val scrim = Brush.verticalGradient(
                                0f to topScrim,
                                0.22f to Color.Transparent,
                                fadeStart to Color.Transparent,
                                titleStop to cs.scrim.copy(alpha = 0.16f),
                                1f to cs.scrim.copy(alpha = 0.26f),
                            )
                            onDrawBehind { drawRect(scrim) }
                        },
                )
            } else {
                ContactAvatar(title, size = 96.dp, avatarUrl = null, savedMessages = savedMessages)
            }
        }

        if (photos != null && actionsShown) {
            ProfilePhotoSegments(
                photos,
                pullState.photoTopIsLight,
                Modifier.padding(top = topInset + 1.dp).graphicsLayer { alpha = pullState.actionsOverlayProgress },
            )
        }

        if (storyPreview != null) {
            val reachable by remember(pullState) { derivedStateOf { pullState.progress <= 0.5f } }
            if (reachable) {
                Box(
                    Modifier.offset((width - 110.dp) / 2f, topInset + 45.dp).size(110.dp)
                        .profileHero(transitionOrigin?.avatar, { targetAvatar }, { transition.value })
                        .graphicsLayer { alpha = (1f - 3f * pullState.progress).coerceIn(0f, 1f) }
                        .storyRing(storyPreview, cs.outlineVariant, cs.primary, stroke = 3.4.dp)
                        .clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.story_profile_show)) {
                            onStoryTap(storyPreview)
                        },
                )
            }
        }

        Box(
            modifier = Modifier
                .widthIn(max = width - 36.dp)
                .onSizeChanged {
                    titleWidthPx = it.width
                    titleHeightPx = it.height
                }
                .graphicsLayer {
                    val t = pullState.progress
                    val centeredX = (widthPx - titleWidthPx) / 2f
                    val bottom = collapsedBottomPx + (expandedBottomPx - collapsedBottomPx) * t
                    val actionOffset =
                        (actionsHeightPx() + actionsTitleGapPx) * pullState.actionsOverlayProgress
                    translationX = centeredX + (titleLeftPx - centeredX) * t
                    translationY = bottom - titleHeightPx - actionOffset
                },
        ) {
            ProfileTitle(
                title = title,
                subtitle = subtitle,
                verified = verified,
                titleColor = cs.onSurface,
                subtitleColor = cs.onSurfaceVariant,
                badgeColor = cs.primary,
                pullState = pullState,
                modifier = Modifier.graphicsLayer { alpha = 1f - pullState.progress },
                onNamePositioned = if (transitionOrigin?.name == null) null else ({ targetName = it.boundsInRoot() }),
                nameModifier = Modifier.profileHero(
                    origin = transitionOrigin?.name,
                    target = { targetName },
                    progress = { transition.value },
                    dissolve = true,
                ),
            )
            ProfileTitle(
                title = title,
                subtitle = subtitle,
                verified = verified,
                titleColor = Color.White,
                subtitleColor = Color.White.copy(alpha = 0.82f),
                badgeColor = Color.White,
                pullState = pullState,
                modifier = Modifier.graphicsLayer { alpha = pullState.progress },
            )
        }


        if (actionsShown) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                    .graphicsLayer {
                        alpha = pullState.actionsOverlayProgress
                        translationY = (1f - pullState.actionsOverlayProgress) * 18.dp.toPx()
                    },
            ) {
                expandedActions()
            }
        }

    }
}

@Composable
private fun ProfileTitle(
    title: String,
    subtitle: String,
    verified: Boolean,
    titleColor: Color,
    subtitleColor: Color,
    badgeColor: Color,
    pullState: ProfilePullState,
    modifier: Modifier = Modifier,
    onNamePositioned: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    nameModifier: Modifier = Modifier,
) {
    var blockWidth by remember { mutableIntStateOf(0) }
    var nameWidth by remember { mutableIntStateOf(0) }
    var subtitleWidth by remember { mutableIntStateOf(0) }
    Column(modifier = modifier.onSizeChanged { blockWidth = it.width }) {
        Row(
            modifier = Modifier
                .onSizeChanged { nameWidth = it.width }
                .graphicsLayer {
                    translationX = (blockWidth - nameWidth).coerceAtLeast(0) / 2f *
                        (1f - pullState.progress)
                }
                .then(
                    if (onNamePositioned == null) {
                        Modifier
                    } else {
                        Modifier.onGloballyPositioned(onNamePositioned)
                    },
                )
                .then(nameModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 22.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (verified) {
                Spacer(Modifier.width(6.dp))
                SymbolIcon(
                    Symbols.verified,
                    color = badgeColor,
                    size = 20.dp,
                    fill = true,
                    weight = 600,
                )
            }
        }
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = subtitleColor,
                fontSize = 14.sp,
                modifier = Modifier
                    .onSizeChanged { subtitleWidth = it.width }
                    .graphicsLayer {
                        translationX = (blockWidth - subtitleWidth).coerceAtLeast(0) / 2f *
                            (1f - pullState.progress)
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun HeaderButton(
    icon: Int,
    collapsedColor: Color,
    pullState: ProfilePullState,
    modifier: Modifier,
    transition: ScreenTransitionProgress,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .padding(4.dp)
            .graphicsLayer {
                alpha = profileOpenProgress(transition.value)
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { this.alpha = pullState.progress }
                .background(Color.Black.copy(alpha = 0.22f), CircleShape),
        )
        SymbolIcon(
            icon,
            color = collapsedColor,
            size = 24.dp,
            modifier = Modifier.graphicsLayer { this.alpha = 1f - pullState.progress },
        )
        SymbolIcon(
            icon,
            color = Color.White,
            size = 24.dp,
            modifier = Modifier.graphicsLayer { this.alpha = pullState.progress },
        )
    }
}

internal fun Drawable.photoTopIsLight(): Boolean {
    val bitmap = runCatching {
        toBitmap(96, 96, Bitmap.Config.ARGB_8888)
    }.getOrNull() ?: return false
    val bandHeight = maxOf(1, (bitmap.height * 0.18f).roundToInt())
    var luminance = 0.0
    var samples = 0
    for (row in 0 until 6) {
        val y = ((row + 0.5f) * bandHeight / 6f).toInt().coerceIn(0, bandHeight - 1)
        for (column in 0 until 16) {
            val x = ((column + 0.5f) * bitmap.width / 16f)
                .toInt()
                .coerceIn(0, bitmap.width - 1)
            val pixel = bitmap.getPixel(x, y)
            val red = android.graphics.Color.red(pixel)
            val green = android.graphics.Color.green(pixel)
            val blue = android.graphics.Color.blue(pixel)
            luminance += (red * 299 + green * 587 + blue * 114) / 255_000.0
            samples++
        }
    }
    return samples > 0 && luminance / samples >= 0.58
}
