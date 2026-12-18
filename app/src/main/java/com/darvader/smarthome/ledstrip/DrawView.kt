package com.darvader.smarthome.ledstrip

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import kotlin.math.abs

/**
 * What the microphone hears, as columns of lights: low notes on the left, high notes on the right,
 * louder is taller. The same values go to the LED strip.
 */
class DrawView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    @Volatile
    private var levels = FloatArray(COLUMNS)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lit = ContextCompat.getColor(context, R.color.lamp_gold)
    private val peak = ContextCompat.getColor(context, R.color.paper)
    private val unlit = ContextCompat.getColor(context, R.color.night_edge)

    public override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = levels
        val step = minOf(width.toFloat() / COLUMNS, height.toFloat() / ROWS)
        val left = (width - COLUMNS * step) / 2f
        val top = (height - ROWS * step) / 2f
        for (column in 0 until COLUMNS) {
            val tall = (current[column] * ROWS + 0.5f).toInt().coerceIn(0, ROWS)
            for (row in 0 until ROWS) {
                val x = left + (column + 0.5f) * step
                val y = top + (ROWS - row - 0.5f) * step
                if (row >= tall) {
                    paint.color = unlit
                    canvas.drawCircle(x, y, step * 0.17f, paint)
                    continue
                }
                paint.color = if (row == tall - 1) peak else lit
                paint.alpha = 46
                canvas.drawCircle(x, y, step * 0.74f, paint)
                paint.alpha = 255
                canvas.drawCircle(x, y, step * 0.36f, paint)
            }
        }
    }

    /** Takes a spectrum with values up to 255, of which the first 256 are used. Any thread. */
    fun setBuffer(buffer: FloatArray) {
        val next = FloatArray(COLUMNS)
        val bins = minOf(buffer.size, 256) / COLUMNS
        for (column in 0 until COLUMNS) {
            var loudest = 0f
            for (i in column * bins until (column + 1) * bins) loudest = maxOf(loudest, abs(buffer[i]))
            next[column] = (loudest / 255f).coerceIn(0f, 1f)
        }
        levels = next
        postInvalidateOnAnimation()
    }

    companion object {
        const val COLUMNS = 32
        const val ROWS = 14
    }
}
