package pw.komet.app.backend.session

import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.data.contacts.SdkContactSource
import pw.komet.app.data.profile.SdkProfile
import pw.komet.app.data.profile.SdkSessionsSource
import pw.komet.app.data.profile.SdkTwoFactor
import pw.komet.app.data.profile.SdkUserSettings
import pw.komet.app.data.calls.SdkCallSource
import pw.komet.app.data.chats.SdkChatSource
import pw.komet.app.data.chats.BotInfoRepository
import pw.komet.app.data.chats.SdkBotInfoSource
import pw.komet.app.data.chats.SdkReadMarks
import pw.komet.app.data.chats.SdkChatMembers
import pw.komet.app.data.chats.SdkScheduledSource
import pw.komet.app.data.chats.CommentRepository
import pw.komet.app.data.chats.SdkComments
import pw.komet.app.data.chats.SdkOutboxDelivery
import pw.komet.app.data.media.CacheUploadPreparation
import pw.komet.app.data.chats.SdkForwardSender
import pw.komet.app.data.chats.SdkMessageActions
import pw.komet.app.data.chats.SdkChatActions
import pw.komet.app.data.chats.SdkChatCreation
import pw.komet.app.data.chats.SdkChatAdmin
import pw.komet.app.data.chats.SdkFolders
import pw.komet.app.data.complaints.SdkComplaints
import pw.komet.app.data.chats.SdkActivitySender
import pw.komet.app.data.chats.SdkMessageSearch
import pw.komet.app.data.animoji.SdkAnimoji
import pw.komet.app.data.stickers.SdkStickers
import pw.komet.app.data.links.SdkLinkSource
import pw.komet.app.data.chats.SdkPollSource
import pw.komet.app.data.stories.SdkStorySource
import pw.komet.app.data.webapp.SdkWebAppSource
import pw.komet.app.frontend.chats.chat.HistorySource
import pw.komet.app.frontend.chats.chat.SdkHistorySource
import pw.komet.app.frontend.chats.search.SearchSource
import pw.komet.app.frontend.chats.search.SdkSearchSource
import pw.komet.app.frontend.chats.info.SharedContentSource
import pw.komet.app.frontend.chats.info.SdkSharedContent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.os.SystemClock
import android.util.Log
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.core.push.AppVisibility
import pw.komet.app.BuildConfig
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.Api
import pw.komet.app.core.coroutines.LoggedFailures
import pw.komet.app.backend.NetworkMonitor
import kotlinx.coroutines.launch
import pw.komet.app.data.media.PickedMediaStore
import android.content.Context
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.core.database.AccountEntity
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.push.LauncherBadge
import pw.komet.app.core.push.MessageNotifier
import pw.komet.app.core.work.OutboxWorker
import pw.komet.app.data.animoji.AnimojiRepository
import pw.komet.app.data.animoji.RecentAnimojiStore
import pw.komet.app.data.stickers.StickerRepository
import pw.komet.app.data.calls.CallRepository
import pw.komet.app.data.chats.ChatActionsRepository
import pw.komet.app.data.chats.ChatAdminRepository
import pw.komet.app.data.chats.ChatCreationRepository
import pw.komet.app.data.chats.FoldersRepository
import pw.komet.app.data.chats.ChatActivityRepository
import pw.komet.app.data.chats.ChatMembersRepository
import pw.komet.app.data.chats.ChatRepository
import pw.komet.app.data.chats.DraftRepository
import pw.komet.app.data.chats.HistoryGapStore
import pw.komet.app.data.chats.HistoryCatchUp
import pw.komet.app.data.chats.SdkCatchUp
import pw.komet.app.data.chats.LiveStreamRepository
import pw.komet.app.data.chats.MessageActionRepository
import pw.komet.app.data.chats.MessageSearchRepository
import pw.komet.app.data.chats.OutboxRepository
import pw.komet.app.data.chats.ScheduledRepository
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.crypto.ChatCryptoService
import pw.komet.app.data.crypto.EncryptedPhotos
import pw.komet.app.data.crypto.SdkE2eeTransport
import pw.komet.app.data.links.LinkResolver
import pw.komet.app.data.chats.PollRepository
import pw.komet.app.data.chats.SdkTranscriptionSource
import pw.komet.app.data.chats.TranscriptionRepository
import pw.komet.app.data.webapp.WebAppRepository
import pw.komet.app.data.profile.ProfileRepository
import pw.komet.app.data.profile.SessionsRepository
import pw.komet.app.data.profile.TwoFactorRepository
import pw.komet.app.data.profile.PrivacyRepository
import pw.komet.app.data.contacts.BlacklistRepository
import pw.komet.app.data.complaints.ComplaintRepository
import pw.komet.app.data.stories.StoriesRepository

