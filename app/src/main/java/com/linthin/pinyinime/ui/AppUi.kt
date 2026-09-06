package com.linthin.pinyinime.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.linthin.pinyinime.R

/** Shared visual primitives for the home surface and IME tools. */
object AppUi {
    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun background(context: Context, color: Int, radius: Int = 16, stroke: Int? = null) =
        GradientDrawable().apply {
            setColor(context.getColor(color))
            cornerRadius = dp(context, radius).toFloat()
            if (stroke != null) setStroke(dp(context, 1), context.getColor(stroke))
        }

    fun ripple(context: Context, color: Int = R.color.surface, radius: Int = 16) =
        RippleDrawable(
            ColorStateList.valueOf(context.getColor(R.color.primary_light)),
            background(context, color, radius),
            background(context, R.color.white, radius)
        )

    fun text(context: Context, value: CharSequence, size: Float = 14f,
             color: Int = R.color.on_surface, medium: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(context.getColor(color))
            typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            includeFontPadding = false
        }

    fun icon(context: Context, resource: Int, tint: Int = R.color.primary) =
        ImageView(context).apply {
            setImageResource(resource)
            imageTintList = ColorStateList.valueOf(context.getColor(tint))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

    fun iconButton(context: Context, icon: Int, description: Int,
                   color: Int = R.color.surface, tint: Int = R.color.on_surface) =
        ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(context.getColor(tint))
            contentDescription = context.getString(description)
            background = ripple(context, color, 14)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            minimumHeight = dp(context, 48)
            minimumWidth = dp(context, 48)
        }

    fun button(context: Context, label: Int, filled: Boolean = true) =
        MaterialButton(context).apply {
            text = context.getString(label)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isAllCaps = false
            cornerRadius = dp(context, 14)
            insetTop = 0
            insetBottom = 0
            minHeight = dp(context, 48)
            minimumHeight = dp(context, 48)
            backgroundTintList = ColorStateList.valueOf(
                context.getColor(if (filled) R.color.action_bg else R.color.surface_muted)
            )
            setTextColor(context.getColor(if (filled) R.color.action_text else R.color.on_surface))
            elevation = 0f
            iconPadding = dp(context, 8)
            stateListAnimator = null
        }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun iconOnButton(button: MaterialButton, resource: Int, tint: Int) {
        button.icon = ContextCompat.getDrawable(button.context, resource)
        button.iconTint = ColorStateList.valueOf(button.context.getColor(tint))
        button.iconSize = dp(button.context, 18)
    }
}
