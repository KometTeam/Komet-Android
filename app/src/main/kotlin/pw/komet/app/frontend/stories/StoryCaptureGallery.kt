package pw.komet.app.frontend.stories

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.materialkolor.rememberDynamicColorScheme
import kotlinx.coroutines.CancellationException
import pw.komet.app.R
import pw.komet.app.data.media.GalleryAccess
import pw.komet.app.data.media.GalleryImageLoader
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.data.media.GallerySource
import pw.komet.app.data.media.GalleryThumbnail
import pw.komet.app.frontend.chats.chat.attach.formatDurationMmSs
import pw.komet.app.frontend.widgets.startIfPossible

@Composable
internal fun StoryGalleryThumbnail(item: GalleryItem, description: String?, modifier: Modifier) {
    AsyncImage(
        model = GalleryThumbnail(item.id, item.uri, item.isVideo),
        imageLoader = GalleryImageLoader.get(LocalContext.current),
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryCaptureGallery(sheetState: SheetState, onDismiss: () -> Unit, onItem: (GalleryItem) -> Unit, onSystemPicker: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val source = remember(context) { GallerySource(context) }
    var access by remember { mutableStateOf(GalleryPermissions.current(context)) }
    var revision by remember { mutableIntStateOf(0) }
    fun reload() {
        access = GalleryPermissions.current(context)
        revision++
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { reload() }
    var asked by rememberSaveable { mutableStateOf(false) }
    fun requestAccess() {
        val permissions = GalleryPermissions.required
        if (access == GalleryAccess.Denied && asked && activity != null &&
            permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }) {
            context.startIfPossible(GalleryPermissions.appSettings(context))
        } else {
            asked = true
            request.launch(permissions)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }
    val grid = rememberLazyGridState()
    val entries = remember(access, revision) { mutableStateListOf<GalleryItem>() }
    var hasMore by remember(access, revision) { mutableStateOf(true) }
    var failed by remember(access, revision) { mutableStateOf(false) }
    val loadNext by remember(grid, entries) {
        derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= entries.size - 9 }
    }
    LaunchedEffect(access, revision, loadNext, entries.size) {
        if (access == GalleryAccess.Denied || !loadNext || !hasMore || failed) return@LaunchedEffect
        try {
            val page = source.page(entries.size)
            val known = entries.mapTo(HashSet()) { it.id }
            val fresh = page.items.filter { known.add(it.id) }
            hasMore = page.hasMore && fresh.isNotEmpty()
            entries.addAll(fresh)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    val colors = rememberDynamicColorScheme(seedColor = MaterialTheme.colorScheme.primary, isDark = true, isAmoled = false)
    MaterialTheme(colorScheme = colors) {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState,
            containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.90f)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.story_capture_gallery), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onSystemPicker) { Text(stringResource(R.string.story_capture_browse)) }
                }
                if (access == GalleryAccess.Limited) {
                    TextButton(onClick = { requestAccess() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.story_capture_select_more))
                    }
                }
                if (entries.isEmpty()) {
                    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        when {
                            access == GalleryAccess.Denied -> {
                                Text(stringResource(R.string.story_capture_gallery_permission), style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { requestAccess() }) { Text(stringResource(R.string.story_capture_allow)) }
                            }
                            failed -> TextButton(onClick = { reload() }) { Text(stringResource(R.string.story_capture_retry)) }
                            hasMore -> CircularProgressIndicator()
                            else -> Text(stringResource(R.string.story_capture_gallery_empty))
                        }
                    }
                } else {
                    LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), state = grid,
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(entries, key = { it.id }) { item ->
                            val label = stringResource(if (item.isVideo) R.string.story_capture_video else R.string.story_capture_photo)
                            Box(Modifier.fillMaxWidth().aspectRatio(.80f).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(role = Role.Button) { onItem(item) }) {
                                StoryGalleryThumbnail(item, label, Modifier.fillMaxSize())
                                if (item.isVideo) Text(formatDurationMmSs(item.durationMs),
                                    Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                        .background(Color.Black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                                    color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
