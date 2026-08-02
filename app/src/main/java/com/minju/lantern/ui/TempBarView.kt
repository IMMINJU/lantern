package com.minju.lantern.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.minju.lantern.klap.COLOR_TEMP_MAX
import com.minju.lantern.klap.COLOR_TEMP_MIN

/** Warm to cool white, picked by dragging. The counterpart to [ColorFieldView]. */
class TempBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var onPick: ((kelvin: Int, commit: Boolean) -> Unit)? = null

    var kelvin: Int = 4000
        private set

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = Color.WHITE
    }
    private val bounds = RectF()
    private val radius = 16f * resources.displayMetrics.density

    fun setKelvin(value: Int) {
        kelvin = value.coerceIn(COLOR_TEMP_MIN, COLOR_TEMP_MAX)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        barPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(WARM, NEUTRAL, COOL),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(bounds, radius, radius, barPaint)
        val fraction = (kelvin - COLOR_TEMP_MIN).toFloat() / (COLOR_TEMP_MAX - COLOR_TEMP_MIN)
        val x = bounds.width() * fraction
        val markerRadius = 11f * resources.displayMetrics.density
        markerFill.color = colorFor(kelvin)
        canvas.drawCircle(x.coerceIn(markerRadius, bounds.width() - markerRadius), bounds.centerY(), markerRadius, markerFill)
        canvas.drawCircle(x.coerceIn(markerRadius, bounds.width() - markerRadius), bounds.centerY(), markerRadius, markerRing)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val fraction = (event.x / width).coerceIn(0f, 1f)
                kelvin = (COLOR_TEMP_MIN + fraction * (COLOR_TEMP_MAX - COLOR_TEMP_MIN)).toInt()
                invalidate()
                onPick?.invoke(kelvin, event.actionMasked == MotionEvent.ACTION_UP)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun colorFor(value: Int): Int {
        val fraction = (value - COLOR_TEMP_MIN).toFloat() / (COLOR_TEMP_MAX - COLOR_TEMP_MIN)
        return if (fraction < 0.5f) {
            blend(WARM, NEUTRAL, fraction * 2f)
        } else {
            blend(NEUTRAL, COOL, (fraction - 0.5f) * 2f)
        }
    }

    private fun blend(from: Int, to: Int, t: Float): Int = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt(),
    )

    private companion object {
        const val WARM = 0xFFFFB765.toInt()
        const val NEUTRAL = 0xFFFFF6E8.toInt()
        const val COOL = 0xFFCFE3FF.toInt()
    }
}
