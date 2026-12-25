package pw.komet.app.data.media

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * How much of the gallery this app may read.
 *
 * [Limited] is Android 14's "selected photos": the query is the same one, the system simply
 * shows fewer rows through it. It cannot happen below 34 — on 33 the answer is only yes or
 * no — so the three-state UI collapses to two there.
 */
enum class GalleryAccess { Granted, Limited, Denied }

/**
 * Which permissions the gallery needs and what the system currently says about them.
 *
 * The set changes twice across the supported range: storage until 32, the two media
 * permissions on 33, and from 34 a third that makes a partial grant survive the process.
 * All of them go out in ONE request — the system chooses its dialog from the whole set,
 * and asking separately changes the flow the user sees.
 */
object GalleryPermissions {
    val required: Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /**
     * Under a partial grant the two media permissions read as DENIED while the third reads
     * as granted, so a check that only looks at the first two calls readable photos
     * unreadable and shows the "no access" page over a working gallery.
     */
    fun current(context: Context): GalleryAccess {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return if (context.granted(Manifest.permission.READ_EXTERNAL_STORAGE)) {
                GalleryAccess.Granted
            } else {
                GalleryAccess.Denied
            }
        }
        val full = context.granted(Manifest.permission.READ_MEDIA_IMAGES) &&
            context.granted(Manifest.permission.READ_MEDIA_VIDEO)
        if (full) return GalleryAccess.Granted
        if (Build.VERSION.SDK_INT >= 34 && context.granted(READ_MEDIA_VISUAL_USER_SELECTED)) {
            return GalleryAccess.Limited
        }
        return GalleryAccess.Denied
    }

    /** On 34+ asking again is what re-opens "select more photos"; below that there is none. */
    val canPickMore: Boolean get() = Build.VERSION.SDK_INT >= 34

    fun appSettings(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun Context.granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private const val READ_MEDIA_VISUAL_USER_SELECTED =
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
}
