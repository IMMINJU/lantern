package com.minju.lantern.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.minju.lantern.R
import com.minju.lantern.data.LightRepository
import com.minju.lantern.data.Settings
import com.minju.lantern.klap.COLOR_TEMP_MAX
import com.minju.lantern.klap.COLOR_TEMP_MIN
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The app's control screen, laid out like the Tapo device page: a hero showing the bulb
 * in its current colour, then cards for power, presets, and brightness with a white or
 * colour picker underneath.
 */
class ControlActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pending: Job? = null

    private lateinit var settings: Settings
    private lateinit var status: TextView
    private lateinit var deviceName: TextView
    private lateinit var hero: ImageView
    private lateinit var power: ImageButton
    private lateinit var brightness: SeekBar
    private lateinit var brightnessValue: TextView
    private lateinit var swatch: View
    private lateinit var tempBar: TempBarView
    private lateinit var colorField: ColorFieldView
    private lateinit var tabWhite: TextView
    private lateinit var tabColor: TextView
    private lateinit var tabWhiteUnderline: View
    private lateinit var tabColorUnderline: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_control)
        findViewById<View>(R.id.content).padForSystemBars()
        settings = Settings(this)

        status = findViewById(R.id.status)
        deviceName = findViewById(R.id.device_name)
        hero = findViewById(R.id.hero)
        power = findViewById(R.id.power)
        brightness = findViewById(R.id.brightness)
        brightnessValue = findViewById(R.id.brightness_value)
        swatch = findViewById(R.id.swatch)
        tempBar = findViewById(R.id.temp_bar)
        colorField = findViewById(R.id.color_field)
        tabWhite = findViewById(R.id.tab_white)
        tabColor = findViewById(R.id.tab_color)
        tabWhiteUnderline = findViewById(R.id.tab_white_underline)
        tabColorUnderline = findViewById(R.id.tab_color_underline)

        power.setOnClickListener {
            scope.launch {
                LightRepository.toggle(this@ControlActivity)
                showState()
            }
        }
        findViewById<ImageButton>(R.id.settings).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        findViewById<View>(R.id.tab_white_group).setOnClickListener { selectMode(white = true) }
        findViewById<View>(R.id.tab_color_group).setOnClickListener { selectMode(white = false) }

        brightness.min = 1
        brightness.max = 100
        brightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var lastSent = 0L

            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                brightnessValue.text = getString(R.string.brightness_value, value)
                if (!fromUser) return
                val now = System.currentTimeMillis()
                if (now - lastSent < THROTTLE_MS) return
                lastSent = now
                commit { LightRepository.setBrightness(this@ControlActivity, value) }
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) {
                commit { LightRepository.setBrightness(this@ControlActivity, bar.progress) }
            }
        })

        tempBar.onPick = { kelvin, release ->
            paintPreview(Color.WHITE)
            if (release || throttlePassed()) {
                commit { LightRepository.setColorTemp(this@ControlActivity, kelvin) }
            }
        }

        colorField.onPick = { hue, saturation, release ->
            paintPreview(Color.HSVToColor(floatArrayOf(hue.toFloat(), saturation / 100f, 1f)))
            if (release || throttlePassed()) {
                commit { LightRepository.setColor(this@ControlActivity, hue, saturation) }
            }
        }

        buildPresets()
    }

    override fun onResume() {
        super.onResume()
        if (!settings.isConfigured) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        showState()
        scope.launch {
            LightRepository.refresh(this@ControlActivity)
            showState()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun showState() {
        val on = settings.cachedOn
        deviceName.text = settings.cachedName
        status.text = when {
            settings.lastCallFailed -> getString(R.string.widget_unreachable)
            on -> getString(R.string.brightness_value, settings.cachedBrightness)
            else -> getString(R.string.widget_off)
        }

        brightness.progress = settings.cachedBrightness
        brightnessValue.text = getString(R.string.brightness_value, settings.cachedBrightness)

        val kelvin = settings.cachedColorTemp
        selectMode(white = kelvin in COLOR_TEMP_MIN..COLOR_TEMP_MAX)
        tempBar.setKelvin(if (kelvin in COLOR_TEMP_MIN..COLOR_TEMP_MAX) kelvin else 4000)
        colorField.setColor(settings.cachedHue, settings.cachedSaturation)

        val current = currentColor()
        paintPreview(current)
        // The hero dims when the bulb is off, so the screen reads at a glance.
        tintHero(if (on) current else 0xFF3A3A3C.toInt())
        power.background = (getDrawable(R.drawable.power_button) as GradientDrawable).apply {
            setColor(if (on) getColor(R.color.accent) else getColor(R.color.power_off_background))
        }
    }

    private fun currentColor(): Int {
        val kelvin = settings.cachedColorTemp
        if (kelvin in COLOR_TEMP_MIN..COLOR_TEMP_MAX) return WHITE_PREVIEW
        return Color.HSVToColor(
            floatArrayOf(settings.cachedHue.toFloat(), settings.cachedSaturation / 100f, 1f)
        )
    }

    private fun paintPreview(color: Int) {
        (swatch.background as? GradientDrawable)?.setColor(color)
    }

    private fun tintHero(color: Int) {
        hero.imageTintList = android.content.res.ColorStateList.valueOf(color)
    }

    private fun selectMode(white: Boolean) {
        tabWhite.setTextColor(getColor(if (white) R.color.accent else R.color.text_secondary))
        tabColor.setTextColor(getColor(if (white) R.color.text_secondary else R.color.accent))
        tabWhiteUnderline.visibility = if (white) View.VISIBLE else View.INVISIBLE
        tabColorUnderline.visibility = if (white) View.INVISIBLE else View.VISIBLE
        tempBar.visibility = if (white) View.VISIBLE else View.GONE
        colorField.visibility = if (white) View.GONE else View.VISIBLE
    }

    /** Circular colour chips, the quickest way to reach a look without dragging. */
    private fun buildPresets() {
        val row = findViewById<LinearLayout>(R.id.presets)
        val size = (44 * resources.displayMetrics.density).toInt()
        val gap = (12 * resources.displayMetrics.density).toInt()

        val presets: List<Pair<Int, suspend () -> Unit>> = listOf(
            0xFFFFC46B.toInt() to { LightRepository.setColorTemp(this, 2700); Unit },
            0xFFFFF4E0.toInt() to { LightRepository.setColorTemp(this, 4000); Unit },
            0xFFDCEBFF.toInt() to { LightRepository.setColorTemp(this, 6500); Unit },
            0xFF2222FF.toInt() to { LightRepository.setColor(this, 240, 100); Unit },
            0xFFFF0000.toInt() to { LightRepository.setColor(this, 0, 100); Unit },
            0xFF00E000.toInt() to { LightRepository.setColor(this, 120, 100); Unit },
            0xFFA020F0.toInt() to { LightRepository.setColor(this, 280, 100); Unit },
            0xFFFFF000.toInt() to { LightRepository.setColor(this, 60, 100); Unit },
        )

        for ((index, preset) in presets.withIndex()) {
            val (color, action) = preset
            val chip = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    if (index > 0) marginStart = gap
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
                setOnClickListener {
                    scope.launch {
                        action()
                        showState()
                    }
                }
            }
            row.addView(chip)
        }
    }

    private fun throttlePassed(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPickSent < THROTTLE_MS) return false
        lastPickSent = now
        return true
    }

    private var lastPickSent = 0L

    /** Coalesces rapid drags: only the most recent value is actually sent. */
    private fun commit(block: suspend () -> Unit) {
        pending?.cancel()
        pending = scope.launch {
            delay(60)
            block()
            showState()
        }
    }

    private companion object {
        const val THROTTLE_MS = 250L
        const val WHITE_PREVIEW = 0xFFFFF4E0.toInt()
    }
}
