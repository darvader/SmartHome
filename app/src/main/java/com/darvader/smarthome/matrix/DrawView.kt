package com.darvader.smarthome.matrix

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.set
import com.darvader.smarthome.matrix.activity.LedMatrixActivity

/**
 * A zoom into the Mandelbrot set, 64 x 32 pixels like the matrix. Every time it is drawn it moves
 * on one step and the frame goes to the matrix.
 */
class DrawView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    // Hard edges: these are the matrix's pixels, not a photo.
    private val paint = Paint().apply { isFilterBitmap = false }
    private val ledMatrix: LedMatrix = LedMatrixActivity.ledMatrix
    private val maxX = 64
    private val maxY = 32
    private val target = RectF()

    var zoomMandelbrot = 150.0f / 10
    val MAX_ITER = 255 * 2

    val bitmap: Bitmap = Bitmap.createBitmap(maxX, maxY, Bitmap.Config.RGB_565)

    init {
        ledMatrix.pictureMode()
    }

    fun mandelbrot(bitmap: Bitmap) {
        zoomMandelbrot *= 1.01f
        for (y in 0 until maxY) {
            for (x in 0 until maxX) {
                var zx = 0.0
                var zy = 0.0
                val cX = (x - maxX / 2 - 11) / zoomMandelbrot
                val cY = (y - maxY / 2 - 2) / zoomMandelbrot
                var iter = MAX_ITER
                while (zx * zx + zy * zy < 4.0 && iter > 0) {
                    val tmp = zx * zx - zy * zy + cX
                    zy = 2.0 * zx * zy + cY
                    zx = tmp
                    iter--
                }
                bitmap.set(x, y, iter shl 8)
            }
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(width, resolveSize(width * maxY / maxX, heightSpec))
    }

    public override fun onDraw(canvas: Canvas) {
        mandelbrot(bitmap)
        target.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(bitmap, null, target, paint)
        ledMatrix.sendBitmap(bitmap)
    }
}
