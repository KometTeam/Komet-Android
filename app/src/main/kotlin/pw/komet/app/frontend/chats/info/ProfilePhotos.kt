package pw.komet.app.frontend.chats.info

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.contacts.PhotoPrint
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.data.contacts.ContactPhoto
import pw.komet.app.data.contacts.ContactPhotoHistory
import pw.komet.app.frontend.LocalAccountSession

internal class ProfilePhotos(val items: List<ContactPhoto>, val pager: PagerState)

internal val ProfilePhotoBandHeight = 96.dp
private val PhotoBandFade = 56.dp
private val PhotoBlurRadius = 16.dp

internal fun Modifier.profilePhotoBlur(
    width: Dp,
    expandedHeight: Dp,
    actionsHeightPx: () -> Float,
    pullState: ProfilePullState,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || pullState.maxExpansionPx <= 0f) return this
    return drawWithCache {
        val bandHeight = (ProfilePhotoBandHeight + actionsHeightPx().toDp()).coerceAtMost(expandedHeight)
        val buffer = IntSize(width.value.roundToInt().coerceAtLeast(1), bandHeight.value.roundToInt())
        val bandPx = size.height * (bandHeight / expandedHeight)
        val top = size.height - bandPx
        val scaleX = size.width / buffer.width
        val scaleY = bandPx / buffer.height
        val mask = Brush.verticalGradient(
            listOf(Color.Transparent, Color.White),
            endY = buffer.height * (PhotoBandFade / bandHeight),
        )
        val photo = obtainGraphicsLayer()
        val blurred = obtainGraphicsLayer().apply {
            renderEffect = BlurEffect(PhotoBlurRadius.value, PhotoBlurRadius.value, TileMode.Clamp)
        }
        val masked = obtainGraphicsLayer().apply {
            compositingStrategy = CompositingStrategy.Offscreen
        }
        onDrawWithContent {
            val progress = pullState.progress
            if (progress <= 0f || size.isEmpty()) {
                drawContent()
                return@onDrawWithContent
            }
            photo.record { this@onDrawWithContent.drawContent() }
            drawLayer(photo)
            blurred.record(buffer) {
                scale(1f / scaleX, 1f / scaleY, Offset.Zero) {
                    translate(top = -top) { drawLayer(photo) }
                }
            }
            masked.record(buffer) {
                drawLayer(blurred)
                drawRect(mask, blendMode = BlendMode.DstIn)
            }
            masked.alpha = progress
            translate(top = top) {
                scale(scaleX, scaleY, Offset.Zero) { drawLayer(masked) }
            }
        }
    }
}

@Composable
internal fun rememberProfilePhotos(
    peerId: Long?,
    thumbnail: String?,
    rawUrl: String?,
    photoId: Long?,
    pullState: ProfilePullState,
): ProfilePhotos? {
    if (peerId == null || peerId <= 0 || thumbnail.isNullOrBlank() || pullState.maxExpansionPx <= 0f) return null
    val contacts = LocalAccountSession.current.contacts
    val context = LocalContext.current
    return key(contacts, peerId, thumbnail, rawUrl, photoId) {
        var history by remember { mutableStateOf(ContactPhotoHistory()) }
        val items by remember {
            val avatar = ContactPhoto(rawUrl ?: thumbnail, photoId)
            derivedStateOf { history.gallery(avatar, thumbnail) }
        }
        val pageCount = items.size
        val pager = rememberPagerState { pageCount }
        LaunchedEffect(pullState, pager) {
            snapshotFlow {
                if (pullState.progress >= 0.999f && history.shouldLoad(pager.currentPage, items.size)) {
                    history.nextOffset
                } else null
            }.collect { offset ->
                if (offset == null) return@collect
                Api.authorized.first { it }
                val page = try {
                    contacts.photos(peerId, offset)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return@collect
                }
                val next = history.append(page)
                history = if (next.copies.isNotEmpty() || next.items.size <= 1) {
                    next
                } else {
                    avatarCopy(context, thumbnail, next.items.drop(history.items.size), photoId)
                        ?.let(next::withCopy) ?: next
                }
            }
        }
        remember(items, pager) { if (items.size > 1) ProfilePhotos(items, pager) else null }
    }
}

