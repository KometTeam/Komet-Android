package pw.komet.app.core.push

import pw.komet.app.core.security.AppLock
import pw.komet.app.core.coroutines.surviving
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import coil.transform.CircleCropTransformation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.core.storage.Settings
import pw.komet.app.data.profile.PrivacyRepository
import pw.komet.app.data.profile.PrivacySettings
import pw.komet.app.data.chats.ChatListParser
import pw.komet.app.data.chats.ChatRepository
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.crypto.ChatCryptoService
import pw.komet.app.frontend.chats.label
import java.util.Locale

/**
 * Message notifications, the original's `FkmController` + `KometNotifier`: one MessagingStyle
 * notification per chat with its last few messages, a reply field and "Mark as read", a group
 * summary once two chats are waiting, and a conversation shortcut so the system files them
 * under conversations.
 *
 * Only while no screen of the app is visible — with the app open, the chat list is the
 * notification. A push is the main source; after a reconnect the LOGIN snapshot is read for
 * what arrived while the connection was down, since the server does not repeat those as
 * pushes. A message is shown once: [watermark] is the newest time already shown or seen.
 *
 * The text of an encrypted chat is never shown, as in the original. The account's push
 * settings decide the rest, as the original's `_pushAllowed` does: the device-wide switch,
 * dialogs on or off, groups and channels on, off or only replies to the account and mentions
 * of it, and whether the text is shown at all (`PUSH_DETAILS`) or only "New message".
 */