/** Cancelled as a whole on logout, so no work of a previous account can outlive it. */
class AccountSession(
    private val context: Context,
    val accountId: Long,
    val database: KometDatabase,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("account-$accountId") + LoggedFailures)

    /** The SDK's calls: every repository asks the server through them. */
    private val sdk: SdkCalls = SdkRuntime.calls

    val contacts = ContactRepository(scope, accountId, database, source = SdkContactSource(sdk))
    val profile = ProfileRepository(scope, accountId, database, SdkProfile(sdk))
    val sessions = SessionsRepository(SdkSessionsSource(sdk))
    val twoFactor = TwoFactorRepository(SdkTwoFactor(sdk))
    val privacy = PrivacyRepository(accountId, database, source = SdkUserSettings(sdk))
    val calls = CallRepository(scope, accountId, contacts, source = SdkCallSource(sdk))
    internal val liveStreams = LiveStreamRepository(
        currentList = { sdk.run { chatsCurrentList() } },
        fetch = { id -> sdk.run { chatsGet(id) } },
    )
    val chats = ChatRepository(
        scope,
        accountId,
        contacts,
        database,
        source = SdkChatSource(sdk, liveStreams::applyPage),
        readMarks = SdkReadMarks(sdk),
        outbox = this::outbox,
    )
    val members = ChatMembersRepository(contacts, source = SdkChatMembers(sdk))
    val botInfo = BotInfoRepository(SdkBotInfoSource(sdk))
    val scheduled = ScheduledRepository(SdkScheduledSource(sdk))
    val comments = CommentRepository(scope, SdkComments(sdk, context))
    val drafts = DraftRepository(scope, accountId, database)
    val outbox: OutboxRepository = OutboxRepository(
        scope,
        accountId,
        database,
        chats,
        network = NetworkMonitor.available(context),
        wake = { OutboxWorker.schedule(context) },
        delivery = SdkOutboxDelivery(sdk, CacheUploadPreparation(context)),
    )
    val messageActions = MessageActionRepository(
        scope,
        accountId,
        database,
        chats,
        forwardSender = SdkForwardSender(sdk),
        source = SdkMessageActions(sdk, accountId),
    )
    val chatActions = ChatActionsRepository(accountId, database, chats, source = SdkChatActions(sdk))
    val chatCreation = ChatCreationRepository(chats, SdkChatCreation(sdk))
    val chatAdmin = ChatAdminRepository(accountId, chats, source = SdkChatAdmin(sdk))
    val folders = FoldersRepository(chats, source = SdkFolders(sdk))
    val blacklist = BlacklistRepository(contacts, source = SdkContactSource(sdk))
    val complaints = ComplaintRepository(
        source = SdkComplaints(sdk),
        storedOldest = { chatId -> database.messages().oldestTime(accountId, chatId) },
    )
    val activity = ChatActivityRepository(scope, accountId, send = SdkActivitySender(sdk))
    val messageSearch = MessageSearchRepository(SdkMessageSearch(sdk)) { chatId -> sdk.run { messagesSearchTouch(chatId) } }
    val historyGaps = HistoryGapStore(accountId, database)
    private val historyCatchUp = HistoryCatchUp(accountId, database, historyGaps, SdkCatchUp(sdk), outbox) { chats.openChatId }
    val animoji = AnimojiRepository(RecentAnimojiStore(context), source = SdkAnimoji(sdk))
    val stickers = StickerRepository(scope, source = SdkStickers(sdk))
    val links = LinkResolver(chats, source = SdkLinkSource(sdk))
    val polls = PollRepository(SdkPollSource(sdk))
    val transcriptions = TranscriptionRepository(scope, SdkTranscriptionSource(sdk))
    val stories = StoriesRepository(scope, accountId, database, source = SdkStorySource(sdk))
    val webApps = WebAppRepository(accountId, database, source = SdkWebAppSource(sdk))

    /** CHAT_HISTORY for an open chat, the search screen and a profile's shared content, on the same road. */
    val historySource: HistorySource = SdkHistorySource(sdk)
    val searchSource: SearchSource = SdkSearchSource(sdk)
    val sharedContentSource: SharedContentSource = SdkSharedContent(sdk)
    val crypto = ChatCryptoService(accountId, database)
        .also { it.e2ee.transport = SdkE2eeTransport(sdk, accountId, database, chats, messageActions) }
    val encryptedPhotos = EncryptedPhotos(scope, crypto)
    val notifier = MessageNotifier(context, scope, accountId, chats, contacts, crypto, privacy)

    private var observingPushes = false

    fun observePushes() {
        if (observingPushes) return
        observingPushes = true
        chats.observePushes()
        activity.observePushes()
        stickers.observePushes()
        stories.observePushes()
        transcriptions.observePushes()
        scope.launch(start = CoroutineStart.UNDISPATCHED) { SdkRuntime.signals.collect { liveStreams.onSignal(it) } }
        scope.launch { liveStreams.follow(Api.authorized) }
        scope.launch { historyCatchUp.follow(Api.authorized, chats.historyHeads) }
        scope.launch {
            combine(stories.state.map { it.storyAuthors() }.distinctUntilChanged(), Api.authorized) { authors, online ->
                authors.takeIf { online }
            }.filterNotNull().collectLatest { contacts.resolve(it - accountId) }
        }
        outbox.start()
        scope.launch(Dispatchers.IO) { PickedMediaStore.sweep(context, outbox.referencedFiles()) }
        notifier.start()
        LauncherBadge.follow(context, scope, chats.chats)
        followOtherDevices()
    }

    /**
     * What another device or someone else changed and the server pushes: the own profile (159), a
     * contact (131), a chat (135), settings (134). And on coming back to the app after a while the
     * own profile is asked afresh, since a connection kept open in the background sees no LOGIN —
     * the only other time it was read.
     */
    private fun followOtherDevices() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            Api.pushes.collect { push ->
                val payload = when (push) {
                    is ServerPush.ConfigChanged -> {
                        push.server?.let { server ->
                            surviving("mini app config") { webApps.applyDelta(push.generation, server) }
                        }
                        push.payload
                    }
                    is ServerPush.Unsupported -> push.payload
                    else -> return@collect
                }
                surviving("sync push ${push.rawOpcode}") {
                    if (BuildConfig.DEBUG && push.rawOpcode in SYNC_OPCODES) Log.d(SYNC_TAG, "push ${push.rawOpcode}")
                    when (push.rawOpcode) {
                        Opcode.NOTIF_PROFILE.wireValue -> profile.applyPush(payload)
                        Opcode.NOTIF_CONTACT.wireValue -> contacts.applyPush(payload)?.let { profile.applyContact(it) }
                        Opcode.NOTIF_CHAT.wireValue -> chats.applyChatPush(payload)
                        Opcode.NOTIF_CONFIG.wireValue -> {
                            chats.applyConfigPush(payload)
                            privacy.applyConfigPush(payload)
                        }
                    }
                }
            }
        }
        scope.launch {
            var hiddenSince = 0L
            AppVisibility.visible.collect { visible ->
                val now = SystemClock.elapsedRealtime()
                if (!visible) {
                    hiddenSince = now
                } else if (hiddenSince != 0L) {
                    val away = now - hiddenSince
                    hiddenSince = 0L
                    if (Api.authorized.value) {
                        if (away >= stories.config.value.contentRefreshSeconds * 1000L) scope.launch { stories.refresh() }
                        if (away >= REFRESH_AFTER_MILLIS) profile.load()
                    }
                }
            }
        }
    }

    /** Fills the in-memory mirrors from Room; true when there is a list to show offline. */
    suspend fun hydrate(): Boolean {
        if (database.accounts().account(accountId) == null) {
            database.accounts().upsert(
                AccountEntity(
                    id = accountId,
                    phone = null,
                    name = null,
                    avatarUrl = null,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
        contacts.hydrate()
        profile.hydrate()
        privacy.hydrate()
        webApps.hydrate()
        crypto.hydrate()
        stories.hydrate()
        return chats.hydrate()
    }

    /** Safe to call again after every reconnect. */
    suspend fun applyLogin(payload: LoginResponse) {
        chatAdmin.refreshChannelLinkSettings()
        payload.profile?.contact?.let { profile.applyContact(it) }
        profile.load()
        scope.launch { contacts.refreshAddressBook() }
        profile.applyServerConfig(payload.config.server)
        webApps.applyServerConfig(payload.config.server)
        stories.applyServerConfig(payload.config.server)
        scope.launch { stories.refresh() }
        chats.applyLoginSnapshot(payload)
        scope.launch { chatActions.moveArchiveToServer() }
        privacy.applyLogin(payload.config.user)
        notifier.catchUp(payload)
        calls.load()
    }

    private companion object {
        const val SYNC_TAG = "KometSync"
        const val REFRESH_AFTER_MILLIS = 60_000L
        val SYNC_OPCODES = setOf(
            Opcode.NOTIF_PROFILE.wireValue,
            Opcode.NOTIF_CONTACT.wireValue,
            Opcode.NOTIF_CHAT.wireValue,
            Opcode.NOTIF_CONFIG.wireValue,
        )
    }

    fun close() {
        notifier.cancelAll()
        LauncherBadge.clear(context)
        scope.cancel()
    }
}
