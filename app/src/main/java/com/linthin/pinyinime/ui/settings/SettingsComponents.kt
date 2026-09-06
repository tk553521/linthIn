package com.linthin.pinyinime.ui.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import com.linthin.pinyinime.R
import kotlin.math.roundToInt

/** Small, shared native primitives for the four preference sections. */
internal class SettingsComponents(private val context: Context) {
    fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()
    fun color(resource: Int): Int = ContextCompat.getColor(context, resource)

    fun text(value: CharSequence, size: Float = 16f, colorRes: Int = R.color.on_surface,
             medium: Boolean = false): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(colorRes))
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    fun text(resource: Int, size: Float = 16f, colorRes: Int = R.color.on_surface,
             medium: Boolean = false): TextView = text(context.getString(resource), size, colorRes, medium)

    fun rounded(colorRes: Int, radius: Int = 16): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radius).toFloat()
        setColor(color(colorRes))
    }

    fun ripple(colorRes: Int = R.color.app_bg, radius: Int = 14): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(ColorUtils.setAlphaComponent(color(R.color.primary), 25)),
        rounded(colorRes, radius), null
    )

    fun column(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun horizontal(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun add(parent: LinearLayout, view: View, top: Int = 0, bottom: Int = 0) {
        parent.addView(view, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(top); bottomMargin = dp(bottom) })
    }

    fun divider(parent: LinearLayout, top: Int = 0, bottom: Int = 0) {
        parent.addView(View(context).apply { setBackgroundColor(color(R.color.candidate_divider)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(top); bottomMargin = dp(bottom)
            })
    }

    fun intro(parent: LinearLayout, eyebrow: Int, title: Int, description: Int) {
        add(parent, text(eyebrow, 10f, R.color.primary, true).apply { letterSpacing = 0.15f })
        add(parent, text(title, 29f, medium = true).apply {
            letterSpacing = -0.025f
            ViewCompat.setAccessibilityHeading(this, true)
        }, top = 12)
        add(parent, text(description, 14f, R.color.text_secondary), top = 10, bottom = 28)
    }

    fun heading(parent: LinearLayout, label: Int, top: Int = 26) {
        add(parent, text(label, 12f, R.color.primary, true).apply {
            letterSpacing = 0.06f
            ViewCompat.setAccessibilityHeading(this, true)
        }, top = top, bottom = 8)
    }

    fun label(parent: LinearLayout, title: Int, description: Int? = null, top: Int = 0) {
        add(parent, text(title, 16f, medium = true), top = top)
        description?.let { add(parent, text(it, 13f, R.color.text_secondary), top = 6) }
    }

    fun choices(options: List<Pair<String, Int>>, selected: String,
                onSelected: (String) -> Unit): LinearLayout {
        val group = horizontal().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = rounded(R.color.surface_muted, 17)
        }
        val buttons = mutableListOf<Pair<String, TextView>>()
        fun update(value: String) {
            buttons.forEach { (key, button) ->
                button.isSelected = key == value
                button.background = ripple(if (button.isSelected) R.color.surface else R.color.surface_muted, 13)
                button.setTextColor(color(if (button.isSelected) R.color.on_surface else R.color.text_secondary))
                button.elevation = if (button.isSelected) dp(1).toFloat() else 0f
            }
        }
        options.forEach { (value, label) ->
            val button = text(label, 14f, medium = true).apply {
                id = View.generateViewId()
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(4), dp(12), dp(4), dp(12))
                isFocusable = true
                isClickable = true
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.RadioButton"
                        info.isCheckable = true
                        info.isChecked = host.isSelected
                    }
                }
                setOnClickListener {
                    if (!isSelected) {
                        update(value)
                        onSelected(value)
                    }
                }
            }
            buttons += value to button
            group.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        update(selected)
        return group
    }

    fun toggle(title: Int, summary: Int, checked: Boolean, enabled: Boolean = true,
               onChanged: (Boolean) -> Unit): LinearLayout {
        val row = horizontal().apply {
            minimumHeight = dp(88)
            setPadding(0, dp(16), 0, dp(16))
            background = ripple()
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val labels = column().apply {
            setPadding(0, 0, dp(14), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val toggle = SwitchCompat(context).apply {
            id = View.generateViewId()
            isChecked = checked
            isEnabled = enabled
            minHeight = dp(48)
            minimumWidth = dp(48)
            contentDescription = context.getString(title) + ". " + context.getString(summary)
            thumbTintList = ColorStateList.valueOf(color(R.color.surface))
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(color(R.color.primary), color(R.color.text_secondary))
            )
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        add(labels, text(title, 16f, medium = true))
        add(labels, text(summary, 13f, R.color.text_secondary), top = 6)
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        row.isEnabled = enabled
        row.alpha = if (enabled) 1f else 0.62f
        row.setOnClickListener { if (toggle.isEnabled) toggle.performClick() }
        return row
    }

    fun icon(resource: Int, tint: Int = R.color.primary): ImageView = ImageView(context).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(color(tint))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(resource: Int, description: String, tint: Int = R.color.text_secondary,
                   onClick: () -> Unit): AppCompatImageButton = AppCompatImageButton(context).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(color(tint))
        background = ripple()
        setPadding(dp(14), dp(14), dp(14), dp(14))
        contentDescription = description
        setOnClickListener { onClick() }
    }

    fun notice(title: Int, description: Int, iconRes: Int = R.drawable.ic_shield,
               tinted: Boolean = true): LinearLayout = horizontal().apply {
        gravity = Gravity.TOP
        setPadding(dp(18), dp(20), dp(18), dp(20))
        background = rounded(if (tinted) R.color.primary_light else R.color.surface, 21)
        addView(icon(iconRes), LinearLayout.LayoutParams(dp(24), dp(24)).apply { topMargin = dp(1) })
        val labels = column()
        add(labels, text(title, 16f, medium = true))
        add(labels, text(description, 13f, R.color.text_secondary), top = 8)
        addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(14)
        })
    }
}
