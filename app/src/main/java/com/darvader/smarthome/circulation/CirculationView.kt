package com.darvader.smarthome.circulation

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The water circuit as a ring of lights: they run around it while the pump does. */
class CirculationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Whether the pump runs; null while that is not known. */
    var running: Boolean? = null
        set(value) {
            field = value
            lastFrameNs = 0L
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val water = ContextCompat.getColor(context, R.color.water)
    private val still = ContextCompat.getColor(context, R.color.night_line)
    private var turn = 0f
    private var lastFrameNs = 0L

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = minOf(width, height) / 2f * 0.8f
        val dot = radius * 0.075f
        val moving = running == true && ValueAnimator.areAnimatorsEnabled()
        if (moving) {
            val now = System.nanoTime()
            if (lastFrameNs != 0L) turn = (turn + (now - lastFrameNs) / 1e9f * 0.25f) % 1f
            lastFrameNs = now
        }
        for (i in 0 until DOTS) {
            val angle = 2.0 * PI * i / DOTS - PI / 2
            val x = width / 2f + radius * cos(angle).toFloat()
            val y = height / 2f + radius * sin(angle).toFloat()
            if (running != true) {
                paint.color = still
                paint.alpha = if (running == null) 110 else 255
                canvas.drawCircle(x, y, dot * 0.6f, paint)
                continue
            }
            // Three streams follow each other around the ring, each fading behind its head.
            val behind = ((turn - i.toFloat() / DOTS) * STREAMS % 1f + 1f) % 1f
            val light = if (moving) 0.25f + 0.75f * (1f - behind) * (1f - behind) else 1f
            paint.color = water
            paint.alpha = (46 * light).toInt()
            canvas.drawCircle(x, y, dot * 2.1f, paint)
            paint.alpha = (255 * light).toInt()
            canvas.drawCircle(x, y, dot, paint)
        }
        if (moving) postInvalidateOnAnimation()
    }

    companion object {
        private const val DOTS = 36
        private const val STREAMS = 3
    }
}
