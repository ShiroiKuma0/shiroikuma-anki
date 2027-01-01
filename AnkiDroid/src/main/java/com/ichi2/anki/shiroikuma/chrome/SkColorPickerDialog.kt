// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork (ported from 白い熊 書類管理, skui/SkColorPickerDialog.kt; keep the two alike): the colour picker — at the top what is being coloured, as it will look (a
 * swatch where there is nothing to show), then a grid of swatches, three sliders for red, green
 * and blue with their values, and a hex field. All of them follow each other. The hex field also
 * holds the opacity, which has a slider of its own on the UI page only. The neutral button goes back to the default.
 */

package com.ichi2.anki.shiroikuma.chrome

import android.app.Activity
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.toColorInt
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.R
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.anki.shiroikuma.ShiroikumaUi
import com.ichi2.anki.shiroikuma.file.SkFlow
import com.ichi2.anki.common.android.R as CommonR

private val SWATCH_COLORS =
    intArrayOf(
        0xFF000000.toInt(),
        0xFFFFFFFF.toInt(),
        0xFFFFFF00.toInt(),
        0xFFFFEB3B.toInt(),
        0xFFF44336.toInt(),
        0xFFE91E63.toInt(),
        0xFF9C27B0.toInt(),
        0xFF673AB7.toInt(),
        0xFF3F51B5.toInt(),
        0xFF2196F3.toInt(),
        0xFF03A9F4.toInt(),
        0xFF00BCD4.toInt(),
        0xFF009688.toInt(),
        0xFF4CAF50.toInt(),
        0xFF8BC34A.toInt(),
        0xFFCDDC39.toInt(),
        0xFFFFC107.toInt(),
        0xFFFF9800.toInt(),
        0xFFFF5722.toInt(),
        0xFF795548.toInt(),
        0xFF9E9E9E.toInt(),
        0xFF607D8B.toInt(),
    )

class SkColorPickerDialog(
    private val activity: Activity,
    initialColor: Int,
    title: CharSequence,
    /** What is coloured, drawn in a colour; null shows the colour itself. */
    private val previewOf: ((color: Int) -> View)? = null,
    /** Whether the opacity has a slider too. */
    private val hasOpacity: Boolean = false,
    /** Null goes back to the default. */
    private val onResult: (color: Int?) -> Unit,
) {
    private val density = activity.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density).toInt()

    private var color = initialColor

    // While one control is being followed, the others do not answer.
    private var isFollowing = false

    private val preview = FrameLayout(activity)
    private val hexEdit =
        EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            hint = activity.getString(R.string.sk_color_hex_hint)
        }
    private val channels =
        listOf(
            Channel(R.string.sk_color_red, 16),
            Channel(R.string.sk_color_green, 8),
            Channel(R.string.sk_color_blue, 0),
        ) + if (hasOpacity) listOf(Channel(R.string.sk_color_opacity, 24)) else emptyList()

    init {
        // As many beside each other as the width takes.
        val grid = SkFlow(activity, dp(12))
        SWATCH_COLORS.forEach { swatchColor ->
            grid.addView(
                View(activity).apply {
                    background = skSwatch(density, swatchColor)
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setOnClickListener { follow(swatchColor) }
                },
                ViewGroup.LayoutParams(dp(40), dp(40)),
            )
        }
        hexEdit.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    a: Int,
                    b: Int,
                    c: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    a: Int,
                    b: Int,
                    c: Int,
                ) {}

                override fun afterTextChanged(s: Editable?) {
                    if (!isFollowing) {
                        // Half a code is no colour yet: the last whole one stays.
                        parseColor(s.toString())?.let { follow(it, isTyped = true) }
                    }
                }
            },
        )
        val controls =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                // The hex field is not to open the keyboard by itself.
                isFocusableInTouchMode = true
                addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                channels.forEach { addView(it.row) }
                addView(hexEdit)
            }
        // The preview stays in sight when the controls scroll.
        val content =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                preview.setPadding(dp(20), dp(10), dp(20), dp(4))
                addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(
                    ScrollView(activity).apply { addView(controls) },
                    LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f),
                )
            }
        // The pill in it has colours of its own.
        ShiroikumaDialogs.keep(preview)
        follow(initialColor)

        MaterialAlertDialogBuilder(activity)
            .setCustomTitle(skDialogTitle(activity, title, R.drawable.sk_ic_palette))
            .setView(content)
            .setPositiveButton(CommonR.string.dialog_ok) { _, _ -> onResult(color) }
            .setNegativeButton(CommonR.string.dialog_cancel, null)
            .setNeutralButton(R.string.sk_default) { _, _ -> onResult(null) }
            .show()
    }

    private fun follow(
        newColor: Int,
        isTyped: Boolean = false,
    ) {
        color = newColor
        isFollowing = true
        // Not under the hand that is typing.
        if (!isTyped) {
            hexEdit.setText(ShiroikumaUi.toHex(newColor))
            hexEdit.setSelection(hexEdit.length())
        }
        channels.forEach { it.show(newColor) }
        isFollowing = false
        preview.removeAllViews()
        preview.addView(
            previewOf?.invoke(newColor)
                ?: View(activity).apply {
                    background = skSwatch(density, newColor)
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                },
            if (previewOf != null) {
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            } else {
                FrameLayout.LayoutParams(dp(40), dp(40))
            },
        )
    }

    /** One slider, from 0 to 255: the eight bits of the colour above [shift]. */
    private inner class Channel(
        labelRes: Int,
        private val shift: Int,
    ) {
        private val value =
            TextView(activity).apply {
                textSize = 14f
                gravity = Gravity.END
                setTextColor(SkRoles[SkRole.DIALOG_TEXT])
            }
        private val slider =
            SeekBar(activity).apply {
                max = 255
                contentDescription = activity.getString(labelRes)
                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            bar: SeekBar,
                            progress: Int,
                            fromUser: Boolean,
                        ) {
                            if (!isFollowing) {
                                follow((color and (0xFF shl shift).inv()) or (progress shl shift))
                            }
                        }

                        override fun onStartTrackingTouch(bar: SeekBar) {}

                        override fun onStopTrackingTouch(bar: SeekBar) {}
                    },
                )
            }
        val row =
            LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                addView(
                    TextView(activity).apply {
                        setText(labelRes)
                        textSize = 14f
                        maxLines = 1
                        setTextColor(SkRoles[SkRole.DIALOG_TEXT])
                    },
                    LinearLayout.LayoutParams(dp(if (hasOpacity) 60 else 48), WRAP_CONTENT),
                )
                addView(slider, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(value, LinearLayout.LayoutParams(dp(32), WRAP_CONTENT))
            }

        fun show(color: Int) {
            val part = (color ushr shift) and 0xFF
            slider.progress = part
            value.text = part.toString()
        }
    }

    private fun parseColor(text: String): Int? =
        try {
            val trimmed = text.trim().let { if (it.startsWith("#")) it else "#$it" }
            trimmed.toColorInt()
        } catch (e: IllegalArgumentException) {
            null
        }
}
