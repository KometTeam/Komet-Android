package pw.komet.app.frontend.calls.call

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.GroupTarget
import pw.komet.app.data.chats.ChatMeta
import pw.komet.app.data.links.MaxLink
import pw.komet.app.frontend.widgets.LocalShowNotification

@Composable
internal fun rememberJoinCall(): (String) -> Unit {
    val enter = rememberEnterGroup()
    return { link -> enter(GroupTarget.Join(link), null) }
}

@Composable
internal fun rememberChatCall(meta: ChatMeta?): (() -> Unit)? {
    if (!CallManager.supported || meta?.canEnterGroupCall != true) return null
    val enter = rememberEnterGroup()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    var loading by remember(meta.id, meta.groupCall?.conversationId) { mutableStateOf(false) }
    return {
        val room = meta.groupCall
        when {
            room == null -> enter(GroupTarget.Start(meta.id), meta.title)
            room.joinLink != null -> enter(GroupTarget.Join(room.joinLink), meta.title)
            !loading -> {
                loading = true
                scope.launch {
                    try {
                        val link = CallManager.invite(room.conversationId)
                        if (link != null) enter(GroupTarget.Join(link), meta.title)
                        else notify(context.getString(R.string.call_link_handler_join_failed))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        notify(context.getString(R.string.call_link_handler_join_failed))
                    } finally {
                        loading = false
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberEnterGroup(): (GroupTarget, String?) -> Unit {
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    var pending by remember { mutableStateOf<Pair<GroupTarget, String?>?>(null) }
    fun available(): Boolean {
        val message = when {
            !CallManager.supported -> R.string.group_calls_unsupported
            CallManager.state.value?.live == true -> R.string.call_link_handler_already_in_call
            !Api.authorized.value -> R.string.forward_offline
            else -> return true
        }
        notify(context.getString(message))
        return false
    }
    val place by rememberUpdatedState { target: GroupTarget, title: String? ->
        if (available() && !CallManager.group(context, target, title)) {
            notify(context.getString(R.string.call_link_handler_already_in_call))
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pending
        pending = null
        if (!granted) notify(context.getString(R.string.call_microphone_needed))
        else if (request != null) place(request.first, request.second)
    }
    return enter@{ target, title ->
        if (pending != null || !available()) return@enter
        val checked = when (target) {
            is GroupTarget.Start -> target
            is GroupTarget.Join -> {
                val link = MaxLink.callUrl(target.link)
                if (link == null) {
                    notify(context.getString(R.string.call_link_handler_join_failed))
                    return@enter
                }
                GroupTarget.Join(link)
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            place(checked, title)
        } else {
            pending = checked to title
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
