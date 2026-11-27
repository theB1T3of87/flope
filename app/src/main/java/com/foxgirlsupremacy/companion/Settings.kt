package com.foxgirlsupremacy.companion

import android.content.Context
import android.content.SharedPreferences

class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var companionEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var scale: Float
        get() = prefs.getFloat(KEY_SCALE, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_SCALE, value).apply()

    var reactionsEnabled: Boolean
        get() = prefs.getBoolean(KEY_REACTIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_REACTIONS, value).apply()

    var animationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANIMATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_ANIMATIONS, value).apply()

    var faceTrackingEnabled: Boolean
        get() = prefs.getBoolean(KEY_FACE_TRACKING, false)
        set(value) = prefs.edit().putBoolean(KEY_FACE_TRACKING, value).apply()

    var trackingSensitivity: Float
        get() = prefs.getFloat(KEY_TRACKING_SENSITIVITY, 1.0f).coerceIn(0.5f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_TRACKING_SENSITIVITY, value.coerceIn(0.5f, 2.0f)).apply()

    var trackingSmoothing: Float
        get() = prefs.getFloat(KEY_TRACKING_SMOOTHING, 0.42f).coerceIn(0.1f, 0.9f)
        set(value) = prefs.edit().putFloat(KEY_TRACKING_SMOOTHING, value.coerceIn(0.1f, 0.9f)).apply()

    var calibrationRevision: Int
        get() = prefs.getInt(KEY_TRACKING_CALIBRATION_REVISION, 0)
        set(value) = prefs.edit().putInt(KEY_TRACKING_CALIBRATION_REVISION, value).apply()

    var wanderEnabled: Boolean
        get() = prefs.getBoolean(KEY_WANDER, true)
        set(value) = prefs.edit().putBoolean(KEY_WANDER, value).apply()

    var menuColor: String
        get() {
            val stored = prefs.getString(KEY_MENU_COLOR, "#9C27B0") ?: "#9C27B0"
            return if (stored.equals("#FF7043", ignoreCase = true)) "#FF9800" else stored
        }
        set(value) = prefs.edit().putString(KEY_MENU_COLOR, value).apply()

    var modelId: String
        get() = prefs.getString(KEY_MODEL, "hiyori") ?: "hiyori"
        set(value) = prefs.edit().putString(KEY_MODEL, value).apply()

    var posX: Int
        get() = prefs.getInt(KEY_POS_X, -1)
        set(value) = prefs.edit().putInt(KEY_POS_X, value).apply()

    var posY: Int
        get() = prefs.getInt(KEY_POS_Y, -1)
        set(value) = prefs.edit().putInt(KEY_POS_Y, value).apply()

    fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }

    fun animMapping(): AnimMapping = AnimMapping(prefs, modelId)

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS = "fgs_settings"
        const val KEY_ENABLED = "companion_enabled"
        const val KEY_SCALE = "scale"
        const val KEY_REACTIONS = "reactions_enabled"
        const val KEY_ANIMATIONS = "animations_enabled"
        const val KEY_WANDER = "wander_enabled"
        const val KEY_FACE_TRACKING = "face_tracking_enabled"
        const val KEY_TRACKING_SENSITIVITY = "face_tracking_sensitivity"
        const val KEY_TRACKING_SMOOTHING = "face_tracking_smoothing"
        const val KEY_TRACKING_CALIBRATION_REVISION = "face_tracking_calibration_revision"
        const val KEY_MODEL = "model_id"
        const val KEY_MENU_COLOR = "menu_color"
        const val KEY_POS_X = "pos_x"
        const val KEY_POS_Y = "pos_y"
    }
}
