package com.linthin.pinyinime.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import com.linthin.pinyinime.R
import com.linthin.pinyinime.prefs.ImePrefs
import kotlin.math.roundToInt

/** Decorative, responsive preview. It never opens an input connection or records text. */
internal class KeyboardAppearancePreview(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val density = resources.displayMetrics.density
    private var heightPercent = 100
    private var numberRow = false
    private var layout = ImePrefs.LAYOUT_QWERTY

    init {
        contentDescription = context.getString(R.string.settings_preview_theme)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun update(prefs: ImePrefs) {
        heightPercent = prefs.keyboardHeightPercent
        numberRow = prefs.numberRow
        layout = prefs.keyboardLayout
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val numberHeight = if (numberRow && layout == ImePrefs.LAYOUT_QWERTY) 25f else 0f
        // Keep the control below this view stationary while its slider is being dragged.
        val desiredHeight = ((224f + numberHeight) * density).roundToInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        roundRect(canvas, 0f, 0f, w, h, 22f, R.color.surface_muted)
        label(canvas, context.getString(R.string.settings_preview_label), 16f * density, 24f * density,
            10f, R.color.text_secondary)
        val layoutName = if (layout == ImePrefs.LAYOUT_T9) "T9" else "QWERTY"
        label(canvas, layoutName, w - 16f * density, 24f * density, 9f,
            R.color.primary, align = Paint.Align.RIGHT)
        label(canvas, context.getString(R.string.settings_preview_pinyin), 16f * density, 45f * density,
            10f, R.color.primary)
        label(canvas, context.getString(R.string.settings_preview_phrase), 16f * density, 65f * density,
            14f, R.color.on_surface, medium = true)

        val gap = 4f * density
        val left = 12f * density
        val availableWidth = w - left * 2f
        val numberHeight = if (numberRow && layout == ImePrefs.LAYOUT_QWERTY) 25f * density else 0f
        val availableRowsHeight = h - 89f * density - numberHeight
        val scaledRowsHeight = availableRowsHeight * heightPercent / ImePrefs.MAX_KEYBOARD_HEIGHT_PERCENT
        var top = 77f * density + (availableRowsHeight - scaledRowsHeight) / 2f
        val rowHeight = scaledRowsHeight / 4f
        fun row(keys: List<String>, inset: Float = 0f, keyHeight: Float = rowHeight) {
            val keyWidth = (availableWidth - inset * 2f - gap * (keys.size - 1)) / keys.size
            keys.forEachIndexed { index, key ->
                val x = left + inset + index * (keyWidth + gap)
                roundRect(canvas, x, top, x + keyWidth, top + keyHeight - gap, 5f, R.color.surface)
                label(canvas, key, x + keyWidth / 2f, top + (keyHeight - gap) / 2f,
                    if (keys.size < 5) 10f else 11f, R.color.on_surface,
                    align = Paint.Align.CENTER, centered = true)
            }
            top += keyHeight
        }
        if (layout == ImePrefs.LAYOUT_T9) {
            row(listOf("1", "2 abc", "3 def"))
            row(listOf("4 ghi", "5 jkl", "6 mno"))
            row(listOf("7 pqrs", "8 tuv", "9 wxyz"))
        } else {
            if (numberRow) row("1234567890".map(Char::toString), keyHeight = 25f * density)
            row("qwertyuiop".map(Char::toString))
            row("asdfghjkl".map(Char::toString), availableWidth * 0.045f)
            row("zxcvbnm".map(Char::toString), availableWidth * 0.14f)
        }
        val fractions = listOf(0.13f, 0.18f, 0.49f, 0.20f)
        val labels = listOf("123", context.getString(R.string.settings_preview_language),
            context.getString(R.string.settings_preview_space), context.getString(R.string.settings_preview_confirm))
        var x = left
        fractions.forEachIndexed { index, fraction ->
            val keyWidth = (availableWidth - gap * 3f) * fraction
            roundRect(canvas, x, top, x + keyWidth, top + rowHeight - gap, 5f,
                if (index == 3) R.color.action_bg else R.color.surface)
            label(canvas, labels[index], x + keyWidth / 2f, top + (rowHeight - gap) / 2f,
                9f, if (index == 3) R.color.action_text else R.color.on_surface,
                align = Paint.Align.CENTER, centered = true)
            x += keyWidth + gap
        }
    }

    private fun roundRect(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
                          radius: Float, colorRes: Int) {
        paint.color = ContextCompat.getColor(context, colorRes)
        paint.style = Paint.Style.FILL
        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, radius * density, radius * density, paint)
    }

    private fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, colorRes: Int,
                      medium: Boolean = false, align: Paint.Align = Paint.Align.LEFT,
                      centered: Boolean = false) {
        paint.color = ContextCompat.getColor(context, colorRes)
        paint.textSize = size * density
        paint.typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        paint.textAlign = align
        val baseline = if (centered) y - (paint.ascent() + paint.descent()) / 2f else y
        canvas.drawText(value, x, baseline, paint)
    }
}
