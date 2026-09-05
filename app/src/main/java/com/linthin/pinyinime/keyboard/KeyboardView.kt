package com.linthin.pinyinime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID
import androidx.core.content.ContextCompat
import com.linthin.pinyinime.R

class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKey(key: KeyDef)
        fun onKeyLongPress(key: KeyDef) {}
    }

    var listener: Listener? = null

    enum class Board { LETTERS, SYMBOLS1, SYMBOLS2, T9 }

    var board: Board = Board.LETTERS
        set(value) {
            field = value
            layout = when (value) {
                Board.LETTERS -> KeyboardLayouts.letters()
                Board.SYMBOLS1 -> KeyboardLayouts.symbolsPage1()
                Board.SYMBOLS2 -> KeyboardLayouts.symbolsPage2()
                Board.T9 -> KeyboardLayouts.t9()
            }
            keyRects.clear()
            if (width > 0 && height > 0) layoutKeys(width, height)
            invalidate()
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        }

    /** true = Chinese mode label 中, false = 英 */
    var chineseMode: Boolean = true
        set(value) {
            field = value
            invalidate()
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        }

    var shiftOn: Boolean = false
        set(value) {
            field = value
            invalidate()
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        }

    var capsLock: Boolean = false
        set(value) {
            field = value
            invalidate()
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        }

    private var layout: List<List<KeyDef>> = KeyboardLayouts.letters()
    private val keyRects = mutableListOf<Pair<KeyDef, RectF>>()

    private val keyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val pressedKeyIds = mutableSetOf<Int>()

    private val gap = dp(4f)
    private val corner = dp(6f)
    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
    private var longPressRunnable: Runnable? = null
    private var activeKeyIndex: Int = -1
    private var repeatFired: Boolean = false
    private var longPressFired: Boolean = false

    private val colorKey = context.getColor(R.color.key_bg)
    private val colorKeyPressed = context.getColor(R.color.key_bg_pressed)
    private val colorSpecial = context.getColor(R.color.key_bg_special)
    private val colorSpecialPressed = context.getColor(R.color.key_bg_special_pressed)
    private val colorEnter = context.getColor(R.color.key_bg_enter)
    private val colorEnterPressed = context.getColor(R.color.key_bg_enter_pressed)
    private val colorText = context.getColor(R.color.key_text)
    private val colorTextLight = context.getColor(R.color.key_text_light)
    private val colorHint = context.getColor(R.color.key_hint)
    private val primaryColor = context.getColor(R.color.primary)

    // Lucide vector icons for the special keys (no Unicode text glyphs).
    private val shiftIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_shift)!!
    private val capsLockIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_caps_lock)!!
    private val deleteIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_delete)!!
    private val copyIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_copy)!!
    private val pasteIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_paste)!!

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w, h)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    /**
     * Content-size measurement: the view shapes itself to its number of
     * rows (56dp each) instead of stretching to the whole IME window.
     * Without this, a custom View defaults to the full available height on
     * `wrap_content` — the reason the keyboard once covered the screen.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = layout.size
        val contentH =
            (dp(56f) * rows + gap * (rows + 1)).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(contentH, heightMeasureSpec)
        )
    }

    private fun layoutKeys(w: Int, h: Int) {
        keyRects.clear()
        if (w <= 0 || h <= 0) return
        val rows = layout
        val rowCount = rows.size
        val rowHeight = (h - gap * (rowCount + 1)) / rowCount
        var y = gap
        rows.forEach { row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val usable = w - gap * (row.size + 1)
            var x = gap
            row.forEach { key ->
                val kw = usable * (key.weight / totalWeight)
                keyRects += key to RectF(x, y, x + kw, y + rowHeight)
                x += kw + gap
            }
            y += rowHeight + gap
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (keyRects.isEmpty()) layoutKeys(width, height)

        keyRects.forEachIndexed { index, (key, rect) ->
            val pressed = pressedKeyIds.contains(index)
            keyBgPaint.color = when {
                key.isEnter && pressed -> colorEnterPressed
                key.isEnter -> colorEnter
                key.isSpecial && pressed -> colorSpecialPressed
                key.isSpecial -> colorSpecial
                pressed -> colorKeyPressed
                else -> colorKey
            }
            canvas.drawRoundRect(rect, corner, corner, keyBgPaint)

            // Shift / caps / delete / copy / paste are drawn as Lucide
            // vector icons.
            val icon = when (key.type) {
                KeyType.SHIFT -> if (capsLock) capsLockIcon else shiftIcon
                KeyType.DELETE -> deleteIcon
                KeyType.COPY -> copyIcon
                KeyType.PASTE -> pasteIcon
                else -> null
            }
            if (icon != null) {
                val size = (minOf(rect.width(), rect.height()) * 0.5f).coerceAtLeast(dp(18f))
                val left = rect.centerX() - size / 2
                val top = rect.centerY() - size / 2
                icon.mutate().setTint(
                    if (key.type == KeyType.SHIFT && (shiftOn || capsLock)) primaryColor else colorText
                )
                icon.setBounds(
                    left.toInt(), top.toInt(),
                    (left + size).toInt(), (top + size).toInt()
                )
                icon.draw(canvas)
                return@forEachIndexed
            }

            if (key.type == KeyType.T9_DIGIT) {
                // Keypad digit with the letter group caption below it.
                val cx = rect.centerX()
                keyTextPaint.color = colorText
                keyTextPaint.textSize = sp(18f)
                canvas.drawText(
                    key.label,
                    cx,
                    rect.centerY() - (keyTextPaint.descent() + keyTextPaint.ascent()) / 2 - dp(9f),
                    keyTextPaint
                )
                if (key.subLabel.isNotEmpty()) {
                    keyTextPaint.color = colorHint
                    keyTextPaint.textSize = sp(11f)
                    canvas.drawText(key.subLabel, cx, rect.centerY() + dp(14f), keyTextPaint)
                }
                return@forEachIndexed
            }

            val label = displayLabel(key)
            val textColor = if (key.isEnter) colorTextLight else colorText
            keyTextPaint.color = textColor

            val textSize = when {
                key.type == KeyType.SPACE -> sp(14f)
                key.type == KeyType.SYMBOL || key.type == KeyType.LETTER || key.type == KeyType.MODE -> sp(14f)
                key.type == KeyType.ENTER -> sp(14f)
                label.length > 2 -> sp(14f)
                else -> sp(20f)
            }
            keyTextPaint.textSize = textSize
            val cx = rect.centerX()
            val cy = rect.centerY() - (keyTextPaint.descent() + keyTextPaint.ascent()) / 2

            canvas.drawText(label, cx, cy, keyTextPaint)
        }
    }

    private fun displayLabel(key: KeyDef): String {
        return when (key.type) {
            KeyType.MODE -> if (chineseMode) "中" else "英"
            KeyType.SHIFT ->
                if (capsLock) context.getString(R.string.key_shift_caps) else context.getString(R.string.key_shift)
            KeyType.SPACE ->
                if (chineseMode && (board == Board.LETTERS || board == Board.T9)) "空格" else "space"
            KeyType.ENTER -> "确认"
            KeyType.DELETE -> context.getString(R.string.key_delete)
            KeyType.COPY -> context.getString(R.string.key_copy)
            KeyType.PASTE -> context.getString(R.string.key_paste)
            KeyType.T9_DIGIT ->
                if (key.subLabel.isEmpty()) key.label else "${key.label} ${key.subLabel}"
            KeyType.T9_SWITCH -> "九宫"
            KeyType.CHAR -> {
                if (board == Board.LETTERS && (shiftOn || capsLock)) key.outputShift else key.label
            }
            else -> key.label
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val idx = findKeyIndex(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (idx >= 0) {
                    activeKeyIndex = idx
                    repeatFired = false
                    longPressFired = false
                    pressedKeyIds.clear()
                    pressedKeyIds.add(idx)
                    invalidate()
                    val key = keyRects[idx].first
                    if (key.type == KeyType.DELETE) {
                        // Immediate first delete, then repeat while held
                        listener?.onKey(key)
                        repeatFired = true
                        startDeleteRepeat(key)
                    }
                    longPressRunnable = Runnable {
                        longPressFired = true
                        listener?.onKeyLongPress(key)
                    }
                    handler.postDelayed(longPressRunnable!!, 500)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (idx != activeKeyIndex) {
                    cancelRepeat()
                    cancelLongPressCallback()
                    pressedKeyIds.clear()
                    activeKeyIndex = if (idx >= 0) {
                        pressedKeyIds.add(idx)
                        idx
                    } else {
                        -1
                    }
                    repeatFired = false
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelLongPressCallback()
                cancelRepeat()
                if (event.actionMasked == MotionEvent.ACTION_UP &&
                    activeKeyIndex >= 0 &&
                    activeKeyIndex < keyRects.size &&
                    !repeatFired &&
                    !longPressFired
                ) {
                    listener?.onKey(keyRects[activeKeyIndex].first)
                }
                pressedKeyIds.clear()
                activeKeyIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startDeleteRepeat(key: KeyDef) {
        cancelRepeat()
        val rep = object : Runnable {
            override fun run() {
                repeatFired = true
                listener?.onKey(key)
                handler.postDelayed(this, 55)
            }
        }
        repeatRunnable = rep
        // First delete already fired on DOWN; start repeating after a short hold
        handler.postDelayed(rep, 350)
    }

    private fun cancelRepeat() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
    }

    private fun cancelLongPressCallback() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
    }

    /**
     * Cancels all pending touch tasks (delete repeat, long-press timer) and
     * resets pressed-state so a held key can't leak into the next input field.
     */
    fun cancelPendingActions() {
        cancelRepeat()
        cancelLongPressCallback()
        pressedKeyIds.clear()
        activeKeyIndex = -1
        repeatFired = false
        longPressFired = false
        invalidate()
    }

    private fun findKeyIndex(x: Float, y: Float): Int {
        keyRects.forEachIndexed { index, pair ->
            if (pair.second.contains(x, y)) return index
        }
        return -1
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    /**
     * Expose each key as a virtual accessibility node so TalkBack can read and
     * activate the custom-drawn keyboard.
     * Virtual ids are key index + 1; HOST_VIEW_ID is the keyboard container itself.
     */
    private val accessibilityProvider = object : AccessibilityNodeProvider() {

        @Suppress("DEPRECATION")
    override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == HOST_VIEW_ID) return createHostNode()
            val index = virtualViewId - 1
            if (index !in keyRects.indices) return null

            val (key, rect) = keyRects[index]
            val label = displayLabel(key)
            return AccessibilityNodeInfo.obtain().also { node ->
                node.setSource(this@KeyboardView, virtualViewId)
                node.packageName = context.packageName
                node.className = android.widget.Button::class.java.name
                node.text = label
                node.contentDescription = label
                node.isClickable = true
                node.isEnabled = true
                node.isVisibleToUser = true

                val loc = IntArray(2)
                getLocationOnScreen(loc)
                val dst = Rect()
                RectF(
                    loc[0] + rect.left, loc[1] + rect.top,
                    loc[0] + rect.right, loc[1] + rect.bottom
                ).round(dst)
                node.setBoundsInScreen(dst)
                node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            }
        }

        override fun performAction(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?
        ): Boolean {
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                val index = virtualViewId - 1
                if (index in keyRects.indices) {
                    listener?.onKey(keyRects[index].first)
                    return true
                }
            }
            return false
        }

        override fun findAccessibilityNodeInfosByText(
            text: String?,
            virtualViewId: Int
        ): MutableList<AccessibilityNodeInfo> = mutableListOf()

        @Suppress("DEPRECATION")
        private fun createHostNode(): AccessibilityNodeInfo {
            return AccessibilityNodeInfo.obtain().also { node ->
                node.packageName = context.packageName
                node.className = View::class.java.name
                node.isEnabled = true
                node.isVisibleToUser = true
                for (i in keyRects.indices) {
                    node.addChild(this@KeyboardView, i + 1)
                }
            }
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider =
        accessibilityProvider

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelRepeat()
        cancelLongPressCallback()
    }
}
