package pw.komet.app.data.stories

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Whose stories they are: a person (0), a chat (1) or a channel (2). */
data class StoryOwner(val ownerId: Long, val type: Int = USER) {
    val isUser: Boolean get() = type == USER

    companion object {
        const val USER = 0
    }
}

/** The account's reaction to a story; 0 is an emoji, 1 a sticker. */
data class StoryReaction(val id: String, val reactionType: Int = 0)

/** A transparent link over a sticker already drawn in the media. Coordinates use the whole story card. */
data class StoryLinkLayer(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val rotation: Float,
    val url: String,
    val checkResult: Int,
) {
    val blocked: Boolean get() = checkResult and 1 != 0
    val trusted: Boolean get() = !blocked && checkResult and 2 != 0

    fun contains(touchX: Float, touchY: Float, cardWidth: Int, cardHeight: Int): Boolean {
        val dx = touchX - x.toDouble() * cardWidth
        val dy = touchY - y.toDouble() * cardHeight
        val angle = Math.toRadians(rotation.toDouble())
        val cosine = cos(angle)
        val sine = sin(angle)
        return abs(dx * cosine + dy * sine) <= width.toDouble() * cardWidth / 2 &&
            abs(dy * cosine - dx * sine) <= height.toDouble() * cardHeight / 2
    }
}

sealed interface StoryMedia {
    val width: Int
    val height: Int
    val preview: ByteArray?

    data class Photo(
        val url: String?,
        override val width: Int,
        override val height: Int,
        override val preview: ByteArray?,
    ) : StoryMedia

    data class Video(
        val url: String?,
        val thumbnailUrl: String?,
        val durationMs: Long,
        override val width: Int,
        override val height: Int,
        override val preview: ByteArray?,
    ) : StoryMedia

    /** A kind this build cannot show, which asks to update the app. */
    data class Unsupported(override val width: Int = 0, override val height: Int = 0, override val preview: ByteArray? = null) : StoryMedia
}

/**
 * One story. `settings` are MAX's bits of what the author forbids: reactions 4, replies 8, opening
 * the profile 16, hiding the author 32, saving 64, reporting 128 (`ssj.c(settings, bit)`).
 */
data class Story(
    val id: Long,
    val owner: StoryOwner,
    val settings: Int = 0,
    val time: Long = 0,
    val expiration: Long = 0,
    val media: StoryMedia = StoryMedia.Unsupported(),
    val reaction: StoryReaction? = null,
    val viewsCount: Int? = null,
    val reactionsCount: Int? = null,
    val blacklistIds: List<Long>? = null,
    val clientId: Long? = null,
    val linkLayers: List<StoryLinkLayer> = emptyList(),
) {
    private fun allows(bit: Int) = settings and bit == 0

    val allowsReactions: Boolean get() = allows(REACTIONS_OFF)
    val allowsReplies: Boolean get() = owner.isUser && allows(REPLIES_OFF)
    val allowsProfile: Boolean get() = owner.isUser && allows(PROFILE_OFF)
    val allowsHidingAuthor: Boolean get() = owner.isUser && allows(HIDE_AUTHOR_OFF)
    val allowsSaving: Boolean get() = allows(SAVING_OFF)
    val allowsComplaints: Boolean get() = allows(COMPLAINTS_OFF)

    /** When it stops being shown, in ms; 0 when the server did not say. */
    val expiresAt: Long get() = if (time <= 0 || expiration <= 0) 0 else time + expiration

    fun expiredAt(now: Long): Boolean = expiresAt != 0L && now >= expiresAt

    companion object {
        const val REACTIONS_OFF = 4
        const val REPLIES_OFF = 8
        const val PROFILE_OFF = 16
        const val HIDE_AUTHOR_OFF = 32
        const val SAVING_OFF = 64
        const val COMPLAINTS_OFF = 128
    }
}

/** An owner's ring: how many stories there are and how many of them the account has seen. */
data class StoryPreview(
    val owner: StoryOwner,
    val updateTime: Long = 0,
    val totalCount: Int = 0,
    val readCount: Int = 0,
    val lastStoryExpirationTime: Long = 0,
) {
    val isEmpty: Boolean get() = totalCount <= 0
    val unreadCount: Int get() = (totalCount - readCount).coerceAtLeast(0)
    val hasUnread: Boolean get() = unreadCount > 0

    fun expiredAt(now: Long): Boolean = lastStoryExpirationTime in 1..now
}

/**
 * The stories settings (LOGIN's `config.server` `stories-config`), with MAX's defaults: a photo
 * is shown 8 s, the feed and stories are asked again after 300 s.
 */
data class StoriesConfig(
    val photoDurationSeconds: Int = 8,
    val contentRefreshSeconds: Int = 300,
    val maxStories: Int = 30,
    val blacklistEnabled: Boolean = false,
    val maxBlacklistSize: Int = 50,
    val trimLimitSeconds: Int = 180,
    val pickLimitSeconds: Int = 900,
    val linkLimit: Int = 1,
)

/** The prepared picture or video a story is published from; the SDK uploads it. */
data class StoryUpload(val path: String, val video: Boolean)
