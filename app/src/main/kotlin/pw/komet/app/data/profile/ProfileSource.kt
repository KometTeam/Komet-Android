package pw.komet.app.data.profile

import kolibri.sdk.ProfileDeletionTime
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkLogin
import java.io.File

/** The account's own profile on the server; each write answers with the profile after it. Failures are thrown. */
interface ProfileSource {
    /** The account as the server holds it now. */
    suspend fun own(accountId: Long): ContactPayload?

    suspend fun update(firstName: String, lastName: String?, description: String): ContactPayload

    /** [picture] is the prepared JPEG. */
    suspend fun setPhoto(picture: File): ContactPayload

    suspend fun removePhoto(accountId: Long, photoId: Long): ContactPayload

    suspend fun deletionTime(): Long

    /**
     * Asks the server to delete the account later, or ([delete] false) not to; the answer is when,
     * in ms, 0 once withdrawn. The caller asks the user first.
     */
    suspend fun setDeletion(delete: Boolean): Long
}

/**
 * The same through the SDK: `clientEditProfile`, `clientSetProfileAvatar` (which uploads the
 * file itself) and `clientDeleteProfilePhoto`, whose answer names only the photo, so the profile
 * is read again after it.
 */
class SdkProfile(private val sdk: SdkCalls) : ProfileSource {
    override suspend fun own(accountId: Long): ContactPayload? = SdkLogin.contactPayload(sdk.run { usersGet(accountId) })

    override suspend fun update(firstName: String, lastName: String?, description: String): ContactPayload {
        val input = buildJsonObject {
            put("first_name", firstName)
            lastName?.let { put("last_name", it) }
            put("description", description)
        }.toString()
        return SdkLogin.contactPayload(sdk.run { clientEditProfile(input) })
    }

    override suspend fun setPhoto(picture: File): ContactPayload =
        SdkLogin.contactPayload(sdk.run { clientSetProfileAvatar(picture.absolutePath) })

    override suspend fun removePhoto(accountId: Long, photoId: Long): ContactPayload {
        sdk.run { clientDeleteProfilePhoto(photoId) }
        return own(accountId) ?: throw ApiException(ApiError.MalformedResponse)
    }

    override suspend fun deletionTime(): Long = profileDeletionTime(sdk.run { clientProfileDeletionTime() })

    override suspend fun setDeletion(delete: Boolean): Long {
        val answer = if (delete) sdk.run { clientRequestAccountDeletion() } else sdk.run { clientCancelAccountDeletion() }
        return answer.timestamp.toLongOrNull() ?: throw ApiException(ApiError.MalformedResponse)
    }
}

internal fun profileDeletionTime(answer: ProfileDeletionTime): Long {
    val timestamp = answer.timestamp ?: return 0L
    return timestamp.toLongOrNull()?.takeIf { it >= 0L } ?: throw ApiException(ApiError.MalformedResponse)
}
