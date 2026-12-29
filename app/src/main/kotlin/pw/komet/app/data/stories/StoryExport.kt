package pw.komet.app.data.stories

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Environment
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pw.komet.app.data.media.MediaExport
import pw.komet.app.data.media.VideoStreamCache

internal val Story.photoKey get() = "story:${owner.ownerId}:$id"
internal val Story.videoId get() = "story$id"
internal const val STORY_VIDEO_QUALITY = "story"

internal fun Story.canSave(accountId: Long): Boolean =
    media !is StoryMedia.Unsupported && (allowsSaving || owner == StoryOwner(accountId))

internal suspend fun StoriesRepository.saveStoryToGallery(context: Context, story: Story): Boolean = withContext(Dispatchers.IO) {
    val video = story.media is StoryMedia.Video
    exportStory(
        story, ownId, MediaExport.exportDirectory(context), source::save,
        exportOwn = { url, target ->
            if (video) VideoStreamCache.export(context, url, story.videoId, STORY_VIDEO_QUALITY, target)
            else MediaExport.photoFile(context, url, story.photoKey, target) != null
        },
        save = { file ->
            val mime = if (video) "video/mp4" else {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, options)
                options.outMimeType
            }
            val extension = when (mime) {
                "video/mp4" -> "mp4"
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> return@exportStory false
            }
            MediaExport.saveToGallery(
                context, file, "story_${story.id}.$extension", video, mime, directory = Environment.DIRECTORY_PICTURES,
            )
        },
    )
}

internal suspend fun exportStory(
    story: Story,
    accountId: Long,
    directory: File,
    download: suspend (StoryOwner, Long, String) -> Long,
    exportOwn: suspend (String, File) -> Boolean,
    save: suspend (File) -> Boolean,
): Boolean {
    if (!story.canSave(accountId)) return false
    val url = when (val media = story.media) {
        is StoryMedia.Photo -> media.url
        is StoryMedia.Video -> media.url
        is StoryMedia.Unsupported -> return false
    }
    val target = File(directory, "story_${UUID.randomUUID()}")
    if (target.exists()) return false
    try {
        if (story.owner == StoryOwner(accountId) && url != null) {
            if (!exportOwn(url, target)) return false
        } else {
            val bytes = download(story.owner, story.id, target.absolutePath)
            if (bytes != target.length()) return false
        }
        currentCoroutineContext().ensureActive()
        return target.isFile && target.length() > 0 && save(target)
    } finally {
        target.delete()
    }
}
