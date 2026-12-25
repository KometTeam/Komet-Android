package pw.komet.app.data.profile

/** One place the account is signed in; [client] is the app, [info] the device. */
data class AccountSessionInfo(
    val client: String,
    val info: String,
    val location: String,
    val current: Boolean,
    val time: Long,
)

/**
 * The original's `SessionsModule`: SESSIONS_INFO (96) lists the account's sessions, the
 * current one first, and SESSIONS_CLOSE (97) ends every one but this. The server has no request
 * that ends a single other session.
 */
class SessionsRepository(private val source: SessionsSource) {
    suspend fun list(): List<AccountSessionInfo> =
        source.list().sortedWith(compareByDescending<AccountSessionInfo> { it.current }.thenByDescending { it.time })

    suspend fun closeOthers() = source.closeOthers()

    /**
     * Lets a web or desktop sign-in through, the original's `authorizeWebQrLogin`: an interactive
     * ping and SESSIONS_INFO first, then AUTH_QR_APPROVE (290) with what the QR held — the server
     * refuses the approval otherwise, as the original notes.
     */
    suspend fun approveQrLogin(qrLink: String) {
        val link = qrLink.trim()
        require(link.isNotEmpty())
        source.approveQrLogin(link)
    }
}