private const val PrintPixels = 48
private const val MaxPrintChecks = 12

/**
 * The page's photo that is the current avatar, told by its picture: the server names no photo
 * ids here and signs every copy under another address, so the avatar came twice in the gallery.
 */
private suspend fun avatarCopy(context: Context, avatarUrl: String, fresh: List<ContactPhoto>, avatarId: Long?): String? {
    val candidates = fresh.filter { it.id == null || avatarId == null }
    if (candidates.isEmpty()) return null
    val order = (listOf(candidates.first(), candidates.last()) + candidates).distinct().take(MaxPrintChecks)
    val avatar = printOf(context, avatarUrl) ?: return null
    return order.firstOrNull { photo -> printOf(context, photo.url)?.sameAs(avatar) == true }?.url
}

private suspend fun printOf(context: Context, url: String): PhotoPrint? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(PrintPixels)
        .allowHardware(false)
        .build()
    val drawable = (context.imageLoader.execute(request) as? SuccessResult)?.drawable ?: return null
    return withContext(Dispatchers.Default) {
        val bitmap = runCatching { drawable.toBitmap() }.getOrNull() ?: return@withContext null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        PhotoPrint.of(pixels, bitmap.width, bitmap.height)
    }
}

@Composable
internal fun ProfilePhotoPager(
    photos: ProfilePhotos,
    pullState: ProfilePullState,
    width: Dp,
    avatarSize: Dp,
    photoModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    HorizontalPager(
        state = photos.pager,
        key = { photos.items[it].url },
        modifier = modifier.requiredSize(width).graphicsLayer {
            scaleX = avatarSize / width
            scaleY = scaleX
            alpha = pullState.actionsOverlayProgress
        },
    ) { page ->
        val photo = photos.items[page]
        var light by remember(photo.url) { mutableStateOf<Boolean?>(null) }
        if (page == photos.pager.currentPage) {
            DisposableEffect(pullState, light) {
                pullState.galleryTopIsLight = light
                onDispose { pullState.galleryTopIsLight = null }
            }
        }
        AsyncImage(
            model = photo.url,
            contentDescription = stringResource(R.string.photo_viewer_counter, page + 1, photos.items.size),
            contentScale = ContentScale.Crop,
            modifier = photoModifier.fillMaxSize(),
            onSuccess = { light = it.result.drawable.photoTopIsLight() },
        )
    }
}

private val SegmentHeight = 2.dp
private val SegmentGap = 2.dp
private val SegmentInset = 5.dp
private const val MaxSegments = 20

@Composable
internal fun ProfilePhotoSegments(photos: ProfilePhotos, lightTop: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val useForeground = (colors.surface.luminance() > colors.onSurface.luminance()) == lightTop
    val ink = if (useForeground) colors.onSurface else colors.surface
    val outline = (if (useForeground) colors.surface else colors.onSurface).copy(alpha = 0.36f)
    Canvas(modifier.fillMaxWidth().padding(horizontal = SegmentInset).height(SegmentHeight)) {
        val count = minOf(photos.items.size, MaxSegments)
        val current = photos.pager.currentPage
        val first = (current / count * count).coerceAtMost(photos.items.size - count)
        val gap = SegmentGap.toPx()
        val step = (size.width + gap) / count
        val radius = size.height / 2
        repeat(count) { index ->
            val start = Offset(index * step + radius, radius)
            val end = Offset((index + 1) * step - gap - radius, radius)
            drawLine(outline, start, end, size.height + 1.dp.toPx(), StrokeCap.Round)
            drawLine(ink, start, end, size.height, StrokeCap.Round, alpha = if (index + first == current) 1f else 0.33f)
        }
    }
}
