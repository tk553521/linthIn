package com.linthin.pinyinime.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.linthin.pinyinime.R
import kotlin.math.abs

/**
 * A compact native keyboard. The view owns touch/feedback and presentation;
 * the input-method service owns composition, cursor movement and preferences.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKey(key: KeyDef)
        fun onKeyLongPress(key: KeyDef) {}
        fun onMoveCursor(delta: Int) {}
    }

    var listener: Listener? = null

    enum class Board { LETTERS, SYMBOLS1, SYMBOLS2, T9, NUMBER }

    var board: Board = Board.LETTERS
        set(value) {
            if (field == value) return
            field = value
            rebuildLayout()
        }

    var numberRowEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (board == Board.LETTERS) rebuildLayout()
        }

    var keyboardHeightPercent: Int = 100
        set(value) {
            val bounded = value.coerceIn(80, 120)
            if (field == bounded) return
            field = bounded
            cancelPendingActions()
            requestLayout()
        }

    var phoneMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (board == Board.NUMBER) rebuildLayout()
        }

    var hapticEnabled: Boolean = true
    var soundEnabled: Boolean = false

    var enterLabel: String = "换行"
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            announceContentChanged()
        }

    var returnLabel: String = "ABC"
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            announceContentChanged()
        }

    var chineseMode: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            announceContentChanged()
        }

    var shiftOn: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            announceContentChanged()
        }

    var capsLock: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            announceContentChanged()
        }

    private var layout: List<List<KeyDef>> = KeyboardLayouts.letters()
    private val keyRects = mutableListOf<Pair<KeyDef, RectF>>()
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val drawRect = RectF()
    private val textTypeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val gap = dp(5f)
    private val corner = dp(10f)
    private val colorText = context.getColor(R.color.key_text)
    private val colorTextLight = context.getColor(R.color.key_text_light)
    private val colorHint = context.getColor(R.color.key_hint)
    private val colorPrimary = context.getColor(R.color.primary)
    private val colorKey = context.getColor(R.color.key_bg)
    private val colorKeyPressed = context.getColor(R.color.key_bg_pressed)
    private val colorSpecial = context.getColor(R.color.key_bg_special)
    private val colorSpecialPressed = context.getColor(R.color.key_bg_special_pressed)
    private val colorEnter = context.getColor(R.color.key_bg_enter)
    private val colorEnterPressed = context.getColor(R.color.key_bg_enter_pressed)
    private val colorShadow = ColorUtils.setAlphaComponent(colorText, 15)

    // All pictograms use the project's Lucide vector drawables.
    private val shiftIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_shift)!!.mutate()
    private val capsLockIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_caps_lock)!!.mutate()
    private val deleteIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_delete)!!.mutate()
    private val copyIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_copy)!!.mutate()
    private val pasteIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_paste)!!.mutate()

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
    private var longPressRunnable: Runnable? = null
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var activeKeyIndex = -1
    private var repeatFired = false
    private var longPressFired = false
    private var downX = 0f
    private var downY = 0f
    private var cursorMode = false
    private var cursorLastX = 0f

    private var releaseAnimator: ValueAnimator? = null
    private var releasedKeyIndex = -1
    private var releaseAmount = 0f
    private var accessibilityFocusId = View.NO_ID
    private var hoveredKeyId = View.NO_ID
    private val accessibilityManager =
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    init {
        // Letter and phone layouts keep their familiar order in RTL host apps too.
        layoutDirection = LAYOUT_DIRECTION_LTR
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun rebuildLayout() {
        cancelPendingActions()
        layout = when (board) {
            Board.LETTERS -> KeyboardLayouts.letters(numberRowEnabled)
            Board.SYMBOLS1 -> KeyboardLayouts.symbolsPage1()
            Board.SYMBOLS2 -> KeyboardLayouts.symbolsPage2()
            Board.T9 -> KeyboardLayouts.t9()
            Board.NUMBER -> KeyboardLayouts.numbers(phoneMode)
        }
        keyRects.clear()
        accessibilityFocusId = View.NO_ID
        if (width > 0 && height > 0) layoutKeys(width, height)
        requestLayout()
        invalidate()
        announceContentChanged()
    }

    /** Number rows are shorter; landscape layouts leave useful room for the editor. */
    private fun rowWeight(index: Int): Float =
        if (board == Board.LETTERS && numberRowEnabled && index == 0) 0.76f else 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rowHeight = dp(if (landscape) 38f else 52f) * keyboardHeightPercent / 100f
        val rowUnits = layout.indices.sumOf { rowWeight(it).toDouble() }.toFloat()
        val desiredHeight =
            (rowHeight * rowUnits + gap * (layout.size + 1)).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(maxOf(suggestedMinimumWidth, dp(280f).toInt()), widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cancelPendingActions()
        layoutKeys(w, h)
        announceContentChanged()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Padding can change without changing the view's outer dimensions.
        layoutKeys(width, height)
    }

    private fun layoutKeys(w: Int, h: Int) {
        keyRects.clear()
        val contentWidth = (w - paddingLeft - paddingRight).toFloat()
        val contentHeight = (h - paddingTop - paddingBottom).toFloat()
        if (contentWidth <= 0f || contentHeight <= gap * (layout.size + 1)) return
        val rowUnits = layout.indices.sumOf { rowWeight(it).toDouble() }.toFloat()
        val rowUnitHeight = (contentHeight - gap * (layout.size + 1)) / rowUnits
        var y = paddingTop + gap
        layout.forEachIndexed { rowIndex, row ->
            val rowHeight = rowUnitHeight * rowWeight(rowIndex)
            // Keep ASDF centered at the same key width as QWERTY.
            val inset = if (
                board == Board.LETTERS && row.size == 9 &&
                row.all { it.type == KeyType.CHAR }
            ) (contentWidth - gap) / 20f else 0f
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val usableWidth = (contentWidth - inset * 2 - gap * (row.size + 1)).coerceAtLeast(0f)
            var x = paddingLeft + gap + inset
            row.forEach { key ->
                val keyWidth = usableWidth * key.weight / totalWeight
                keyRects += key to RectF(x, y, x + keyWidth, y + rowHeight)
                x += keyWidth + gap
            }
            y += rowHeight + gap
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (keyRects.isEmpty()) layoutKeys(width, height)
        keyRects.forEachIndexed { index, (key, rect) ->
            val press = when (index) {
                activeKeyIndex -> 1f
                releasedKeyIndex -> releaseAmount
                else -> 0f
            }
            val baseColor = when {
                key.isEnter -> colorEnter
                key.isSpecial -> colorSpecial
                else -> colorKey
            }
            val pressedColor = when {
                key.isEnter -> colorEnterPressed
                key.isSpecial -> colorSpecialPressed
                else -> colorKeyPressed
            }
            drawRect.set(rect)
            drawRect.offset(0f, dp(1.25f))
            shadowPaint.color = colorShadow
            canvas.drawRoundRect(drawRect, corner, corner, shadowPaint)
            drawRect.set(rect)
            drawRect.offset(0f, dp(0.9f) * press)
            backgroundPaint.color = ColorUtils.blendARGB(baseColor, pressedColor, press)
            canvas.drawRoundRect(drawRect, corner, corner, backgroundPaint)

            if (accessibilityFocusId == index + 1) {
                focusPaint.color = colorPrimary
                canvas.drawRoundRect(drawRect, corner, corner, focusPaint)
            }

            val icon = when (key.type) {
                KeyType.SHIFT -> if (capsLock) capsLockIcon else shiftIcon
                KeyType.DELETE -> deleteIcon
                KeyType.COPY -> copyIcon
                KeyType.PASTE -> pasteIcon
                else -> null
            }
            if (icon != null) {
                drawIcon(canvas, icon, key, drawRect)
            } else if (key.type == KeyType.T9_DIGIT) {
                drawKeypadLabel(canvas, key, drawRect)
            } else {
                drawTextLabel(canvas, key, drawRect)
            }
        }
    }

    private fun drawIcon(canvas: Canvas, icon: Drawable, key: KeyDef, rect: RectF) {
        val size = minOf(dp(23f), rect.width() * 0.53f, rect.height() * 0.53f)
        icon.setTint(
            if (key.type == KeyType.SHIFT && (shiftOn || capsLock)) colorPrimary else colorText
        )
        icon.setBounds(
            (rect.centerX() - size / 2).toInt(),
            (rect.centerY() - size / 2).toInt(),
            (rect.centerX() + size / 2).toInt(),
            (rect.centerY() + size / 2).toInt()
        )
        icon.draw(canvas)
        if (key.type == KeyType.SHIFT && (shiftOn || capsLock)) {
            backgroundPaint.color = colorPrimary
            canvas.drawCircle(rect.centerX(), rect.bottom - dp(5f), dp(1.5f), backgroundPaint)
        }
    }

    private fun drawKeypadLabel(canvas: Canvas, key: KeyDef, rect: RectF) {
        textPaint.color = colorText
        textPaint.typeface = mediumTypeface
        textPaint.textSize = minOf(sp(23f), rect.height() * 0.45f)
        canvas.drawText(
            key.label, rect.centerX(), baseline(rect.centerY() - rect.height() * 0.14f), textPaint
        )
        textPaint.color = colorHint
        textPaint.typeface = textTypeface
        textPaint.textSize = minOf(sp(10f), rect.height() * 0.2f)
        canvas.drawText(key.subLabel, rect.centerX(), baseline(rect.centerY() + rect.height() * 0.26f), textPaint)
    }

    private fun drawTextLabel(canvas: Canvas, key: KeyDef, rect: RectF) {
        val label = when {
            cursorMode && key.type == KeyType.SPACE -> "移动光标"
            else -> displayLabel(key)
        }
        textPaint.typeface = if (key.isSpecial || key.isEnter) mediumTypeface else textTypeface
        textPaint.color = if (key.isEnter) colorTextLight else colorText
        textPaint.textSize = sp(
            when {
                key.type == KeyType.SPACE -> 14f
                key.type == KeyType.MODE -> 12f
                key.isSpecial || key.type == KeyType.ENTER -> 14f
                board == Board.NUMBER && key.output.firstOrNull()?.isDigit() == true -> 24f
                label.length > 2 -> 14f
                key.output.firstOrNull()?.isDigit() == true -> 18f
                else -> 21f
            }
        )
        textPaint.textSize = minOf(textPaint.textSize, rect.height() * 0.53f)
        // Preserve labels at large system font scales and on narrow windows.
        while (textPaint.measureText(label) > rect.width() - dp(8f) && textPaint.textSize > sp(10f)) {
            textPaint.textSize -= sp(1f)
        }
        val hasSpaceHint = key.type == KeyType.SPACE && rect.width() >= dp(94f) && rect.height() >= dp(44f)
        val centerY = rect.centerY() + when {
            hasSpaceHint -> -dp(6f)
            key.subLabel.isNotEmpty() -> dp(2f)
            else -> 0f
        }
        canvas.drawText(label, rect.centerX(), baseline(centerY), textPaint)

        if (hasSpaceHint) {
            textPaint.color = colorHint
            textPaint.typeface = textTypeface
            textPaint.textSize = sp(9f)
            canvas.drawText(
                if (cursorMode) "左右滑动" else "滑动定位",
                rect.centerX(), baseline(rect.centerY() + dp(12f)), textPaint
            )
        } else if (key.subLabel.isNotEmpty()) {
            textPaint.color = colorHint
            textPaint.typeface = mediumTypeface
            textPaint.textSize = sp(9f)
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(key.subLabel, rect.right - dp(5f), rect.top + dp(11f), textPaint)
            textPaint.textAlign = Paint.Align.CENTER
        }
    }

    private fun baseline(centerY: Float): Float =
        centerY - (textPaint.descent() + textPaint.ascent()) / 2

    private fun displayLabel(key: KeyDef): String = when (key.type) {
        KeyType.MODE -> if (chineseMode) "中 / 英" else "英 / 中"
        KeyType.SHIFT -> if (capsLock) "大写锁定" else "大写"
        KeyType.DELETE -> "删除"
        KeyType.SPACE -> if (chineseMode) "空格" else "space"
        KeyType.ENTER -> enterLabel.ifBlank { "换行" }
        KeyType.LETTER -> returnLabel.ifBlank { "ABC" }
        KeyType.COPY -> "复制"
        KeyType.PASTE -> "粘贴"
        KeyType.COMMA, KeyType.PERIOD -> if (chineseMode) key.output else key.outputShift
        KeyType.T9_SWITCH -> "九宫格"
        KeyType.CHAR -> if (board == Board.LETTERS && (shiftOn || capsLock)) key.outputShift else key.label
        else -> key.label
    }

    private fun accessibleLabel(key: KeyDef): String = when (key.type) {
        KeyType.MODE -> if (chineseMode) "当前中文，切换英文" else "当前英文，切换中文"
        KeyType.SPACE -> "空格，左右滑动移动光标"
        KeyType.SHIFT -> if (capsLock) "关闭大写锁定" else "大写，长按锁定"
        KeyType.T9_DIGIT -> key.label + "，" + key.subLabel + "，长按输入数字"
        else -> displayLabel(key) +
            if (key.longPressOutput.isNotEmpty()) "，长按输入 " + key.longPressOutput else ""
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPendingActions()
                beginTouch(event, event.actionIndex)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Resolve the first finger before tracking the second. Fast alternating
                // thumb taps must not be silently dropped or committed in reverse order.
                finishTouch(commit = true)
                beginTouch(event, event.actionIndex)
            }
            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex >= 0) moveTouch(event.getX(pointerIndex), event.getY(pointerIndex))
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    moveTouch(event.getX(event.actionIndex), event.getY(event.actionIndex))
                    finishTouch(commit = true)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelPendingActions()
            else -> return super.onTouchEvent(event)
        }
        return true
    }

    private fun beginTouch(event: MotionEvent, pointerIndex: Int) {
        activePointerId = event.getPointerId(pointerIndex)
        downX = event.getX(pointerIndex)
        downY = event.getY(pointerIndex)
        cursorLastX = downX
        activeKeyIndex = findKeyIndex(downX, downY)
        repeatFired = false
        longPressFired = false
        cursorMode = false
        if (activeKeyIndex >= 0) {
            feedback()
            armKey(activeKeyIndex)
        }
        invalidate()
    }

    private fun armKey(index: Int) {
        val key = keyRects.getOrNull(index)?.first ?: return
        if (key.type == KeyType.DELETE) {
            repeatFired = true
            listener?.onKey(key)
            startDeleteRepeat(key, index, activePointerId)
        } else if (supportsLongPress(key)) {
            longPressRunnable = Runnable {
                if (activeKeyIndex == index && !cursorMode) {
                    longPressFired = true
                    dispatchLongPress(key)
                    invalidate()
                }
            }.also { handler.postDelayed(it, 500L) }
        }
    }

    private fun moveTouch(x: Float, y: Float) {
        val key = keyRects.getOrNull(activeKeyIndex)?.first
        if (!longPressFired && key?.type == KeyType.SPACE &&
            (cursorMode || (abs(x - downX) >= dp(18f) && abs(x - downX) > abs(y - downY) * 1.2f))
        ) {
            if (!cursorMode) {
                cursorMode = true
                cancelCallbacks()
                if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            val steps = ((x - cursorLastX) / dp(12f)).toInt()
            if (steps != 0) {
                cursorLastX += steps * dp(12f)
                listener?.onMoveCursor(steps)
            }
            invalidate()
            return
        }
        if (longPressFired) return
        val nextIndex = findKeyIndex(x, y)
        if (nextIndex != activeKeyIndex) {
            cancelCallbacks()
            activeKeyIndex = nextIndex
            repeatFired = false
            longPressFired = false
            // Moving onto a key still supports long press and held delete.
            if (nextIndex >= 0) armKey(nextIndex)
            invalidate()
        }
    }

    private fun finishTouch(commit: Boolean) {
        val index = activeKeyIndex
        val key = keyRects.getOrNull(index)?.first
        val shouldCommit = commit && key != null && !repeatFired && !longPressFired && !cursorMode
        cancelCallbacks()
        activePointerId = MotionEvent.INVALID_POINTER_ID
        activeKeyIndex = -1
        cursorMode = false
        repeatFired = false
        longPressFired = false
        if (shouldCommit && key != null) {
            performClick()
            listener?.onKey(key)
            sendKeyAccessibilityEvent(index + 1, AccessibilityEvent.TYPE_VIEW_CLICKED)
        }
        if (key != null && keyRects.getOrNull(index)?.first == key) animateRelease(index)
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun supportsLongPress(key: KeyDef): Boolean =
        key.type == KeyType.SHIFT || key.longPressOutput.isNotEmpty()

    private fun dispatchLongPress(key: KeyDef) {
        if (key.type == KeyType.SHIFT) {
            listener?.onKeyLongPress(key)
        } else if (key.longPressOutput.isNotEmpty()) {
            // Alternate digits are direct CHAR input even on the T9 board.
            listener?.onKey(
                KeyDef(KeyType.CHAR, key.longPressOutput, outputShift = key.longPressOutput)
            )
        }
        if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun feedback() {
        if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (soundEnabled) playSoundEffect(SoundEffectConstants.CLICK)
    }

    private fun startDeleteRepeat(key: KeyDef, index: Int, pointerId: Int) {
        val repeat = object : Runnable {
            override fun run() {
                if (activeKeyIndex != index || activePointerId != pointerId) return
                repeatFired = true
                listener?.onKey(key)
                if (activeKeyIndex == index && activePointerId == pointerId) {
                    handler.postDelayed(this, 60L)
                }
            }
        }
        repeatRunnable = repeat
        handler.postDelayed(repeat, 350L)
    }

    private fun cancelCallbacks() {
        repeatRunnable?.let(handler::removeCallbacks)
        longPressRunnable?.let(handler::removeCallbacks)
        repeatRunnable = null
        longPressRunnable = null
    }

    private fun animateRelease(index: Int) {
        releaseAnimator?.cancel()
        releasedKeyIndex = -1
        releaseAmount = 0f
        if (!isAttachedToWindow || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return
        releasedKeyIndex = index
        releaseAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 110L
            addUpdateListener {
                releaseAmount = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** No repeat, long press or stale pressed state may escape an editor session. */
    fun cancelPendingActions() {
        cancelCallbacks()
        activePointerId = MotionEvent.INVALID_POINTER_ID
        activeKeyIndex = -1
        repeatFired = false
        longPressFired = false
        cursorMode = false
        releaseAnimator?.cancel()
        releaseAnimator = null
        releasedKeyIndex = -1
        releaseAmount = 0f
        invalidate()
    }

    private fun findKeyIndex(x: Float, y: Float): Int {
        if (x < 0f || y < 0f || x >= width || y >= height) return -1
        var nearestIndex = -1
        var nearestDistance = dp(10f) * dp(10f)
        keyRects.forEachIndexed { index, (_, rect) ->
            if (rect.contains(x, y)) return index
            // Small visual gutters should not turn otherwise accurate taps into misses.
            val dx = maxOf(rect.left - x, 0f, x - rect.right)
            val dy = maxOf(rect.top - y, 0f, y - rect.bottom)
            val distance = dx * dx + dy * dy
            if (distance < nearestDistance) {
                nearestIndex = index
                nearestDistance = distance
            }
        }
        return nearestIndex
    }

    private fun announceContentChanged() {
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    private fun sendKeyAccessibilityEvent(virtualId: Int, type: Int) {
        if (!accessibilityManager.isEnabled || virtualId <= 0) return
        val event = AccessibilityEvent.obtain(type).apply {
            packageName = context.packageName
            className = android.widget.Button::class.java.name
            setSource(this@KeyboardView, virtualId)
            keyRects.getOrNull(virtualId - 1)?.first?.let { contentDescription = accessibleLabel(it) }
        }
        parent?.requestSendAccessibilityEvent(this, event)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (!accessibilityManager.isTouchExplorationEnabled) return super.dispatchHoverEvent(event)
        val nextId = when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE ->
                findKeyIndex(event.x, event.y).takeIf { it >= 0 }?.plus(1) ?: View.NO_ID
            MotionEvent.ACTION_HOVER_EXIT -> View.NO_ID
            else -> return super.dispatchHoverEvent(event)
        }
        if (hoveredKeyId != nextId) {
            if (nextId != View.NO_ID) sendKeyAccessibilityEvent(nextId, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
            if (hoveredKeyId != View.NO_ID) sendKeyAccessibilityEvent(hoveredKeyId, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
            hoveredKeyId = nextId
        }
        return true
    }

    private val accessibilityProvider = object : AccessibilityNodeProvider() {
        @Suppress("DEPRECATION")
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == HOST_VIEW_ID) {
                return AccessibilityNodeInfo.obtain(this@KeyboardView).also { node ->
                    onInitializeAccessibilityNodeInfo(node)
                    node.className = View::class.java.name
                    for (i in keyRects.indices) node.addChild(this@KeyboardView, i + 1)
                }
            }
            val index = virtualViewId - 1
            val (key, rect) = keyRects.getOrNull(index) ?: return null
            return AccessibilityNodeInfo.obtain().also { node ->
                node.setSource(this@KeyboardView, virtualViewId)
                node.setParent(this@KeyboardView)
                node.packageName = context.packageName
                node.className = android.widget.Button::class.java.name
                node.text = displayLabel(key)
                node.contentDescription = accessibleLabel(key)
                node.isClickable = true
                node.isFocusable = true
                node.isEnabled = this@KeyboardView.isEnabled
                node.isVisibleToUser = this@KeyboardView.isShown
                node.isAccessibilityFocused = accessibilityFocusId == virtualViewId
                node.isSelected = key.type == KeyType.SHIFT && (shiftOn || capsLock)
                val bounds = Rect()
                rect.round(bounds)
                node.setBoundsInParent(bounds)
                val location = IntArray(2)
                getLocationOnScreen(location)
                bounds.offset(location[0], location[1])
                node.setBoundsInScreen(bounds)
                node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                node.addAction(
                    if (node.isAccessibilityFocused) AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                    else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS
                )
                if (supportsLongPress(key)) {
                    node.isLongClickable = true
                    node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
                }
            }
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (!this@KeyboardView.isEnabled) return false
            val key = keyRects.getOrNull(virtualViewId - 1)?.first ?: return false
            when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> {
                    feedback()
                    listener?.onKey(key)
                    sendKeyAccessibilityEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                }
                AccessibilityNodeInfo.ACTION_LONG_CLICK -> {
                    if (!supportsLongPress(key)) return false
                    dispatchLongPress(key)
                }
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (accessibilityFocusId == virtualViewId) return false
                    if (accessibilityFocusId != View.NO_ID) {
                        sendKeyAccessibilityEvent(accessibilityFocusId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                    }
                    accessibilityFocusId = virtualViewId
                    sendKeyAccessibilityEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                    invalidate()
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (accessibilityFocusId != virtualViewId) return false
                    accessibilityFocusId = View.NO_ID
                    sendKeyAccessibilityEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                    invalidate()
                }
                else -> return false
            }
            return true
        }

        override fun findAccessibilityNodeInfosByText(
            text: String?,
            virtualViewId: Int
        ): MutableList<AccessibilityNodeInfo> {
            if (text.isNullOrBlank()) return mutableListOf()
            return keyRects.indices.filter { accessibleLabel(keyRects[it].first).contains(text, ignoreCase = true) }
                .mapNotNull { createAccessibilityNodeInfo(it + 1) }.toMutableList()
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = accessibilityProvider

    override fun onDetachedFromWindow() {
        cancelPendingActions()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
