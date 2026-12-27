package com.port.coloros17lockbar.config

import android.content.SharedPreferences
import io.github.libxposed.api.XposedModule

enum class LockLayoutMode(val key: String) {
    CAPSULE("capsule"),
    STACK("stack"),
    LIST("list");

    companion object {
        fun fromKey(key: String?): LockLayoutMode =
            entries.firstOrNull { it.key == key } ?: CAPSULE
    }
}

enum class MagicOsMediaMode(val key: String) {
    COLLAPSE_TO_CAPSULE("collapse_to_capsule"),
    COEXIST_WITH_NATIVE("coexist_with_native");

    companion object {
        fun fromKey(key: String?): MagicOsMediaMode =
            entries.firstOrNull { it.key == key } ?: COLLAPSE_TO_CAPSULE
    }
}

data class LockBarConfig(
    val enabled: Boolean = true,
    val layoutMode: LockLayoutMode = LockLayoutMode.CAPSULE,
    val magicOsMediaMode: MagicOsMediaMode = MagicOsMediaMode.COLLAPSE_TO_CAPSULE,
    val useOfficialLiquidGlass: Boolean = true,
    val followSystemGlassSettings: Boolean = true,
    val transparencyLevel: Float = -1f, // -1f = MagicOS 11 system slider default
    val blurRadiusPx: Float = 52f,
    val transitionBlurRadiusPx: Float = 38f,
    val glassOpacity: Int = 112,
    val bottomMarginDp: Int = 26,
    val udfpsClearanceDp: Int = 0,
    val capsuleHeightDp: Int = 52,
    val sideMarginDp: Int = 82,
    val maxVisibleStackCards: Int = 3,
    val luminousGlowEnabled: Boolean = true,
    val chasingLightProgressEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val immersiveMediaBackdrop: Boolean = true,
    val immersiveNavBackdrop: Boolean = true,
    val hideOnAod: Boolean = true,
    val debugLogs: Boolean = false
)

object ModulePrefs {
    const val PREFS_NAME = "coloros17_lockbar_prefs"

    const val KEY_ENABLED = "enabled"
    const val KEY_LAYOUT_MODE = "layout_mode"
    const val KEY_MAGICOS_MEDIA_MODE = "magicos_media_mode"
    const val KEY_OFFICIAL_LIQUID_GLASS = "official_liquid_glass"
    const val KEY_FOLLOW_SYSTEM_GLASS = "follow_system_glass"
    const val KEY_TRANSPARENCY_LEVEL = "transparency_level"
    const val KEY_BLUR_RADIUS = "blur_radius"
    const val KEY_TRANSITION_BLUR = "transition_blur"
    const val KEY_GLASS_OPACITY = "glass_opacity"
    const val KEY_BOTTOM_MARGIN_DP = "bottom_margin_dp"
    const val KEY_UDFPS_CLEARANCE_DP = "udfps_clearance_dp"
    const val KEY_SIDE_MARGIN_DP = "side_margin_dp"
    const val KEY_LUMINOUS_GLOW = "luminous_glow"
    const val KEY_CHASING_LIGHT = "chasing_light"
    const val KEY_HAPTICS = "haptics"
    const val KEY_IMMERSIVE_MEDIA = "immersive_media"
    const val KEY_IMMERSIVE_NAV = "immersive_nav"
    const val KEY_HIDE_ON_AOD = "hide_on_aod"

    @Volatile
    var current: LockBarConfig = LockBarConfig()
        private set

    fun readFrom(prefs: SharedPreferences?): LockBarConfig {
        if (prefs == null) return current
        val tRaw = prefs.getInt(KEY_TRANSPARENCY_LEVEL, -1)
        val cfg = LockBarConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            layoutMode = LockLayoutMode.fromKey(prefs.getString(KEY_LAYOUT_MODE, LockLayoutMode.CAPSULE.key)),
            magicOsMediaMode = MagicOsMediaMode.fromKey(
                prefs.getString(KEY_MAGICOS_MEDIA_MODE, MagicOsMediaMode.COLLAPSE_TO_CAPSULE.key)
            ),
            useOfficialLiquidGlass = prefs.getBoolean(KEY_OFFICIAL_LIQUID_GLASS, true),
            followSystemGlassSettings = prefs.getBoolean(KEY_FOLLOW_SYSTEM_GLASS, true),
            transparencyLevel = if (tRaw < 0) -1f else (tRaw / 100f).coerceIn(0f, 1f),
            blurRadiusPx = prefs.getInt(KEY_BLUR_RADIUS, 52).toFloat().coerceIn(12f, 120f),
            transitionBlurRadiusPx = prefs.getInt(KEY_TRANSITION_BLUR, 38).toFloat().coerceIn(0f, 80f),
            glassOpacity = prefs.getInt(KEY_GLASS_OPACITY, 112).coerceIn(40, 210),
            bottomMarginDp = prefs.getInt(KEY_BOTTOM_MARGIN_DP, 26).coerceIn(10, 120),
            udfpsClearanceDp = prefs.getInt(KEY_UDFPS_CLEARANCE_DP, 0).coerceIn(0, 160),
            sideMarginDp = prefs.getInt(KEY_SIDE_MARGIN_DP, 82).coerceIn(64, 112),
            luminousGlowEnabled = prefs.getBoolean(KEY_LUMINOUS_GLOW, true),
            chasingLightProgressEnabled = prefs.getBoolean(KEY_CHASING_LIGHT, true),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            immersiveMediaBackdrop = prefs.getBoolean(KEY_IMMERSIVE_MEDIA, true),
            immersiveNavBackdrop = prefs.getBoolean(KEY_IMMERSIVE_NAV, true),
            hideOnAod = prefs.getBoolean(KEY_HIDE_ON_AOD, true)
        )
        current = cfg
        return cfg
    }

    private var listenerRef: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun attachRemotePrefs(module: XposedModule, onChanged: (LockBarConfig) -> Unit) {
        runCatching {
            val prefs = module.getRemotePreferences(PREFS_NAME)
            readFrom(prefs)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                onChanged(readFrom(sp))
            }
            listenerRef = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
        }.onFailure { t ->
            module.log(android.util.Log.WARN, "ColorOS17LockBar", "remote prefs unavailable (${t.message})")
        }
    }
}
