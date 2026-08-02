package com.minju.lantern.data

import android.content.Context
import android.util.Base64

/**
 * App-private storage for the bulb address and the derived KLAP auth hash.
 *
 * The TP-Link password itself is never stored. Setup derives the auth hash once and
 * discards the password; the hash is all the KLAP handshake needs.
 */
class Settings(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences("light", Context.MODE_PRIVATE)

    var host: String?
        get() = prefs.getString(KEY_HOST, null)
        set(value) = prefs.edit().putString(KEY_HOST, value).apply()

    var authHash: ByteArray?
        get() = prefs.getString(KEY_AUTH_HASH, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit()
            .putString(KEY_AUTH_HASH, value?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
            .apply()

    val isConfigured: Boolean
        get() = host != null && authHash != null

    /** Last known state, so widgets can draw something before the network answers. */
    var cachedOn: Boolean
        get() = prefs.getBoolean(KEY_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_ON, value).apply()

    var cachedBrightness: Int
        get() = prefs.getInt(KEY_BRIGHTNESS, 100)
        set(value) = prefs.edit().putInt(KEY_BRIGHTNESS, value.coerceIn(1, 100)).apply()

    var cachedName: String
        get() = prefs.getString(KEY_NAME, "Tapo") ?: "Tapo"
        set(value) = prefs.edit().putString(KEY_NAME, value).apply()

    var cachedHue: Int
        get() = prefs.getInt(KEY_HUE, 0)
        set(value) = prefs.edit().putInt(KEY_HUE, value.coerceIn(0, 360)).apply()

    var cachedSaturation: Int
        get() = prefs.getInt(KEY_SATURATION, 0)
        set(value) = prefs.edit().putInt(KEY_SATURATION, value.coerceIn(0, 100)).apply()

    /** Kelvin, or 0 when the bulb is in colour mode rather than white. */
    var cachedColorTemp: Int
        get() = prefs.getInt(KEY_COLOR_TEMP, 0)
        set(value) = prefs.edit().putInt(KEY_COLOR_TEMP, value).apply()

    /** True when the last network call failed, so the widget can show it. */
    var lastCallFailed: Boolean
        get() = prefs.getBoolean(KEY_FAILED, false)
        set(value) = prefs.edit().putBoolean(KEY_FAILED, value).apply()

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_AUTH_HASH = "auth_hash"
        const val KEY_ON = "cached_on"
        const val KEY_BRIGHTNESS = "cached_brightness"
        const val KEY_NAME = "cached_name"
        const val KEY_FAILED = "last_call_failed"
        const val KEY_HUE = "cached_hue"
        const val KEY_SATURATION = "cached_saturation"
        const val KEY_COLOR_TEMP = "cached_color_temp"
    }
}
