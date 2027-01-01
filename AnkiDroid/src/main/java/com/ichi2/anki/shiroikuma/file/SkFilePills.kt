// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the drawing helpers of the file dialog — the pill, its icon, the box, and the row
 * that wraps. Ported from 白い熊 書類管理 (skui/SkPill.kt, SkFlow); keep the two alike.
 */

package com.ichi2.anki.shiroikuma.file

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import com.ichi2.anki.shiroikuma.chrome.SkPreferences
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRoles

const val SK_PILL_MAIN_STROKE_DP = 3f
const val SK_PILL_STROKE_DP = 1.25f

/** The outline of a pill, never filled ([fill] is the ground, for one that floats over a list), with a ripple of its colour inside. */
fun skPillBackground(
    density: Float,
    ink: Int,
    main: Boolean = false,
    fill: Int = Color.TRANSPARENT,
): Drawable {
    // The ripple needs an opaque mask: the frame's own inside is transparent.
    val mask =
        GradientDrawable().apply {
            cornerRadius = 100 * density
            setColor(Color.WHITE)
        }
    val width = Math.round((if (main) SK_PILL_MAIN_STROKE_DP else SK_PILL_STROKE_DP) * density)
    val frame = skBox(density, fill, ink, maxOf(1, width), 100f)
    return RippleDrawable(ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x4D000000), frame, mask)
}

/** Turns a text view into a pill that hugs its label. */
fun TextView.applySkPill(
    main: Boolean = false,
    ink: Int? = null,
    fill: Int = Color.TRANSPARENT,
) {
    val density = resources.displayMetrics.density
    isAllCaps = false
    setTextColor(ink ?: SkRoles[SkRole.PILL_TEXT])
    typeface = Typeface.create(Typeface.SANS_SERIF, if (main) Typeface.BOLD else Typeface.NORMAL)
    background = skPillBackground(density, ink ?: SkRoles[SkRole.PILL_FRAME], main, fill)
    minWidth = 0
    minimumWidth = 0
    minHeight = 0
    minimumHeight = 0
    val side = (18 * density).toInt()
    val above = (9 * density).toInt()
    setPadding(side, above, side, above)
}

/** The icon of a label, before it, sized by the label and level with its first line. */
fun TextView.applySkRowIcon(
    @DrawableRes icon: Int,
    color: Int,
) {
    val density = resources.displayMetrics.density
    val size = maxOf(Math.round(18 * density), Math.round(textSize * 1.25f))
    val drawable = AppCompatResources.getDrawable(context, icon)?.mutate() ?: return
    drawable.setTint(color)
    drawable.setBounds(0, 0, size, size)
    compoundDrawablePadding = Math.round(8 * density)
    setCompoundDrawablesRelative(SkPreferences.FirstLine(drawable, this), null, null, null)
}

/** A box: a ground inside a frame [width] pixels thick with round corners. */
fun skBox(
    density: Float,
    ground: Int,
    frame: Int,
    width: Int,
    cornersDp: Float,
): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornersDp * density
        setColor(ground)
        setStroke(maxOf(1, width), frame)
    }

/** Shows the keyboard for this field, or hides it. */
fun View.keyboard(isShown: Boolean) {
    val manager = context.getSystemService(InputMethodManager::class.java) ?: return
    if (isShown) manager.showSoftInput(this, 0) else manager.hideSoftInputFromWindow(windowToken, 0)
}

/** A minimal wrapping row layout (also the wide size of the filters' fold-under). */
@SuppressLint("ViewConstructor")
internal class SkFlow(
    context: Context,
    private val gap: Int,
) : ViewGroup(context) {
    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        var x = 0
        var y = paddingTop
        var rowHeight = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == View.GONE) {
                continue
            }
            measureChild(
                child,
                MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            if (x > 0 && x + child.measuredWidth > inner) {
                x = 0
                y += rowHeight + gap
                rowHeight = 0
            }
            x += child.measuredWidth + gap
            rowHeight = maxOf(rowHeight, child.measuredHeight)
        }
        setMeasuredDimension(width, y + rowHeight + paddingBottom)
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val inner = width - paddingLeft - paddingRight
        var x = paddingLeft
        var y = paddingTop
        var rowHeight = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == View.GONE) {
                continue
            }
            if (x > paddingLeft && x + child.measuredWidth > paddingLeft + inner) {
                x = paddingLeft
                y += rowHeight + gap
                rowHeight = 0
            }
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + gap
            rowHeight = maxOf(rowHeight, child.measuredHeight)
        }
    }
}
