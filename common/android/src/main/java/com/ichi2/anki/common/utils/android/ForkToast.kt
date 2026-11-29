// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.common.utils.android

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast

/**
 * Fork: the colours of a toast, as ARGB ints. They are the app's toast colour roles; this
 * module cannot see the app's settings, so the app supplies them through [ForkToast.palette].
 */
data class ForkToastPalette(
    val ground: Int,
    val frame: Int,
    val text: Int,
)

/**
 * Fork: a toast in the family look — a framed panel in the toast roles instead of the
 * system's grey one. Inert until the app sets [palette].
 *
 * The platform shows a toast that carries a view only while the app is in front, so with no
 * activity started the stock toast is returned ([started] is counted by the app).
 */
object ForkToast {
    @Volatile
    var palette: (() -> ForkToastPalette)? = null

    /** How many activities are started right now */
    @Volatile
    var started = 0

    fun make(
        context: Context,
        text: CharSequence,
        duration: Int,
    ): Toast {
        val toast = Toast.makeText(context, text, duration)
        val colours = palette?.invoke() ?: return toast
        if (started <= 0) return toast
        val density = context.resources.displayMetrics.density

        fun dp(value: Float) = (value * density + 0.5f).toInt()
        val panel =
            TextView(context).apply {
                this.text = text
                setTextColor(colours.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
                background =
                    GradientDrawable().apply {
                        cornerRadius = dp(22f).toFloat()
                        setColor(colours.ground)
                        setStroke(maxOf(1, dp(1.25f)), colours.frame)
                    }
            }
        @Suppress("DEPRECATION")
        toast.view = panel
        return toast
    }
}
