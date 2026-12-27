package pw.komet.app.data.calls

import pw.komet.app.backend.sdk.SdkCalls

/** Where the call history comes from, newest first; failures are thrown as `ApiException`. */
interface CallSource {
    suspend fun history(accountId: Long): List<CallEntry>
    suspend fun deleteHistory(historyIds: List<Long>): Boolean
    suspend fun clearHistory(): Boolean
}

/** The SDK's call history, a different request (163) with rows of its own; asked whole each time. */
class SdkCallSource(private val sdk: SdkCalls) : CallSource {
    override suspend fun history(accountId: Long): List<CallEntry> =
        CallHistoryParser.parseHistory(sdk.run { callsHistory(0) }.items, accountId)

    override suspend fun deleteHistory(historyIds: List<Long>): Boolean =
        sdk.run { callsDeleteHistory(historyIds.toLongArray()) }.accepted

    override suspend fun clearHistory(): Boolean =
        sdk.run { callsClearHistory() }.accepted
}
