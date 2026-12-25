package pw.komet.app.data.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateMapOf
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.math.max

/** How a photo lies behind a chat: dimmed, blurred, moving with the phone, shifted sideways. */
@Immutable
data class WallpaperSettings(
    val dim: Float = 0f,
    val blur: Boolean = false,
    val motion: Boolean = false,
    /** Where the picture is anchored across, -1 (left edge) to 1 (right edge). */
    val offsetX: Float = 0f,
) {
    companion object {
        /** What the preview starts from, as the original's. */
        val INITIAL = WallpaperSettings(dim = 0.2f)
    }
}

@Immutable
sealed interface ChatWallpaper {
    /** Chosen on purpose: this chat has no wallpaper even though the others share one. */
    data object None : ChatWallpaper

    data class Photo(val path: String, val settings: WallpaperSettings) : ChatWallpaper
}

/**
 * The original's `ChatWallpaperStore`, photos only (owner's choice: the preset themes, their
 * SVG pattern and the gradients are not ported). A wallpaper belongs to one account and one
 * chat; [GLOBAL] is the one every chat without its own shows. Deviation: the original keeps that
 * one under chat id 0, which is also Saved messages' id — there a chat's own choice and the
 * shared one were the same entry. A chat's own entry may be
 * [ChatWallpaper.None], which hides the shared one; no entry at all falls back to it.
 *
 * The pictures are copies in `<files>/chat_wallpapers` — the gallery's original may vanish —
 * and a replaced one is deleted. Device-wide prefs `chat_wallpapers`, read synchronously at
 * start, so a chat opened on the first frame already has its background.
 */
object ChatWallpapers {
    const val GLOBAL = Long.MIN_VALUE

    private const val PREFS = "chat_wallpapers"
    private const val KEY = "entries"
    private const val DIRECTORY = "chat_wallpapers"

    private var prefs: SharedPreferences? = null
    private var directory: File? = null
    private val entries = mutableStateMapOf<String, ChatWallpaper>()

    fun install(context: Context) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        directory = File(context.filesDir, DIRECTORY)
        entries.clear()
        entries.putAll(decode(stored.getString(KEY, null)))
    }

    fun own(accountId: Long, chatId: Long): ChatWallpaper? = entries[key(accountId, chatId)]

    /** What the chat shows: its own photo, else — unless it chose none — the shared one. */
    fun effective(accountId: Long, chatId: Long): ChatWallpaper.Photo? {
        own(accountId, chatId)?.let { return it as? ChatWallpaper.Photo }
        if (chatId == GLOBAL) return null
        return own(accountId, GLOBAL) as? ChatWallpaper.Photo
    }

    /** Takes [prepared] (made by [WallpaperImage.prepare]) as the chat's photo; false if it could not be kept. */
    suspend fun setPhoto(accountId: Long, chatId: Long, prepared: File, settings: WallpaperSettings): Boolean {
        val target = withContext(Dispatchers.IO) {
            val dir = directory ?: return@withContext null
            dir.mkdirs()
            val file = File(dir, "${accountId}_${chatId}_${System.currentTimeMillis()}.jpg")
            if (prepared.renameTo(file)) return@withContext file
            runCatching { prepared.copyTo(file, overwrite = true) }.getOrNull()?.also { prepared.delete() }
        } ?: return false
        write(accountId, chatId, ChatWallpaper.Photo(target.path, settings))
        return true
    }

    fun setNone(accountId: Long, chatId: Long) = write(accountId, chatId, ChatWallpaper.None)

    /** Back to the shared wallpaper (or, for [GLOBAL], to none at all). */
    fun clear(accountId: Long, chatId: Long) = write(accountId, chatId, null)

    /** Every wallpaper of [accountId], the shared one too, with its pictures: the account has signed out. */
    fun clearAccount(accountId: Long) {
        val own = entries.filterKeys { it.startsWith("$accountId:") }
        if (own.isEmpty()) return
        own.forEach { (key, value) ->
            entries.remove(key)
            (value as? ChatWallpaper.Photo)?.let { File(it.path).delete() }
        }
        prefs?.edit()?.putString(KEY, encode(entries.toMap()))?.apply()
    }

    private fun write(accountId: Long, chatId: Long, value: ChatWallpaper?) {
        val key = key(accountId, chatId)
        val previous = entries[key]
        if (value == null) entries.remove(key) else entries[key] = value
        if (previous is ChatWallpaper.Photo && previous.path != (value as? ChatWallpaper.Photo)?.path) {
            File(previous.path).delete()
        }
        prefs?.edit()?.putString(KEY, encode(entries.toMap()))?.apply()
    }

    private fun key(accountId: Long, chatId: Long) = if (chatId == GLOBAL) "$accountId:global" else "$accountId:$chatId"

    internal fun encode(values: Map<String, ChatWallpaper>): String = JsonObject(
        values.mapValues { (_, wallpaper) ->
            when (wallpaper) {
                ChatWallpaper.None -> buildJsonObject { put("none", true) }
                is ChatWallpaper.Photo -> buildJsonObject {
                    put("path", wallpaper.path)
                    put("dim", wallpaper.settings.dim)
                    put("blur", wallpaper.settings.blur)
                    put("motion", wallpaper.settings.motion)
                    put("offsetX", wallpaper.settings.offsetX)
                }
            }
        },
    ).toString()

    internal fun decode(raw: String?): Map<String, ChatWallpaper> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (key, element) ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            fun field(name: String): JsonPrimitive? = entry[name] as? JsonPrimitive
            if (field("none")?.booleanOrNull == true) return@mapNotNull key to ChatWallpaper.None
            val path = field("path")?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to ChatWallpaper.Photo(
                path,
                WallpaperSettings(
                    dim = field("dim")?.floatOrNull ?: 0f,
                    blur = field("blur")?.booleanOrNull == true,
                    motion = field("motion")?.booleanOrNull == true,
                    offsetX = field("offsetX")?.floatOrNull ?: 0f,
                ),
            )
        }.toMap()
    }
}

/**
 * A picked picture made into a wallpaper, the original's `compressWallpaperFile`: upright, no
 * side longer than [MAX_SIDE] px, JPEG at [QUALITY]; a source over [MAX_SOURCE_BYTES] is refused.
 */
object WallpaperImage {
    private const val MAX_SIDE = 1920
    private const val QUALITY = 92
    const val MAX_SOURCE_BYTES = 16L * 1024 * 1024

    sealed interface Result {
        data class Ready(val file: File) : Result
        data object TooLarge : Result
        data object Failed : Result
    }

    fun prepare(context: Context, uri: Uri): Result {
        val resolver = context.contentResolver
        val size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        if (size > MAX_SOURCE_BYTES) return Result.TooLarge
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longSide = max(bounds.outWidth, bounds.outHeight)
            if (longSide <= 0) return Result.Failed
            var sample = 1
            while (longSide / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return Result.Failed
            val rotation = resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
            val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postRotate(rotation.toFloat())
            }
            val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (upright !== decoded) decoded.recycle()
            val out = File(context.cacheDir, "wallpaper-${System.nanoTime()}.jpg")
            out.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            upright.recycle()
            Result.Ready(out)
        }.getOrDefault(Result.Failed)
    }
}
