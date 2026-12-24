package com.darvader.smarthome.ledstrip.christmas

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * A tree drawn as its lights: every LED a dot at its measured place, coloured by an effect.
 * Shows the user's own tree on the tree screen, a small stand-in on the effect buttons and the
 * result of a scan.
 */
class TreeDotsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var shape: TreeShape = TreeShape.cone(48)
        set(value) {
            field = value
            colours = IntArray(value.count)
            order = null
            invalidate()
        }

    /** The effect to show; null shows which LEDs were measured (gold) and which filled in (grey). */
    var effect: TreeEffect? = null
        set(value) {
            field = value
            faceLettering()
            invalidate()
        }

    var amount = 1
        set(value) {
            field = value
            faceLettering()
            invalidate()
        }

    /** How fast the effect runs compared with its normal pace. */
    var pace = 1f

    /** Whether the effect moves. Still pictures show the effect at its [TreeEffect.stillTime]. */
    var playing = false
        set(value) {
            field = value && ValueAnimator.areAnimatorsEnabled()
            lastFrameNs = 0L
            invalidate()
        }

    /** Whether a horizontal drag turns the tree. */
    var turnable = false

    /** Dot radius in dp for an LED in the middle of the tree. */
    var dotDp = 2.2f

    private var turn = 0.5f
    private var colours = IntArray(shape.count)
    private var order: IntArray? = null
    private var depth = FloatArray(0)
    private var clock = 0f
    private var lastFrameNs = 0L
    private var dragX = 0f

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val measuredColour = ContextCompat.getColor(context, R.color.tree_candle)
    private val filledColour = ContextCompat.getColor(context, R.color.tree_moss)
    private val density = resources.displayMetrics.density

    /** Turns the tree to the side that is written on, so the text can be read. */
    private fun faceLettering() {
        if (effect?.lettering == true) turn = TreeEffects.facingAngle(amount)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = shape
        if (s.count == 0 || width == 0 || height == 0) return

        val active = effect
        if (active != null) {
            if (playing) {
                val now = System.nanoTime()
                if (lastFrameNs != 0L) clock += (now - lastFrameNs) / 1e9f * pace
                lastFrameNs = now
            }
            active.paint(s, if (playing) clock + active.stillTime else active.stillTime, amount, colours)
        } else {
            val flags = s.measured
            for (i in 0 until s.count) colours[i] = if (flags == null || flags[i]) measuredColour else filledColour
        }

        // Front view, turned around the trunk; the tree is fitted into the view.
        val c = cos(turn)
        val sn = sin(turn)
        if (depth.size != s.count) depth = FloatArray(s.count)
        for (i in 0 until s.count) depth[i] = -s.x[i] * sn + s.z[i] * c
        val sorted = order ?: IntArray(s.count) { it }.also { order = it }
        // Back to front, so near lights cover far ones. Insertion sort: the order barely changes.
        for (i in 1 until sorted.size) {
            val v = sorted[i]
            var j = i - 1
            while (j >= 0 && depth[sorted[j]] > depth[v]) {
                sorted[j + 1] = sorted[j]
                j--
            }
            sorted[j + 1] = v
        }
        val margin = dotDp * density * 3f
        val scale = minOf((height - 2 * margin) / 1.02f, (width - 2 * margin) / (2f * s.maxRadius))
        val centreX = width / 2f
        val bottom = height - margin - (height - 2 * margin - scale * 1.02f) / 2f
        val base = dotDp * density
        for (i in sorted) {
            val x = centreX + (s.x[i] * c + s.z[i] * sn) * scale
            val y = bottom - s.y[i] * scale
            val near = 1f + 0.9f * depth[i] / s.maxRadius * 0.5f
            val colour = colours[i]
            val r = (colour shr 16) and 0xFF
            val g = (colour shr 8) and 0xFF
            val b = colour and 0xFF
            val brightness = maxOf(r, maxOf(g, b))
            if (brightness < 24) {
                // A dark LED is still there: a faint dot keeps the shape of the tree readable.
                dot.color = filledColour
                dot.alpha = 70
                canvas.drawCircle(x, y, base * near * 0.7f, dot)
                continue
            }
            dot.color = colour
            dot.alpha = 40
            canvas.drawCircle(x, y, base * near * 2.1f, dot)
            dot.alpha = 255
            canvas.drawCircle(x, y, base * near, dot)
        }
        if (playing && active != null) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!turnable) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragX = event.x
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                turn += (event.x - dragX) / width * 3f
                dragX = event.x
                invalidate()
            }
        }
        return true
    }
}
