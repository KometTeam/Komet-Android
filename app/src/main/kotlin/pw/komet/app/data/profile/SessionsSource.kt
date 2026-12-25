package pw.komet.app.data.profile

import kotlinx.coroutines.delay
import pw.komet.app.backend.sdk.SdkCalls

/** Where the account is signed in and what is done to it; failures are thrown as `ApiException`. */
interface SessionsSource {
    suspend fun list(): List<AccountSessionInfo>

    suspend fun closeOthers()

    suspend fun approveQrLogin(link: String)
}

/** The SDK's typed operations. The ping before an approval waits for the SDK to offer one. */
class SdkSessionsSource(private val sdk: SdkCalls) : SessionsSource {
    override suspend fun list(): List<AccountSessionInfo> =
        sdk.run { clientListSessions() }.sessions.map {
            AccountSessionInfo(
                client = it.client.orEmpty(),
                info = it.info.orEmpty(),
                location = it.location.orEmpty(),
                current = it.current ?: false,
                time = it.time?.toLongOrNull() ?: 0L,
            )
        }

    override suspend fun closeOthers() {
        sdk.run { clientCloseOtherSessions() }
    }

    /** The original's order, which the server insists on: a ping (interactive in front), the sessions, a pause, the approval. */
    override suspend fun approveQrLogin(link: String) {
        sdk.run { clientPing(QR_PING_MILLIS) }
        list()
        delay(QR_SETTLE_MILLIS)
        sdk.run { authApproveQr(link) }
    }
}

private const val QR_SETTLE_MILLIS = 300L
private const val QR_PING_MILLIS = 10_000L
