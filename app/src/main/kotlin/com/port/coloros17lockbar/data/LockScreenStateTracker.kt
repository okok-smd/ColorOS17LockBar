package com.port.coloros17lockbar.data

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

class LockScreenStateTracker(private val context: Context) {

    interface Listener {
        fun onItemsChanged(items: List<CapsuleItem>)
    }

    private data class PackageNotifEntry(
        val key: String,
        val packageName: String,
        val appName: String,
        val title: String,
        val text: String,
        val appIcon: Drawable?,
        val accentColor: Int,
        val contentIntent: android.app.PendingIntent?,
        val postTime: Long
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    private var activeMediaItem: CapsuleItem.Media? = null
    private var activeMediaNotifKey: String? = null
    private var lastArtSignature: Int = 0
    private var cachedDominantColor: Int = Color.parseColor("#8A6E5A")

    private val navigationItems = LinkedHashMap<String, CapsuleItem.Navigation>()
    private val notifsByPackage = LinkedHashMap<String, LinkedHashMap<String, PackageNotifEntry>>()

    private var activeController: MediaController? = null
    private var mediaSessionManager: MediaSessionManager? = null
    private var sessionsListenerRegistered = false
    private var localShuffleState = false

    private val appIconCache = LinkedHashMap<String, Drawable?>(32, 0.75f, true)

    private val navigationPackages = setOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.autonavi.minimap",
        "com.baidu.BaiduMap",
        "com.huawei.maps.app",
        "com.hihonor.maps",
        "com.sygic.aura"
    )

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        val preferred = list?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: list?.firstOrNull()
        if (preferred != null) {
            bindMediaController(preferred)
        } else if (activeMediaNotifKey == null) {
            bindMediaController(null)
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            val ctrl = activeController
            val current = activeMediaItem
            if (ctrl != null && current != null && current.isPlaying) {
                val interpolatedPos = computeLivePosition(ctrl.playbackState, current.durationMs)
                if (abs(interpolatedPos - current.positionMs) >= 400L) {
                    activeMediaItem = current.copy(positionMs = interpolatedPos)
                    notifyChanged()
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshMediaFromController()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshMediaFromController()
        override fun onSessionDestroyed() {
            activeMediaNotifKey = null
            bindMediaController(null)
        }
    }

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
        listener.onItemsChanged(buildOrderedList())
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun startMediaObserver() {
        runCatching {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            mediaSessionManager = msm
            if (!sessionsListenerRegistered) {
                msm.addOnActiveSessionsChangedListener(sessionsChangedListener, null, mainHandler)
                sessionsListenerRegistered = true
            }
            val sessions = msm.getActiveSessions(null)
            sessionsChangedListener.onActiveSessionsChanged(sessions)
        }
    }

    fun stopMediaObserver() {
        mainHandler.removeCallbacks(progressTicker)
        if (sessionsListenerRegistered) {
            runCatching { mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
            sessionsListenerRegistered = false
        }
        runCatching { activeController?.unregisterCallback(controllerCallback) }
        activeController = null
    }

    fun bindMediaController(controller: MediaController?) {
        if (activeController?.sessionToken == controller?.sessionToken) {
            if (controller != null) refreshMediaFromController()
            return
        }
        runCatching { activeController?.unregisterCallback(controllerCallback) }
        mainHandler.removeCallbacks(progressTicker)
        activeController = controller
        if (controller != null) {
            runCatching { controller.registerCallback(controllerCallback, mainHandler) }
            refreshMediaFromController()
        } else {
            activeMediaItem = null
            lastArtSignature = 0
            notifyChanged()
        }
    }

    private fun refreshMediaFromController() {
        val ctrl = activeController ?: return
        val meta = ctrl.metadata
        val state = ctrl.playbackState
        val pbState = state?.state ?: PlaybackState.STATE_NONE
        val isPlaying = pbState == PlaybackState.STATE_PLAYING || pbState == PlaybackState.STATE_BUFFERING

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: activeMediaItem?.title
            ?: return
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""

        val rawArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: activeMediaItem?.safeArt()
        val art = rawArt?.takeUnless { it.isRecycled }

        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L)
            ?: activeMediaItem?.durationMs
            ?: 0L
        val position = computeLivePosition(state, duration)

        val artSig = if (art != null) (art.width * 31 + art.height * 17 + title.hashCode()) else title.hashCode()
        if (artSig != lastArtSignature) {
            lastArtSignature = artSig
            cachedDominantColor = extractDominantColor(art, cachedDominantColor)
        }

        val actions = state?.actions ?: 0L
        val canSeek = (actions and PlaybackState.ACTION_SEEK_TO) != 0L || duration > 0L

        val customActions = state?.customActions.orEmpty().map { ca ->
            val nameLower = ca.name?.toString()?.lowercase().orEmpty()
            val iconDrawable = runCatching {
                val res = context.packageManager.getResourcesForApplication(ctrl.packageName)
                res.getDrawable(ca.icon, context.theme)
            }.getOrNull()
            MediaExtraAction(
                title = ca.name?.toString().orEmpty(),
                icon = iconDrawable,
                isFavoriteHint = nameLower.contains("like") || nameLower.contains("fav") ||
                    nameLower.contains("heart") || nameLower.contains("love") || nameLower.contains("me gusta"),
                isShuffleHint = nameLower.contains("shuffle") || nameLower.contains("aleator"),
                onInvoke = { runCatching { ctrl.transportControls.sendCustomAction(ca, ca.extras) } }
            )
        }

        val favAction = customActions.firstOrNull { it.isFavoriteHint }
        val shuffleAction = customActions.firstOrNull { it.isShuffleHint }
        val ratingObj = meta?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        val isFav = ratingObj?.hasHeart() == true

        activeMediaItem = CapsuleItem.Media(
            id = "media_${ctrl.packageName}",
            packageName = ctrl.packageName,
            title = title,
            subtitle = artist,
            appIcon = getCachedAppIcon(ctrl.packageName),
            accentColor = cachedDominantColor,
            contentIntent = ctrl.sessionActivity,
            timestampMs = System.currentTimeMillis(),
            albumArt = art,
            isPlaying = isPlaying,
            positionMs = position,
            durationMs = duration,
            isFavorite = isFav,
            isShuffleEnabled = localShuffleState,
            canSeek = canSeek,
            customActions = customActions,
            onPlayPause = {
                runCatching {
                    val curPlaying = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
                    if (curPlaying) ctrl.transportControls.pause() else ctrl.transportControls.play()
                }
            },
            onNext = { runCatching { ctrl.transportControls.skipToNext() } },
            onPrev = { runCatching { ctrl.transportControls.skipToPrevious() } },
            onSeek = { targetMs ->
                runCatching { ctrl.transportControls.seekTo(targetMs.coerceIn(0L, duration.coerceAtLeast(targetMs))) }
                activeMediaItem = activeMediaItem?.copy(positionMs = targetMs)
                notifyChanged()
            },
            onToggleFavorite = {
                if (favAction != null) {
                    favAction.onInvoke?.invoke()
                } else {
                    val nextFav = !(activeMediaItem?.isFavorite ?: false)
                    runCatching { ctrl.transportControls.setRating(Rating.newHeartRating(nextFav)) }
                    activeMediaItem = activeMediaItem?.copy(isFavorite = nextFav)
                    notifyChanged()
                }
            },
            onToggleShuffle = {
                shuffleAction?.onInvoke?.invoke()
                localShuffleState = !localShuffleState
                activeMediaItem = activeMediaItem?.copy(isShuffleEnabled = localShuffleState)
                notifyChanged()
            }
        )

        mainHandler.removeCallbacks(progressTicker)
        if (isPlaying && duration > 0L) {
            mainHandler.postDelayed(progressTicker, 1000L)
        }
        notifyChanged()
    }

    private fun computeLivePosition(state: PlaybackState?, durationMs: Long): Long {
        if (state == null) return 0L
        var pos = state.position.coerceAtLeast(0L)
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
            val delta = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
            if (delta > 0L) pos += (delta * state.playbackSpeed).toLong()
        }
        return if (durationMs > 0L) pos.coerceIn(0L, durationMs) else pos
    }

    fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras ?: return
        if (extras.getString(Notification.EXTRA_TEMPLATE) == "android.app.Notification\$MediaStyle") {
            val token = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
            }
            if (token != null) {
                activeMediaNotifKey = sbn.key
                runCatching { bindMediaController(MediaController(context, token)) }
            }
            return
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        val pkg = sbn.packageName
        val appIcon = getCachedAppIcon(pkg)
        val appName = runCatching {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg)

        if (isNavigationNotification(pkg, n)) {
            val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val maxP = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val curP = extras.getInt(Notification.EXTRA_PROGRESS, 0)
            val frac = if (maxP > 0) (curP.toFloat() / maxP).coerceIn(0f, 1f) else 0.42f
            val largeIcon = runCatching {
                @Suppress("DEPRECATION")
                n.largeIcon
            }.getOrNull()?.takeUnless { it.isRecycled }
            navigationItems[sbn.key] = CapsuleItem.Navigation(
                id = sbn.key,
                packageName = pkg,
                title = title.ifEmpty { appName },
                subtitle = text.ifEmpty { sub },
                appIcon = appIcon,
                accentColor = Color.parseColor("#60A5FA"),
                contentIntent = n.contentIntent,
                timestampMs = sbn.postTime,
                distanceText = sub,
                etaText = text,
                maneuverIcon = appIcon,
                mapSnapshot = largeIcon,
                progressFraction = frac
            )
        } else {
            val pkgMap = notifsByPackage.getOrPut(pkg) { LinkedHashMap() }
            pkgMap[sbn.key] = PackageNotifEntry(
                key = sbn.key,
                packageName = pkg,
                appName = appName,
                title = title,
                text = text,
                appIcon = appIcon,
                accentColor = if (n.color != 0) n.color else Color.parseColor("#34D399"),
                contentIntent = n.contentIntent,
                postTime = sbn.postTime
            )
        }
        notifyChanged()
    }

