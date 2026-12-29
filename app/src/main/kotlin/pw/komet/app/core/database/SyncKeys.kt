package pw.komet.app.core.database

object SyncKeys {
    const val CHAT_MARKER = "chat_marker"
    const val HISTORY_CURSOR_PREFIX = "history_catch_up:"
    fun historyCursor(chatId: Long) = "$HISTORY_CURSOR_PREFIX$chatId"
    const val FOLDERS = "folders"
    const val FOLDERS_ORDER = "folders_order"
    const val ADDRESS_BOOK_LOADED = "address_book_loaded"
    const val PRIVACY = "privacy_user"
    const val PRIVACY_OVERRIDES = "privacy_overrides"
    const val PROFILE_INVITE_LINK = "profile_invite_link"
    const val PROFILE_DELETION = "profile_delete_at"
    const val ARCHIVE_ON_SERVER = "archive_on_server"
    fun nonContactBarHidden(chatId: Long) = "non_contact_bar_hidden:$chatId"
}

suspend fun SyncStateDao.put(accountId: Long, key: String, value: String) =
    put(SyncStateEntity(accountId, key, value))
