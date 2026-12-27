package com.port.coloros17lockbar.data

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable

data class MediaExtraAction(
    val title: String,
    val icon: Drawable?,
    val isFavoriteHint: Boolean = false,
    val isShuffleHint: Boolean = false,
    val onInvoke: (() -> Unit)? = null
)

sealed class CapsuleItem {
    abstract val id: String
    abstract val packageName: String
    abstract val title: String
    abstract val subtitle: String
    abstract val appIcon: Drawable?
    abstract val accentColor: Int
    abstract val contentIntent: PendingIntent?
    abstract val timestampMs: Long

    data class Media(
        override val id: String,
        override val packageName: String,
        override val title: String,
        override val subtitle: String,
        override val appIcon: Drawable?,
        override val accentColor: Int,
        override val contentIntent: PendingIntent?,
        override val timestampMs: Long,
        val albumArt: Bitmap?,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val isFavorite: Boolean = false,
        val isShuffleEnabled: Boolean = false,
        val canSeek: Boolean = true,
        val customActions: List<MediaExtraAction> = emptyList(),
        val onPlayPause: (() -> Unit)? = null,
        val onNext: (() -> Unit)? = null,
        val onPrev: (() -> Unit)? = null,
        val onSeek: ((Long) -> Unit)? = null,
        val onToggleFavorite: (() -> Unit)? = null,
        val onToggleShuffle: (() -> Unit)? = null
    ) : CapsuleItem() {
        val progress: Float
            get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

        fun safeArt(): Bitmap? = albumArt?.takeUnless { it.isRecycled }
    }

    data class Navigation(
        override val id: String,
        override val packageName: String,
        override val title: String,
        override val subtitle: String,
        override val appIcon: Drawable?,
        override val accentColor: Int,
        override val contentIntent: PendingIntent?,
        override val timestampMs: Long,
        val distanceText: String,
        val etaText: String,
        val maneuverIcon: Drawable?,
        val mapSnapshot: Bitmap?,
        val progressFraction: Float
    ) : CapsuleItem() {
        fun safeSnapshot(): Bitmap? = mapSnapshot?.takeUnless { it.isRecycled }
    }

    data class NotificationCard(
        override val id: String,
        override val packageName: String,
        override val title: String,
        override val subtitle: String,
        override val appIcon: Drawable?,
        override val accentColor: Int,
        override val contentIntent: PendingIntent?,
        override val timestampMs: Long,
        val appName: String,
        val count: Int = 1
    ) : CapsuleItem()
}
