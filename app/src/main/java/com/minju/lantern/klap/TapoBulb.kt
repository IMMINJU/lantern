package com.minju.lantern.klap

import android.util.Base64
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import org.json.JSONObject

/**
 * [colorTemp] is in kelvin, or 0 when the bulb is showing a hue/saturation colour rather
 * than white. The L535 accepts 2500..6500 K.
 */
data class BulbState(
    val on: Boolean,
    val brightness: Int,
    val nickname: String,
    val hue: Int,
    val saturation: Int,
    val colorTemp: Int,
)

const val COLOR_TEMP_MIN = 2500
const val COLOR_TEMP_MAX = 6500

/**
 * The SMART JSON layer that rides on top of [KlapClient].
 *
 * Brightness is 1..100. Setting 0 is not accepted by the device, so callers should turn
 * the bulb off instead.
 */
class TapoBulb(private val client: KlapClient) {

    private val terminalUuid: String = run {
        val uuid = UUID.randomUUID()
        val bytes = ByteBuffer.allocate(16)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()
        Base64.encodeToString(md5(bytes), Base64.NO_WRAP)
    }

    suspend fun getState(): BulbState {
        val result = call("get_device_info", null)
        val nickname = result.optString("nickname")
            .takeIf { it.isNotEmpty() }
            ?.let { String(Base64.decode(it, Base64.DEFAULT)) }
            ?: "Tapo"
        return BulbState(
            on = result.optBoolean("device_on"),
            brightness = result.optInt("brightness", 100).coerceIn(1, 100),
            nickname = nickname,
            hue = result.optInt("hue", 0).coerceIn(0, 360),
            saturation = result.optInt("saturation", 0).coerceIn(0, 100),
            colorTemp = result.optInt("color_temp", 0),
        )
    }

    suspend fun setPower(on: Boolean) {
        call("set_device_info", JSONObject().put("device_on", on))
    }

    /**
     * Sets a colour. color_temp must be sent as 0, otherwise the bulb stays in white mode
     * and ignores the hue.
     */
    suspend fun setColor(hue: Int, saturation: Int) {
        val params = JSONObject()
            .put("device_on", true)
            .put("color_temp", 0)
            .put("hue", hue.coerceIn(0, 360))
            .put("saturation", saturation.coerceIn(0, 100))
        call("set_device_info", params)
    }

    /** Sets white light at the given colour temperature in kelvin. */
    suspend fun setColorTemp(kelvin: Int) {
        val params = JSONObject()
            .put("device_on", true)
            .put("color_temp", kelvin.coerceIn(COLOR_TEMP_MIN, COLOR_TEMP_MAX))
        call("set_device_info", params)
    }

    /** Turns the bulb on and sets brightness in a single round trip. */
    suspend fun turnOnAt(percent: Int) {
        val params = JSONObject()
            .put("device_on", true)
            .put("brightness", percent.coerceIn(1, 100))
        call("set_device_info", params)
    }

    private suspend fun call(method: String, params: JSONObject?): JSONObject {
        val request = JSONObject()
            .put("method", method)
            .put("request_time_milis", System.currentTimeMillis())
            .put("terminal_uuid", terminalUuid)
        params?.let { request.put("params", it) }

        val response = JSONObject(client.request(request.toString()))
        val errorCode = response.optInt("error_code", -1)
        if (errorCode != 0) {
            throw IOException("Device returned error_code $errorCode for $method")
        }
        return response.optJSONObject("result") ?: JSONObject()
    }
}