    fun onNotificationRemoved(key: String, packageName: String?) {
        var changed = false
        if (key == activeMediaNotifKey) {
            activeMediaNotifKey = null
            if (activeController?.playbackState?.state != PlaybackState.STATE_PLAYING) {
                bindMediaController(null)
            }
        }
        if (navigationItems.remove(key) != null) changed = true
        if (packageName != null) {
            val pkgMap = notifsByPackage[packageName]
            if (pkgMap != null && pkgMap.remove(key) != null) {
                if (pkgMap.isEmpty()) notifsByPackage.remove(packageName)
                changed = true
            }
        }
        if (changed) notifyChanged()
    }

    private fun isNavigationNotification(pkg: String, n: Notification): Boolean {
        if (pkg in navigationPackages) return (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (n.category == Notification.CATEGORY_NAVIGATION) return true
        return Build.VERSION.SDK_INT >= 36 && n.extras?.containsKey("android.progressSegments") == true
    }

    private fun buildOrderedList(): List<CapsuleItem> {
        val out = ArrayList<CapsuleItem>(8)
        activeMediaItem?.let(out::add)
        out.addAll(navigationItems.values.sortedByDescending { it.timestampMs })
        val cards = notifsByPackage.values.mapNotNull { pkgMap ->
            val latest = pkgMap.values.maxByOrNull { it.postTime } ?: return@mapNotNull null
            CapsuleItem.NotificationCard(
                id = latest.packageName,
                packageName = latest.packageName,
                title = latest.appName,
                subtitle = if (latest.title.isNotEmpty()) "${latest.title}: ${latest.text}" else latest.text,
                appIcon = latest.appIcon,
                accentColor = latest.accentColor,
                contentIntent = latest.contentIntent,
                timestampMs = latest.postTime,
                appName = latest.appName,
                count = pkgMap.size
            )
        }.sortedByDescending { it.timestampMs }
        out.addAll(cards)
        return out
    }

    private fun notifyChanged() {
        val snapshot = buildOrderedList()
        mainHandler.post { listeners.forEach { it.onItemsChanged(snapshot) } }
    }

    private fun getCachedAppIcon(pkg: String): Drawable? {
        if (appIconCache.containsKey(pkg)) return appIconCache[pkg]
        val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
        if (appIconCache.size >= 40) {
            appIconCache.keys.firstOrNull()?.let { appIconCache.remove(it) }
        }
        appIconCache[pkg] = icon
        return icon
    }

    private fun extractDominantColor(bitmap: Bitmap?, fallback: Int): Int {
        if (bitmap == null || bitmap.isRecycled) return fallback
        return runCatching {
            val scaled = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            for (x in 0 until scaled.width) {
                for (y in 0 until scaled.height) {
                    val p = scaled.getPixel(x, y)
                    if (Color.alpha(p) > 128) {
                        r += Color.red(p); g += Color.green(p); b += Color.blue(p); n++
                    }
                }
            }
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
            if (n == 0L) fallback else Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }.getOrDefault(fallback)
    }
}
