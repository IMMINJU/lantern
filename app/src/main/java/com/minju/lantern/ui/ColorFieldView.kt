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

/**
 * Hue across, saturation down: the flat colour field the Tapo app uses.
 *
 * A plain SeekBar pair works but reads as two unrelated controls, and picking a colour
 * is really one gesture. Drawing it costs two gradients: the hue sweep, then a white
 * wash that fades out towards the bottom.
 */
class ColorFieldView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Called continuously while dragging, and once more on release with commit = true. */
    var onPick: ((hue: Int, saturation: Int, commit: Boolean) -> Unit)? = null

    var hue: Int = 0
        private set
    var saturation: Int = 100
        private set

    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = Color.WHITE
    }
    private val bounds = RectF()
    private val radius = 16f * resources.displayMetrics.density

    fun setColor(hueValue: Int, saturationValue: Int) {
        hue = hueValue.coerceIn(0, 360)
        saturation = saturationValue.coerceIn(0, 100)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())

        val hues = IntArray(37) { Color.HSVToColor(floatArrayOf(it * 10f, 1f, 1f)) }
        huePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f, hues, null, Shader.TileMode.CLAMP
        )
        washPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.WHITE, Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(bounds, radius, radius, huePaint)
        canvas.drawRoundRect(bounds, radius, radius, washPaint)

        val x = bounds.width() * hue / 360f
        val y = bounds.height() * saturation / 100f
        markerFill.color = Color.HSVToColor(floatArrayOf(hue.toFloat(), saturation / 100f, 1f))
        val markerRadius = 11f * resources.displayMetrics.density
        canvas.drawCircle(x, y, markerRadius, markerFill)
        canvas.drawCircle(x, y, markerRadius, markerRing)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                hue = ((event.x / width) * 360f).toInt().coerceIn(0, 360)
                saturation = ((event.y / height) * 100f).toInt().coerceIn(0, 100)
                invalidate()
                onPick?.invoke(hue, saturation, event.actionMasked == MotionEvent.ACTION_UP)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
