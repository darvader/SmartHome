package com.darvader.smarthome.ledstrip.christmas.scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls

/** Marks the detected LEDs on top of the camera preview. */
class ScanOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** One mark: position in view pixels, colour class and the LED number (-1 when unknown). */
    class Mark(val x: Float, val y: Float, val cls: Int, val led: Int)

    @Volatile private var marks: List<Mark> = emptyList()

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
    }

    /** May be called from any thread. */
    fun show(marks: List<Mark>) {
        this.marks = marks
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (mark in marks) {
            ring.color = when (mark.cls) {
                Cls.RED -> Color.rgb(255, 120, 120)
                Cls.BLUE -> Color.rgb(120, 170, 255)
                Cls.GREEN -> Color.rgb(120, 255, 120)
                else -> Color.rgb(255, 255, 0)
            }
            canvas.drawCircle(mark.x, mark.y, if (mark.led >= 0) 14f else 9f, ring)
            if (mark.led >= 0) canvas.drawText(mark.led.toString(), mark.x + 12f, mark.y - 12f, label)
        }
    }
}
