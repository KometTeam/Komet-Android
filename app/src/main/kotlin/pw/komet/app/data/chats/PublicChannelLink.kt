package pw.komet.app.data.chats

import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.data.links.MaxLink

data class ChannelLinkRules(
    val typeEditable: Boolean,
    val namePrefix: String?,
    val checkDebounceMs: Long,
) {
    fun editableBy(rights: ChatAdminRights) = typeEditable && rights.canEditChannelLink

    companion object {
        fun from(typeEditable: Boolean, namePrefix: String?, checkDebounceMs: String) = ChannelLinkRules(
            typeEditable,
            namePrefix?.takeUnless { it.isBlank() },
            checkDebounceMs.toLongOrNull()?.takeIf { it >= 0L } ?: 300L,
        )
    }
}

internal sealed interface ChannelLinkChange {
    data object Saved : ChannelLinkChange
    data object Taken : ChannelLinkChange
    data class Failed(val error: ApiError) : ChannelLinkChange
    data class Unconfirmed(val reloaded: Boolean) : ChannelLinkChange

    companion object {
        suspend fun apply(
            chatId: Long,
            name: String?,
            previousLink: String?,
            write: suspend () -> ChatPayload?,
            reload: suspend () -> ChatPayload?,
            store: suspend (ChatPayload) -> Unit,
        ): ChannelLinkChange {
            val receipt = try {
                write()
            } catch (failure: ApiException) {
                if (!failure.unknownDelivery) {
                    val error = failure.error
                    return if (error is ApiError.Server && error.key == "link.not.available") Taken else Failed(error)
                }
                null
            }
            if (receipt != null && receipt.resolvedIdOrNull == chatId && receipt.confirms(name, previousLink)) {
                store(receipt)
                return Saved
            }
            val fresh = reload()?.takeIf { it.resolvedIdOrNull == chatId }
            if (fresh != null) store(fresh)
            return if (fresh != null && fresh.confirms(name, previousLink)) Saved else Unconfirmed(fresh != null)
        }

        private fun ChatPayload.confirms(name: String?, previousLink: String?): Boolean = when {
            type != "CHANNEL" || status != "ACTIVE" -> false
            link.isNullOrBlank() -> false
            name == null -> access == "PRIVATE" && link != previousLink
            else -> access == "PUBLIC" && ChannelNameCheck.currentName(link).equals(name, ignoreCase = true)
        }
    }
}

enum class PublicChannelEligibility {
    Allowed, DigitalIdRequired, TooManyPublicChannels, Failed;

    companion object {
        fun fromStatus(status: String) = when (status) {
            "allowed" -> Allowed
            "digital_id_required" -> DigitalIdRequired
            "too_many_public_channels" -> TooManyPublicChannels
            else -> Failed
        }
    }
}

sealed interface ChannelNameCheck {
    data object Empty : ChannelNameCheck
    data object Current : ChannelNameCheck
    data object Checking : ChannelNameCheck
    data object Available : ChannelNameCheck
    data class MissingPrefix(val prefix: String) : ChannelNameCheck
    data class Taken(val reason: String?) : ChannelNameCheck
    data class Invalid(val reason: String? = null) : ChannelNameCheck
    data class Failed(val reason: String? = null) : ChannelNameCheck

    companion object {
        fun currentName(link: String?): String {
            if (link == null) return ""
            val parsed = MaxLink.parse(link) as? MaxLink.Content
            return when {
                parsed?.kind == MaxLink.Kind.Public -> parsed.baseUrl.substringAfterLast('/')
                MaxLink.isPublicName(link) -> link
                else -> ""
            }
        }

        fun initial(name: String, current: String, prefix: String? = null): ChannelNameCheck = when {
            name.isNotEmpty() && name.equals(current, ignoreCase = true) -> Current
            prefix != null && !name.startsWith(prefix) -> MissingPrefix(prefix)
            name.isEmpty() || name == prefix -> Empty
            !MaxLink.isPublicName(name) -> Invalid()
            else -> Checking
        }

        fun rejected(error: ApiError): ChannelNameCheck {
            if (error !is ApiError.Server) return Failed()
            val key = error.key.orEmpty().lowercase().replace('_', '.')
            val reason = error.serverMessage.takeIf { it.isNotBlank() }
            return when {
                key == "link.not.available" -> Taken(null)
                taken.containsMatchIn(key) -> Taken(reason)
                invalid.containsMatchIn(key) -> Invalid(reason)
                else -> Failed(reason)
            }
        }

        private val taken = Regex("""(?:^|\.)(?:taken|busy|occupied|exists|used|in\.use|not\.unique|not\.available|unavailable)(?:\.|$)""")
        private val invalid = Regex("""(?:^|\.)(?:invalid|bad|reserved|forbidden|incorrect|too\.short|too\.long)(?:\.|$)""")
    }
}
