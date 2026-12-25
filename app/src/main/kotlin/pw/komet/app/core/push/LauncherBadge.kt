package pw.komet.app.core.push

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.data.chats.ChatPreview

/**
 * The number on the launcher icon, the original's `LauncherBadge` + `BadgeCount`: unread chats
 * not in the archive — muted ones only when asked — counted by messages or by chats, written
 * through the launcher's own `change_badge` call. Only Huawei's and Honor's launchers take a
 * number that way, as in the original; elsewhere Android draws its notification dot and the
 * settings hide the section (deviation: the original shows switches that do nothing there).
 *
 * The background connection keeps the process and the chat list alive, so the count follows
 * the list itself and needs none of the original's push-by-push bookkeeping.
 */
object LauncherBadge {
    private val AUTHORITIES = listOf(
        "com.huawei.android.launcher.settings",
        "com.hihonor.android.launcher.settings",
    )
    private const val THROTTLE_MILLIS = 300L

    @Volatile
    private var resolved: String? = null

    @Volatile
    private var looked = false

    fun supported(context: Context): Boolean = authority(context.applicationContext) != null

    /** The count of [chats], kept on the icon for as long as [scope] lives. */
    @OptIn(FlowPreview::class)
    fun follow(context: Context, scope: CoroutineScope, chats: StateFlow<List<ChatPreview>>) {
        val app = context.applicationContext
        if (!supported(app)) return
        val switches = snapshotFlow {
            Triple(
                ChatPreferences[ChatPreferences.Flag.BADGE],
                ChatPreferences[ChatPreferences.Flag.BADGE_INCLUDE_MUTED],
                ChatPreferences[ChatPreferences.Flag.BADGE_COUNT_MESSAGES],
            )
        }
        scope.launch {
            combine(chats, switches) { list, (enabled, includeMuted, countMessages) ->
                count(list, enabled, includeMuted, countMessages)
            }
                .distinctUntilChanged()
                .debounce(THROTTLE_MILLIS)
                .collect { show(app, it) }
        }
    }

    /** On sign-out: the account whose chats were counted is gone. */
    fun clear(context: Context) {
        val app = context.applicationContext
        if (!supported(app)) return
        CoroutineScope(Dispatchers.IO).launch { show(app, 0) }
    }

    fun count(chats: List<ChatPreview>, enabled: Boolean, includeMuted: Boolean, countMessages: Boolean): Int {
        if (!enabled) return 0
        val counted = chats.filter { it.unreadCount > 0 && (includeMuted || !it.isMuted) }
        return if (countMessages) counted.sumOf { it.unreadCount } else counted.size
    }

    private suspend fun show(context: Context, count: Int) = withContext(Dispatchers.IO) {
        val authority = authority(context) ?: return@withContext
        val launcher = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component?.className
            ?: return@withContext
        val extras = Bundle().apply {
            putString("package", context.packageName)
            putString("class", launcher)
            putInt("badgenumber", count)
        }
        runCatching {
            context.contentResolver.call(Uri.parse("content://$authority/badge/"), "change_badge", null, extras)
        }
    }

    private fun authority(context: Context): String? {
        if (!looked) {
            resolved = AUTHORITIES.firstOrNull { providerExists(context, it) }
            looked = true
        }
        return resolved
    }

    /** A launcher that cannot be asked takes no number: the badge must never break what calls it. */
    private fun providerExists(context: Context, authority: String): Boolean = runCatching {
        val packages = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.resolveContentProvider(authority, PackageManager.ComponentInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.resolveContentProvider(authority, 0)
        }
        info != null
    }.getOrDefault(false)
}
