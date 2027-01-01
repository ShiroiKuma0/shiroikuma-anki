// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma.chrome

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.anki.shiroikuma.file.applySkRowIcon

internal fun skDialogTitle(
    context: Context,
    titleRes: Int,
    iconRes: Int,
): TextView = skDialogTitle(context, context.getString(titleRes), iconRes)

/** The title of a dialog with its icon before it. */
internal fun skDialogTitle(
    context: Context,
    title: CharSequence,
    iconRes: Int,
): TextView =
    TextView(context).apply {
        val density = resources.displayMetrics.density
        text = title
        textSize = 20f
        setTextColor(SkRoles[SkRole.DIALOG_TITLE])
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            Math.round(22 * density),
            Math.round(20 * density),
            Math.round(22 * density),
            Math.round(6 * density),
        )
        applySkRowIcon(iconRes, SkRoles[SkRole.ICON])
        compoundDrawablePadding = Math.round(10 * density)
        ShiroikumaDialogs.keep(this)
    }

/** A round colour sample. */
internal fun skSwatch(
    density: Float,
    color: Int,
): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(maxOf(1, Math.round(density)), SkRoles[SkRole.SHARE_TILE])
    }