class MessageNotifier(
    context: Context,
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val chats: ChatRepository,
    private val contacts: ContactRepository,
    private val crypto: ChatCryptoService,
    private val privacy: PrivacyRepository,
) {
    private val app = context.applicationContext
    private val manager = NotificationManagerCompat.from(app)
    private val mutex = Mutex()
    private val history = HashMap<Long, MutableList<Shown>>()
    private val avatars = HashMap<String, Bitmap>()
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val watermarkKey = "notified_until_$accountId"

    private data class Shown(
        val id: String,
        val senderId: Long,
        val name: String,
        val avatarUrl: String?,
        val text: String,
        val time: Long,
    )

    fun start() {
        if (!prefs.contains(watermarkKey)) advanceWatermark(System.currentTimeMillis())
        scope.launch {
            Api.pushes.collect { push ->
                surviving("notification push") {
                    when (push) {
                        is ServerPush.Message -> onMessage(push.chatId, push.message, alert = true)
                        is ServerPush.Mark -> onMark(push)
                        is ServerPush.MessagesDeleted -> onDeleted(push.chatId, push.messageIds)
                        else -> Unit
                    }
                }
            }
        }
        scope.launch {
            AppVisibility.visible.collect {
                advanceWatermark(System.currentTimeMillis())
            }
        }
    }

    /** What arrived while the connection was down: the newest message of every unread chat. */
    fun catchUp(payload: LoginResponse) {
        if (AppVisibility.visible.value) return
        val since = watermark()
        val missed = payload.chats.mapNotNull { chat ->
            val message = chat.lastMessage ?: return@mapNotNull null
            if (chat.resolvedUnreadCount <= 0 || message.resolvedTime <= since) return@mapNotNull null
            chat.resolvedId to message
        }
        if (missed.isEmpty()) return
        scope.launch {
            missed.sortedBy { it.second.resolvedTime }.forEach { (chatId, message) ->
                onMessage(chatId, message, alert = true)
            }
        }
    }

    /** The chat is on screen now; what it said is read there. */
    fun cancel(chatId: Long) {
        scope.launch {
            mutex.withLock {
                history.remove(chatId)
                manager.cancel(TAG_CHAT, notificationId(chatId))
                syncSummary()
            }
        }
    }

    /** On sign-out; the scope is being cancelled, so nothing here may wait. */
    fun cancelAll() {
        runCatching {
            manager.activeNotifications
                .filter { it.tag == TAG_CHAT || it.tag == TAG_SUMMARY }
                .forEach { manager.cancel(it.tag, it.id) }
        }
    }

    /**
     * The chat is behind a code that has not been given — the app's passcode, or the archive's for
     * a chat filed there: its notification says only that a message came, and offers neither
     * Reply nor "Mark as read" (Telegram's rule; the notification used to show the text and take
     * a reply over the lock).
     */
    fun concealed(chatId: Long): Boolean =
        AppLock.locked.value || (AppLock.archiveLocked() && chats.archivedChats.value.any { it.id == chatId })

    /**
     * Chats whose notification the user swiped away are forgotten, so the next message starts
     * a fresh one: the dismissed messages used to come back with it, and still filled the summary.
     */
    private fun forgetDismissed() {
        val showing = runCatching {
            manager.activeNotifications.filter { it.tag == TAG_CHAT }.mapTo(HashSet()) { it.id }
        }.getOrNull() ?: return
        history.keys.filter { notificationId(it) !in showing }.forEach(history::remove)
    }

    /** The newest shown message of a chat, for "Mark as read". */
    suspend fun lastShown(chatId: Long): Pair<Long, Long>? = mutex.withLock {
        history[chatId]?.lastOrNull()?.let { shown -> shown.id.toLongOrNull()?.let { it to shown.time } }
    }

    private suspend fun onMessage(chatId: Long, message: ContentMessagePayload, alert: Boolean) {
        val id = message.resolvedId ?: return
        when (message.status) {
            "REMOVED" -> return onDeleted(chatId, setOf(id))
            "EDITED" -> return onEdited(chatId, id, message)
        }
        if (AppVisibility.visible.value) return
        val sender = message.resolvedSender
        if (sender == accountId) {
            cancel(chatId)
            return
        }
        if (message.delayedAttributes != null) return
        if (sender == 0L && chats.meta(chatId)?.type != "CHANNEL") return
        if (ChatListParser.isMuted(chats.preview(chatId)?.dontDisturbUntil ?: 0L, System.currentTimeMillis())) return
        if (!ChatPreferences[ChatPreferences.Flag.NOTIFICATIONS]) return
        val settings = privacy.settings.value
        if (!pushAllowed(settings, chats.meta(chatId)?.type, message)) return
        if (!canPost()) return

        if (sender != 0L && contacts.get(sender) == null) runCatching { contacts.resolve(setOf(sender)) }
        val meta = chats.meta(chatId)
        val senderRef = contacts.get(sender)
        val name = senderRef?.name ?: meta?.title ?: app.getString(R.string.app_name)
        val resources = localized().resources
        val text = if (crypto.isEnabled(chatId) || !settings.pushDetails || concealed(chatId)) {
            resources.getString(R.string.notif_new_message)
        } else {
            ChatListParser.previewOf(message).label(resources)
                .ifEmpty { resources.getString(R.string.notif_new_message) }
        }
        val shown = Shown(
            id = id,
            senderId = sender,
            name = name,
            avatarUrl = senderRef?.avatarUrl ?: meta?.avatarUrl?.takeIf { meta.type == "DIALOG" },
            text = text,
            time = message.resolvedTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
        mutex.withLock {
            forgetDismissed()
            val list = history.getOrPut(chatId) { mutableListOf() }
            if (list.any { it.id == id }) return
            list.add(shown)
            while (list.size > HISTORY_LIMIT) list.removeAt(0)
            render(chatId, list, alertOnce = false)
            syncSummary()
        }
        advanceWatermark(shown.time)
    }

    private suspend fun onEdited(chatId: Long, id: String, message: ContentMessagePayload) {
        if (crypto.isEnabled(chatId) || !privacy.settings.value.pushDetails || concealed(chatId)) return
        val text = ChatListParser.previewOf(message).label(localized().resources)
        if (text.isEmpty()) return
        mutex.withLock {
            val list = history[chatId] ?: return
            val index = list.indexOfFirst { it.id == id }
            if (index < 0) return
            list[index] = list[index].copy(text = text)
            render(chatId, list, alertOnce = true)
        }
    }

    private fun pushAllowed(settings: PrivacySettings, chatType: String?, message: ContentMessagePayload): Boolean {
        if (chatType == null || chatType == "DIALOG") return settings.dialogsPush != PrivacySettings.PUSH_OFF
        return when (settings.chatsPush) {
            PrivacySettings.PUSH_OFF -> false
            PrivacySettings.PUSH_REPLIES -> repliesToAccount(message) || mentionsAccount(message)
            else -> true
        }
    }

    private fun repliesToAccount(message: ContentMessagePayload): Boolean {
        val link = message.link ?: return false
        return link.type == "REPLY" && link.message?.resolvedSender == accountId
    }

    private fun mentionsAccount(message: ContentMessagePayload): Boolean =
        message.elements.any { it.type == "USER_MENTION" && it.resolvedEntityId == accountId }

    private suspend fun onDeleted(chatId: Long, ids: Set<String>) {
        mutex.withLock {
            val list = history[chatId] ?: return
            if (!list.removeAll { it.id in ids }) return
            if (list.isEmpty()) {
                history.remove(chatId)
                manager.cancel(TAG_CHAT, notificationId(chatId))
            } else {
                render(chatId, list, alertOnce = true)
            }
            syncSummary()
        }
    }

    /** Read on another device: what was read there leaves this one too. */
    private suspend fun onMark(push: ServerPush.Mark) {
        if (push.userId != accountId || push.setAsUnread) return
        mutex.withLock {
            val list = history[push.chatId] ?: return
            if (list.last().time > push.mark) return
            history.remove(push.chatId)
            manager.cancel(TAG_CHAT, notificationId(push.chatId))
            syncSummary()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun render(chatId: Long, list: List<Shown>, alertOnce: Boolean) {
        if (list.isEmpty() || !canPost()) return
        ensureChannel()
        val context = localized()
        val meta = chats.meta(chatId)
        val group = meta != null && meta.type != "DIALOG"
        val newest = list.last()
        val title = if (group) meta?.title ?: newest.name else newest.name

        val people = HashMap<Long, Person>()
        for (shown in list) {
            if (shown.senderId in people) continue
            people[shown.senderId] = Person.Builder()
                .setName(shown.name)
                .setKey(shown.senderId.toString())
                .setIcon(IconCompat.createWithBitmap(avatar(shown.avatarUrl, shown.name)))
                .build()
        }
        val chatIcon = if (group) avatar(meta?.avatarUrl, title) else avatar(newest.avatarUrl, newest.name)
        val shortcutId = "chat_$chatId"
        publishShortcut(shortcutId, chatId, title, chatIcon, people.getValue(newest.senderId))

        val style = NotificationCompat.MessagingStyle(
            Person.Builder().setName(context.getString(R.string.call_participant_you)).build(),
        )
        if (group) {
            style.conversationTitle = title
            style.isGroupConversation = true
        }
        list.forEach { style.addMessage(it.text, it.time, people.getValue(it.senderId)) }

        val notificationId = notificationId(chatId)
        val builder = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setWhen(newest.time)
            .setShowWhen(true)
            .setOnlyAlertOnce(alertOnce)
            .setShortcutId(shortcutId)
            .setLocusId(LocusIdCompat(shortcutId))
            .setLargeIcon(chatIcon)
            .setStyle(style)
            .setContentIntent(
                PendingIntent.getActivity(
                    app,
                    notificationId,
                    LaunchRequests.chatIntent(app, accountId, chatId),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        if (!concealed(chatId)) {
            builder.addAction(replyAction(context, chatId, newest.id.toLongOrNull()))
            builder.addAction(readAction(context, chatId))
        }
        runCatching { manager.notify(TAG_CHAT, notificationId, builder.build()) }
    }

    @SuppressLint("MissingPermission")
    private fun syncSummary() {
        if (history.size < 2 || !canPost()) {
            manager.cancel(TAG_SUMMARY, SUMMARY_ID)
            return
        }
        val entries = history.values.mapNotNull { it.lastOrNull() }.sortedByDescending { it.time }
        val inbox = NotificationCompat.InboxStyle()
        entries.take(6).forEach { inbox.addLine("${it.name}: ${it.text}") }
        val newest = entries.first()
        val summary = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setWhen(newest.time)
            .setNumber(entries.size)
            .setContentTitle(app.getString(R.string.app_name))
            .setContentText("${newest.name}: ${newest.text}")
            .setStyle(inbox)
            .build()
        runCatching { manager.notify(TAG_SUMMARY, SUMMARY_ID, summary) }
    }

    private fun replyAction(context: Context, chatId: Long, replyTo: Long?): NotificationCompat.Action {
        val intent = NotificationActionReceiver.intent(app, NotificationActionReceiver.ACTION_REPLY, accountId, chatId)
            .putExtra(NotificationActionReceiver.EXTRA_REPLY_TO, replyTo ?: 0L)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(app, notificationId(chatId), intent, flags)
        val input = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY_TEXT)
            .setLabel(context.getString(R.string.composer_hint_message))
            .build()
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification,
            context.getString(R.string.msg_actions_reply),
            pending,
        )
            .addRemoteInput(input)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
    }

    private fun readAction(context: Context, chatId: Long): NotificationCompat.Action {
        val intent = NotificationActionReceiver.intent(app, NotificationActionReceiver.ACTION_READ, accountId, chatId)
        val pending = PendingIntent.getBroadcast(
            app,
            notificationId(chatId) xor READ_REQUEST_SALT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(
            R.drawable.ic_notification,
            context.getString(R.string.notif_mark_read),
            pending,
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    private fun publishShortcut(id: String, chatId: Long, title: String, icon: Bitmap, person: Person) {
        runCatching {
            val shortcut = ShortcutInfoCompat.Builder(app, id)
                .setShortLabel(title.ifEmpty { app.getString(R.string.app_name) })
                .setLongLived(true)
                .setIntent(LaunchRequests.chatIntent(app, accountId, chatId).setAction(Intent.ACTION_VIEW))
                .setPerson(person)
                .setIcon(IconCompat.createWithBitmap(icon))
                .setCategories(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION))
                .setLocusId(LocusIdCompat(id))
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(app, shortcut)
        }
    }

    private suspend fun avatar(url: String?, name: String): Bitmap {
        val key = url ?: "letter:$name"
        avatars[key]?.let { return it }
        val loaded = url?.let { address ->
            val request = ImageRequest.Builder(app)
                .data(address)
                .size(AVATAR_PX)
                .scale(Scale.FILL)
                .allowHardware(false)
                .transformations(CircleCropTransformation())
                .build()
            (app.imageLoader.execute(request) as? SuccessResult)
                ?.drawable
                ?.let { (it as? BitmapDrawable)?.bitmap }
        } ?: letterAvatar(name)
        if (avatars.size > AVATAR_CACHE_LIMIT) avatars.clear()
        avatars[key] = loaded
        return loaded
    }

    private fun letterAvatar(name: String): Bitmap {
        val bitmap = Bitmap.createBitmap(AVATAR_PX, AVATAR_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val half = AVATAR_PX / 2f
        canvas.drawCircle(
            half,
            half,
            half,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val (top, bottom) = AvatarFill.argb(name)
                shader = LinearGradient(0f, 0f, 0f, AVATAR_PX.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            },
        )
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = AVATAR_PX * 0.42f
            isFakeBoldText = true
        }
        val metrics = text.fontMetrics
        val letter = name.trim().firstOrNull()?.uppercase() ?: "?"
        canvas.drawText(letter, half, half - (metrics.ascent + metrics.descent) / 2, text)
        return bitmap
    }

    private suspend fun localized(): Context {
        val tag = runCatching { Settings.localeTag(app).first() }.getOrNull() ?: return app
        val configuration = Configuration(app.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(tag))
        return app.createConfigurationContext(configuration)
    }

    private fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = app.getSystemService(NotificationManager::class.java)
        if (system.getNotificationChannel(CHANNEL_ID) != null) return
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                app.getString(R.string.notif_messages_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    private fun watermark(): Long = prefs.getLong(watermarkKey, 0L)

    private fun advanceWatermark(time: Long) {
        if (time > watermark()) prefs.edit().putLong(watermarkKey, time).apply()
    }

    companion object {
        private const val PREFS = "komet_push"
        const val CHANNEL_ID = "komet_messages"
        private const val GROUP_KEY = "komet_messages"
        const val TAG_CHAT = "chat"
        private const val TAG_SUMMARY = "summary"
        private const val SUMMARY_ID = 1
        private const val HISTORY_LIMIT = 7
        private const val AVATAR_PX = 128
        private const val AVATAR_CACHE_LIMIT = 64
        private const val READ_REQUEST_SALT = 0x5a5a
        private const val ACCENT = 0xFF6E72C8.toInt()

        fun notificationId(chatId: Long): Int = (chatId xor (chatId ushr 32)).toInt()
    }
}
