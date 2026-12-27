package com.port.coloros17lockbar.ui

import android.content.Context
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import com.port.coloros17lockbar.config.LockLayoutMode
import com.port.coloros17lockbar.config.MagicOsMediaMode
import com.port.coloros17lockbar.config.ModulePrefs
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class SettingsActivity : AppCompatActivity() {

    private var remotePrefs: android.content.SharedPreferences? = null
    private var lastScrollY = 0
    private var scrollView: ScrollView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                remotePrefs = runCatching { service.getRemotePreferences(ModulePrefs.PREFS_NAME) }.getOrNull()
                runOnUiThread {
                    lastScrollY = scrollView?.scrollY ?: 0
                    buildUi()
                }
            }
            override fun onServiceDied(service: XposedService) { remotePrefs = null }
        })

        buildUi()
    }

    private fun buildUi() {
        val prefs = remotePrefs ?: getSharedPreferences(ModulePrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        scrollView = scroll
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(20)
            setPadding(p, p + dp(12), p, p)
        }

        root.addView(TextView(this).apply { text = "ColorOS 17 Lock Bar v3.0"; textSize = 21f })
        root.addView(TextView(this).apply {
            val apiStatus = if (HonorLiquidGlassHelper.isOfficialApiAvailable()) {
                "API oficial Honor Liquid Glass detectada"
            } else {
                "Modo Blur BackgroundBlurDrawable (se activará HnGlassEffect en SystemUI)"
            }
            text = apiStatus
            textSize = 12.5f
            setPadding(0, dp(4), 0, dp(14))
        })

        root.addView(switchRow("Activar barra inferior", prefs.getBoolean(ModulePrefs.KEY_ENABLED, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_ENABLED, it).apply()
        })
        root.addView(switchRow("API oficial Honor Liquid Glass (HnGlassEffect)", prefs.getBoolean(ModulePrefs.KEY_OFFICIAL_LIQUID_GLASS, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_OFFICIAL_LIQUID_GLASS, it).apply()
        })
        root.addView(switchRow("Seguir ajustes de transparencia de MagicOS 11", prefs.getBoolean(ModulePrefs.KEY_FOLLOW_SYSTEM_GLASS, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_FOLLOW_SYSTEM_GLASS, it).apply()
        })

        root.addView(sectionTitle("Estilo de pantalla de bloqueo"))
        val layoutGroup = RadioGroup(this)
        val currentMode = LockLayoutMode.fromKey(prefs.getString(ModulePrefs.KEY_LAYOUT_MODE, "capsule"))
        listOf(
            LockLayoutMode.CAPSULE to "Capsule (barra entre Linterna y Cámara)",
            LockLayoutMode.STACK to "Stack (mazo de tarjetas con blur)",
            LockLayoutMode.LIST to "List (lista nativa MagicOS 11)"
        ).forEach { (mode, label) ->
            layoutGroup.addView(RadioButton(this).apply {
                text = label
                isChecked = mode == currentMode
                setOnClickListener {
                    prefs.edit().putString(ModulePrefs.KEY_LAYOUT_MODE, mode.key).apply()
                    Toast.makeText(this@SettingsActivity, "Modo: ${mode.key}", Toast.LENGTH_SHORT).show()
                }
            })
        }
        root.addView(layoutGroup)

        root.addView(sectionTitle("Reproductor de música MagicOS 11"))
        val mediaGroup = RadioGroup(this)
        val currentMediaMode = MagicOsMediaMode.fromKey(
            prefs.getString(ModulePrefs.KEY_MAGICOS_MEDIA_MODE, MagicOsMediaMode.COLLAPSE_TO_CAPSULE.key)
        )
        listOf(
            MagicOsMediaMode.COLLAPSE_TO_CAPSULE to "Colapsar a cápsula y expandir con Liquid Glass",
            MagicOsMediaMode.COEXIST_WITH_NATIVE to "Mantener reproductor nativo visible"
        ).forEach { (mode, label) ->
            mediaGroup.addView(RadioButton(this).apply {
                text = label
                isChecked = mode == currentMediaMode
                setOnClickListener { prefs.edit().putString(ModulePrefs.KEY_MAGICOS_MEDIA_MODE, mode.key).apply() }
            })
        }
        root.addView(mediaGroup)

        root.addView(switchRow("Efecto Luminous Glow al tocar", prefs.getBoolean(ModulePrefs.KEY_LUMINOUS_GLOW, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_LUMINOUS_GLOW, it).apply()
        })
        root.addView(switchRow("Barra Chasing Light animada", prefs.getBoolean(ModulePrefs.KEY_CHASING_LIGHT, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_CHASING_LIGHT, it).apply()
        })
        root.addView(switchRow("Fondo inmersivo de carátula con blur", prefs.getBoolean(ModulePrefs.KEY_IMMERSIVE_MEDIA, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_IMMERSIVE_MEDIA, it).apply()
        })
        root.addView(switchRow("Fondo inmersivo de navegación con blur", prefs.getBoolean(ModulePrefs.KEY_IMMERSIVE_NAV, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_IMMERSIVE_NAV, it).apply()
        })
        root.addView(switchRow("Vibración háptica Flexible Feedback", prefs.getBoolean(ModulePrefs.KEY_HAPTICS, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_HAPTICS, it).apply()
        })
        root.addView(switchRow("Atenuar/ocultar en AOD", prefs.getBoolean(ModulePrefs.KEY_HIDE_ON_AOD, true)) {
            prefs.edit().putBoolean(ModulePrefs.KEY_HIDE_ON_AOD, it).apply()
        })

        root.addView(sliderRow("Radio de Blur de fondo (px)", prefs.getInt(ModulePrefs.KEY_BLUR_RADIUS, 52), 120) {
            prefs.edit().putInt(ModulePrefs.KEY_BLUR_RADIUS, it.coerceAtLeast(12)).apply()
        })
        root.addView(sliderRow("Blur de transición al cambiar/expandir", prefs.getInt(ModulePrefs.KEY_TRANSITION_BLUR, 38), 80) {
            prefs.edit().putInt(ModulePrefs.KEY_TRANSITION_BLUR, it).apply()
        })
        root.addView(sliderRow("Opacidad de tinte de cristal", prefs.getInt(ModulePrefs.KEY_GLASS_OPACITY, 112), 210) {
            prefs.edit().putInt(ModulePrefs.KEY_GLASS_OPACITY, it.coerceAtLeast(40)).apply()
        })
        root.addView(sliderRow("Posición inferior (dp)", prefs.getInt(ModulePrefs.KEY_BOTTOM_MARGIN_DP, 26), 120) {
            prefs.edit().putInt(ModulePrefs.KEY_BOTTOM_MARGIN_DP, it.coerceAtLeast(10)).apply()
        })
        root.addView(sliderRow("Espacio extra UDFPS / huella (dp)", prefs.getInt(ModulePrefs.KEY_UDFPS_CLEARANCE_DP, 0), 160) {
            prefs.edit().putInt(ModulePrefs.KEY_UDFPS_CLEARANCE_DP, it).apply()
        })

        scroll.addView(root)
        setContentView(scroll)
        scroll.post { scroll.scrollTo(0, lastScrollY) }
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text; textSize = 14f; setPadding(0, dp(14), 0, dp(6))
    }

    private fun switchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit): MaterialSwitch =
        MaterialSwitch(this).apply {
            text = label; isChecked = checked; setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }

    private fun sliderRow(label: String, value: Int, max: Int, onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        val tv = TextView(this).apply { text = "$label: $value" }
        val seek = SeekBar(this).apply {
            this.max = max; progress = value
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    tv.text = "$label: $p"
                    if (fromUser) onChange(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(tv); box.addView(seek); return box
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
