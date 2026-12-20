package com.hieu.edgegesture.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.hieu.edgegesture.model.EdgeConfig
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureAction
import com.hieu.edgegesture.model.GestureDirection
import com.hieu.edgegesture.model.GestureSlotConfig
import com.hieu.edgegesture.model.IndicatorTheme

/** Centralized preference storage for edge handles, visual animation, and gesture mappings. */
class GesturePrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    var serviceEnabled: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_ENABLED, true)
        set(value) = prefs.edit { putBoolean(KEY_SERVICE_ENABLED, value) }

    var shizukuModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_SHIZUKU_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_SHIZUKU_ENABLED, value) }

    var handleVisibleAlpha: Float
        get() = prefs.getFloat(KEY_HANDLE_ALPHA, 0.28f).coerceIn(0f, 0.75f)
        set(value) = prefs.edit { putFloat(KEY_HANDLE_ALPHA, value.coerceIn(0f, 0.75f)) }

    var showHandlesOnlyInApp: Boolean
        get() = prefs.getBoolean(KEY_SHOW_HANDLES_ONLY_IN_APP, true)
        set(value) = prefs.edit { putBoolean(KEY_SHOW_HANDLES_ONLY_IN_APP, value) }

    var showActionLabelOnSwipe: Boolean
        get() = prefs.getBoolean(KEY_SHOW_ACTION_LABEL, true)
        set(value) = prefs.edit { putBoolean(KEY_SHOW_ACTION_LABEL, value) }

    var showVolumeStepper: Boolean
        get() = prefs.getBoolean(KEY_SHOW_VOLUME_STEPPER, true)
        set(value) = prefs.edit { putBoolean(KEY_SHOW_VOLUME_STEPPER, value) }

    var volumeBarYPercent: Float
        get() = prefs.getFloat(KEY_VOLUME_BAR_Y, 0.72f).coerceIn(0.30f, 0.84f)
        set(value) = prefs.edit { putFloat(KEY_VOLUME_BAR_Y, value.coerceIn(0.30f, 0.84f)) }

    var volumeBarTimeoutMs: Long
        get() = prefs.getLong(KEY_VOLUME_BAR_TIMEOUT_MS, 3000L).coerceIn(1500L, 6000L)
        set(value) = prefs.edit { putLong(KEY_VOLUME_BAR_TIMEOUT_MS, value.coerceIn(1500L, 6000L)) }

    var handleColor: Int
        get() = prefs.getInt(KEY_HANDLE_COLOR, 0xFF9AA3B2.toInt())
        set(value) = prefs.edit { putInt(KEY_HANDLE_COLOR, value) }

    var accentColor: Int
        get() = prefs.getInt(KEY_ACCENT_COLOR, 0xFF1A73E8.toInt())
        set(value) = prefs.edit { putInt(KEY_ACCENT_COLOR, value) }

    var indicatorTheme: IndicatorTheme
        get() = prefs.getString(KEY_INDICATOR_THEME, IndicatorTheme.COLOROS_SYNC.name)
            ?.let { runCatching { IndicatorTheme.valueOf(it) }.getOrNull() }
            ?: IndicatorTheme.COLOROS_SYNC
        set(value) = prefs.edit { putString(KEY_INDICATOR_THEME, value.name) }

    var indicatorScale: Float
        get() = prefs.getFloat(KEY_INDICATOR_SCALE, 1.0f).coerceIn(0.7f, 1.4f)
        set(value) = prefs.edit { putFloat(KEY_INDICATOR_SCALE, value.coerceIn(0.7f, 1.4f)) }

    var shortSwipeDistanceDp: Int
        get() = prefs.getInt(KEY_SHORT_DIST_DP, 32).coerceIn(20, 72)
        set(value) = prefs.edit { putInt(KEY_SHORT_DIST_DP, value.coerceIn(20, 72)) }

    var longSwipeDistanceDp: Int
        get() = prefs.getInt(KEY_LONG_DIST_DP, 108).coerceIn(68, 170)
        set(value) = prefs.edit { putInt(KEY_LONG_DIST_DP, value.coerceIn(68, 170)) }

    var diagonalAngleDeg: Float
        get() = prefs.getFloat(KEY_DIAGONAL_ANGLE, 18f).coerceIn(14f, 38f)
        set(value) = prefs.edit { putFloat(KEY_DIAGONAL_ANGLE, value.coerceIn(14f, 38f)) }

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean(KEY_VIBRATION_ENABLED, true)
        set(value) = prefs.edit { putBoolean(KEY_VIBRATION_ENABLED, value) }

    var autoHideExcludedApps: Boolean
        get() = prefs.getBoolean(KEY_AUTO_HIDE_EXCLUDED, false)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_HIDE_EXCLUDED, value) }

    var excludedPackages: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit { putStringSet(KEY_EXCLUDED_PACKAGES, value.toSet()) }

    fun getEdgeConfig(side: EdgeSide): EdgeConfig {
        val prefix = side.prefPrefix()
        return EdgeConfig(
            enabled = prefs.getBoolean("${prefix}_enabled", true),
            yPercent = prefs.getFloat("${prefix}_y", 0.36f).coerceIn(0.08f, 0.92f),
            heightPercent = prefs.getFloat("${prefix}_height", 0.22f).coerceIn(0.10f, 0.75f),
            touchWidthDp = prefs.getInt("${prefix}_width", 24).coerceIn(6, 48),
        )
    }

    fun setEdgeConfig(side: EdgeSide, config: EdgeConfig) {
        val prefix = side.prefPrefix()
        prefs.edit {
            putBoolean("${prefix}_enabled", config.enabled)
            putFloat("${prefix}_y", config.yPercent.coerceIn(0.08f, 0.92f))
            putFloat("${prefix}_height", config.heightPercent.coerceIn(0.10f, 0.75f))
            putInt("${prefix}_width", config.touchWidthDp.coerceIn(6, 48))
        }
    }

    fun getGestureSlot(side: EdgeSide, direction: GestureDirection): GestureSlotConfig {
        val key = slotKey(side, direction)
        val rawAction = prefs.getString("${key}_action", null)
        val action = rawAction?.let { runCatching { GestureAction.valueOf(it) }.getOrNull() }
            ?: defaultActionFor(direction)
        val pkg = prefs.getString("${key}_pkg", null)
        return GestureSlotConfig(action = action, targetPackage = pkg)
    }

    fun setGestureSlot(side: EdgeSide, direction: GestureDirection, config: GestureSlotConfig) {
        val key = slotKey(side, direction)
        prefs.edit {
            putString("${key}_action", config.action.name)
            if (config.targetPackage != null) {
                putString("${key}_pkg", config.targetPackage)
            } else {
                remove("${key}_pkg")
            }
        }
    }

    private fun defaultActionFor(direction: GestureDirection): GestureAction = when (direction) {
        GestureDirection.SHORT_STRAIGHT -> GestureAction.HOME
        GestureDirection.LONG_STRAIGHT -> GestureAction.NOTIFICATIONS
        GestureDirection.SHORT_UP -> GestureAction.QUICK_TOOLS
        GestureDirection.LONG_UP -> GestureAction.QUICK_SETTINGS
        GestureDirection.SHORT_DOWN -> GestureAction.RECENT_SWITCHER
        GestureDirection.LONG_DOWN -> GestureAction.FLASHLIGHT
    }

    private fun EdgeSide.prefPrefix(): String = if (this == EdgeSide.LEFT) "left" else "right"

    private fun slotKey(side: EdgeSide, direction: GestureDirection): String =
        "${side.prefPrefix()}_${direction.name}"

    companion object {
        private const val PREFS_NAME = "edge_flow_prefs"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_SHIZUKU_ENABLED = "shizuku_enabled"
        private const val KEY_HANDLE_ALPHA = "handle_alpha"
        private const val KEY_SHOW_HANDLES_ONLY_IN_APP = "show_handles_only_in_app"
        private const val KEY_SHOW_ACTION_LABEL = "show_action_label"
        private const val KEY_SHOW_VOLUME_STEPPER = "show_volume_stepper"
        private const val KEY_VOLUME_BAR_Y = "volume_bar_y"
        private const val KEY_VOLUME_BAR_TIMEOUT_MS = "volume_bar_timeout_ms"
        private const val KEY_HANDLE_COLOR = "handle_color"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_INDICATOR_THEME = "indicator_theme"
        private const val KEY_INDICATOR_SCALE = "indicator_scale"
        private const val KEY_SHORT_DIST_DP = "short_dist_dp"
        private const val KEY_LONG_DIST_DP = "long_dist_dp"
        private const val KEY_DIAGONAL_ANGLE = "diagonal_angle"
        private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        private const val KEY_AUTO_HIDE_EXCLUDED = "auto_hide_excluded"
        private const val KEY_EXCLUDED_PACKAGES = "excluded_packages"
    }
}
