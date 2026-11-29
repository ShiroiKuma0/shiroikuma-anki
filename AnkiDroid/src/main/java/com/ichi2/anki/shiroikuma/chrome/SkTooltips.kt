// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma.chrome

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import com.ichi2.anki.R

/**
 * Fork: the hint a long press shows on an icon. The platform draws its tooltip from theme
 * attributes an app cannot set — a light grey box — so every view that carries one hands its
 * text over to a small panel of ours in the toast roles: ground, frame and text.
 *
 * Views come and go (a menu is rebuilt, an action mode opens), so a window is looked through
 * again after every layout pass. A view with a long-press action of its own keeps it and
 * simply shows no hint.
 */
object SkTooltips {
    private const val SHOWN_MS = 2500L

    /** Watches the window [root] is the decor view of; once per window */
    fun watch(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (root.getTag(R.id.tag_sk_tooltips) != null) return
        root.setTag(R.id.tag_sk_tooltips, true)
        root.viewTreeObserver.addOnGlobalLayoutListener { adopt(root) }
        adopt(root)
    }

    private fun adopt(view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val text = view.tooltipText
        if (text != null) {
            view.tooltipText = null
            val ours = view.getTag(R.id.tag_sk_tooltip_text) != null
            val hasOwn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && view.hasOnLongClickListeners()
            if (ours || !hasOwn) {
                view.setTag(R.id.tag_sk_tooltip_text, text)
                if (!ours) {
                    view.setOnLongClickListener {
                        (it.getTag(R.id.tag_sk_tooltip_text) as? CharSequence)?.let { hint -> show(it, hint) }
                        true
                    }
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) adopt(view.getChildAt(i))
        }
    }

    private fun show(
        anchor: View,
        text: CharSequence,
    ) {
        val context = anchor.context
        val hint =
            TextView(context).apply {
                this.text = text
                maxLines = 1
                setTextColor(SkRoles[SkRole.TOAST_TEXT])
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPaddingRelative(Pills.dp(context, 12f), Pills.dp(context, 6f), Pills.dp(context, 12f), Pills.dp(context, 6f))
                background =
                    GradientDrawable().apply {
                        cornerRadius = Pills.dp(context, 8f).toFloat()
                        setColor(SkRoles[SkRole.TOAST_GROUND])
                        setStroke(maxOf(1, Pills.dp(context, Pills.REGULAR_DP)), SkRoles[SkRole.TOAST_FRAME])
                    }
            }
        hint.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        // a pure overlay: it takes no touches, and the platform keeps it on the screen
        val popup = PopupWindow(hint, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        popup.isTouchable = false
        val shown = runCatching { popup.showAsDropDown(anchor, (anchor.width - hint.measuredWidth) / 2, Pills.dp(context, 4f)) }
        if (shown.isSuccess) {
            anchor.postDelayed({ if (popup.isShowing) runCatching { popup.dismiss() } }, SHOWN_MS)
        }
    }
}
