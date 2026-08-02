package com.minju.lantern.data

import android.content.Context
import com.minju.lantern.klap.BulbState
import com.minju.lantern.klap.KlapClient
import com.minju.lantern.klap.TapoBulb
import com.minju.lantern.klap.WifiAccess
import com.minju.lantern.widget.LightWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Single owner of the bulb connection, so the widget, the Device Control and the setup
 * screen all reuse one KLAP session instead of re-handshaking per tap.
 */
object LightRepository {

    private const val DEBOUNCE_MS = 400L
    private const val MIN_TAP_GAP_MS = 140L
    private const val MIN_TOGGLE_GAP_MS = 450L

    private val scope = CoroutineScope(Dispatchers.IO)
    private var bulb: TapoBulb? = null
    private var bulbHost: String? = null

    /** The brightness a tap burst started from, so repeats replace rather than stack. */
    private var burstBase: Int? = null
    private var nudgeJob: Job? = null
    private var lastNudgeAt = 0L
    private var lastToggleAt = 0L

    @Synchronized
    private fun bulb(context: Context, settings: Settings): TapoBulb {
        val host = settings.host ?: error("Bulb address not configured")
        val hash = settings.authHash ?: error("Credentials not configured")
        val cached = bulb
        if (cached != null && bulbHost == host) return cached
        val app = context.applicationContext
        return TapoBulb(KlapClient(host, hash) { WifiAccess.network(app) }).also {
            bulb = it
            bulbHost = host
        }
    }

    /** Drops the cached session, for when the address or credentials change. */
    @Synchronized
    fun invalidate() {
        bulb = null
        bulbHost = null
    }

    suspend fun refresh(context: Context): BulbState? {
        val settings = Settings(context)
        if (!settings.isConfigured) return null
        return runCatching { bulb(context, settings).getState() }
            .onSuccess { settings.remember(it) }
            .onFailure { settings.lastCallFailed = true }
            .also { LightWidget.refreshAll(context) }
            .getOrNull()
    }

    /**
     * Applies a change, then writes the intended state to the cache so the widget updates
     * immediately instead of waiting for a confirming read.
     */
    private suspend fun apply(
        context: Context,
        on: Boolean,
        brightness: Int,
        block: suspend (TapoBulb) -> Unit,
    ): Boolean {
        val settings = Settings(context)
        if (!settings.isConfigured) return false
        val result = runCatching { block(bulb(context, settings)) }
        if (result.isSuccess) {
            settings.cachedOn = on
            settings.cachedBrightness = brightness
            settings.lastCallFailed = false
        } else {
            settings.lastCallFailed = true
        }
        LightWidget.refreshAll(context)
        return result.isSuccess
    }

    suspend fun setPower(context: Context, on: Boolean): Boolean {
        val settings = Settings(context)
        return apply(context, on, settings.cachedBrightness) { it.setPower(on) }
    }

    /** Rate limited too: a double tap here would flick the bulb off and straight back on. */
    suspend fun toggle(context: Context): Boolean {
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (now - lastToggleAt < MIN_TOGGLE_GAP_MS) return false
            lastToggleAt = now
        }
        val settings = Settings(context)
        return setPower(context, !settings.cachedOn)
    }

    /**
     * Setting brightness on a bulb that is off leaves it off, so this turns it on in the
     * same request. That matches what dragging a slider is meant to do.
     */
    suspend fun setBrightness(context: Context, percent: Int): Boolean {
        val clamped = percent.coerceIn(1, 100)
        return apply(context, on = true, brightness = clamped) { it.turnOnAt(clamped) }
    }

    /**
     * Steps brightness for a widget tap, throttled and debounced.
     *
     * Each KLAP request is a full round trip and they are serialised, so one request per
     * tap left the widget waiting on the network. Two guards handle a burst:
     *
     * - throttle: taps closer than [MIN_TAP_GAP_MS] are dropped, since they are past
     *   deliberate pressing and usually the launcher firing twice.
     * - debounce: taps inside [DEBOUNCE_MS] all step from the value the burst started at,
     *   so only the last one counts rather than stacking, and just that value is sent.
     *
     * The cache and widget update immediately either way. The returned job lets the
     * caller keep the process alive until the send lands.
     */
    @Synchronized
    fun nudgeBrightness(context: Context, delta: Int): Job {
        val now = System.currentTimeMillis()
        if (now - lastNudgeAt < MIN_TAP_GAP_MS) return Job().apply { complete() }
        lastNudgeAt = now

        val settings = Settings(context)
        val base = burstBase ?: settings.cachedBrightness
        burstBase = base
        val next = (base + delta).coerceIn(1, 100)

        settings.cachedBrightness = next
        settings.cachedOn = true
        LightWidget.refreshAll(context)

        nudgeJob?.cancel()
        return scope.launch {
            delay(DEBOUNCE_MS)
            setBrightness(context, next)
            synchronized(LightRepository) { burstBase = null }
        }.also { nudgeJob = it }
    }

    suspend fun setColor(context: Context, hue: Int, saturation: Int): Boolean {
        val settings = Settings(context)
        val ok = apply(context, on = true, brightness = settings.cachedBrightness) {
            it.setColor(hue, saturation)
        }
        if (ok) {
            settings.cachedHue = hue
            settings.cachedSaturation = saturation
            settings.cachedColorTemp = 0
        }
        return ok
    }

    suspend fun setColorTemp(context: Context, kelvin: Int): Boolean {
        val settings = Settings(context)
        val ok = apply(context, on = true, brightness = settings.cachedBrightness) {
            it.setColorTemp(kelvin)
        }
        if (ok) settings.cachedColorTemp = kelvin
        return ok
    }

    private fun Settings.remember(state: BulbState) {
        cachedOn = state.on
        cachedBrightness = state.brightness
        cachedName = state.nickname
        cachedHue = state.hue
        cachedSaturation = state.saturation
        cachedColorTemp = state.colorTemp
        lastCallFailed = false
    }
}
