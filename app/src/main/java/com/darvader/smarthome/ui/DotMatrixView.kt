package com.darvader.smarthome.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R

/**
 * A grid of glowing dots. It shows numbers the way the LED matrix does (score, time, counter) and
 * small pictures of the other lights in the house.
 */
class DotMatrixView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Text in dot characters. Setting it replaces a picture set with [show]. */
    var text: CharSequence = ""
        set(value) {
            if (field.toString() == value.toString() && picture == null) return
            field = value.toString()
            picture = null
            contentDescription = value
            requestLayout()
            invalidate()
        }

    var colour: Int = ContextCompat.getColor(context, R.color.lamp_gold)
        set(value) {
            field = value
            invalidate()
        }

    /** Width of the grid in dots; 0 follows the content. Keeps the dot size steady while text changes. */
    var columns = 0
        set(value) {
            field = value
            requestLayout()
        }

    /** Distance between dots in pixels; 0 fills the width. */
    var pitch = 0f
        set(value) {
            field = value
            requestLayout()
        }

    var showUnlit = true
    var alignStart = false

    private var picture: IntArray? = null
    private var pictureColumns = 0
    private var pictureRows = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val unlit = ContextCompat.getColor(context, R.color.night_edge)

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.DotMatrixView)
            colour = a.getColor(R.styleable.DotMatrixView_dotColour, colour)
            columns = a.getInt(R.styleable.DotMatrixView_dotColumns, 0)
            pitch = a.getDimension(R.styleable.DotMatrixView_dotPitch, 0f)
            showUnlit = a.getBoolean(R.styleable.DotMatrixView_dotShowUnlit, true)
            alignStart = a.getBoolean(R.styleable.DotMatrixView_dotAlignStart, false)
            a.getString(R.styleable.DotMatrixView_dotText)?.let { text = it }
            a.recycle()
        }
    }

    /** Shows a picture: [cells] holds one colour per dot, row by row; 0 is an unlit dot. */
    fun show(cells: IntArray, columns: Int) {
        val changed = pictureColumns != columns || picture?.size != cells.size
        picture = cells
        pictureColumns = columns
        pictureRows = if (columns > 0) cells.size / columns else 0
        if (changed) requestLayout()
        invalidate()
    }

    private fun contentColumns() = if (picture != null) pictureColumns else DotFont.width(text)
    private fun gridColumns() = maxOf(columns, contentColumns(), 1)
    private fun gridRows() = if (picture != null) maxOf(pictureRows, 1) else DotFont.ROWS

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val cols = gridColumns()
        val rows = gridRows()
        val padX = paddingLeft + paddingRight
        val padY = paddingTop + paddingBottom
        val widthMode = MeasureSpec.getMode(widthSpec)
        val available = MeasureSpec.getSize(widthSpec)
        val width = when {
            widthMode == MeasureSpec.EXACTLY -> available
            pitch > 0f && widthMode == MeasureSpec.AT_MOST -> minOf(available, (cols * pitch).toInt() + padX)
            pitch > 0f -> (cols * pitch).toInt() + padX
            else -> available
        }
        val step = if (pitch > 0f) minOf(pitch, (width - padX).toFloat() / cols) else (width - padX).toFloat() / cols
        setMeasuredDimension(width, resolveSize((rows * step).toInt() + padY, heightSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cols = gridColumns()
        val rows = gridRows()
        val w = (width - paddingLeft - paddingRight).toFloat()
        val h = (height - paddingTop - paddingBottom).toFloat()
        if (w <= 0f || h <= 0f) return
        var step = minOf(w / cols, h / rows)
        if (pitch > 0f) step = minOf(step, pitch)
        val left = paddingLeft + if (alignStart) 0f else (w - cols * step) / 2f
        val top = paddingTop + (h - rows * step) / 2f
        val cells = picture
        val shift = if (cells == null) (cols - contentColumns()) / 2 else 0
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val c = if (cells != null) {
                    if (col < pictureColumns) cells[row * pictureColumns + col] else 0
                } else {
                    if (DotFont.lit(text, col - shift, row)) colour else 0
                }
                val x = left + (col + 0.5f) * step
                val y = top + (row + 0.5f) * step
                if (c == 0) {
                    if (!showUnlit) continue
                    paint.color = unlit
                    canvas.drawCircle(x, y, step * 0.17f, paint)
                    continue
                }
                paint.color = c
                paint.alpha = 46
                canvas.drawCircle(x, y, step * 0.74f, paint)
                paint.alpha = 255
                canvas.drawCircle(x, y, step * 0.36f, paint)
            }
        }
    }
}
