package pw.komet.app.data.calls

import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.data.links.MaxLink

internal suspend fun createCallLink(sdk: SdkCalls): String? =
    MaxLink.callUrl(sdk.run { callsCreateLink() }.joinLink)
