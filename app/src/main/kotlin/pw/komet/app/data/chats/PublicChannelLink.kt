package pw.komet.app.data.chats

import pw.komet.app.backend.ApiError
import pw.komet.app.data.links.MaxLink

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

        fun initial(name: String, current: String): ChannelNameCheck = when {
            name.isEmpty() -> Empty
            name.equals(current, ignoreCase = true) -> Current
            !MaxLink.isPublicName(name) -> Invalid()
            else -> Checking
        }

        fun rejected(error: ApiError): ChannelNameCheck {
            if (error !is ApiError.Server) return Failed()
            val key = error.key.orEmpty().lowercase().replace('_', '.')
            val reason = error.serverMessage.takeIf { it.isNotBlank() }
            return when {
                taken.containsMatchIn(key) -> Taken(reason)
                invalid.containsMatchIn(key) -> Invalid(reason)
                else -> Failed(reason)
            }
        }

        private val taken = Regex("""(?:^|\.)(?:taken|busy|occupied|exists|used|in\.use|not\.unique|not\.available|unavailable)(?:\.|$)""")
        private val invalid = Regex("""(?:^|\.)(?:invalid|bad|reserved|forbidden|incorrect|too\.short|too\.long)(?:\.|$)""")
    }
}
