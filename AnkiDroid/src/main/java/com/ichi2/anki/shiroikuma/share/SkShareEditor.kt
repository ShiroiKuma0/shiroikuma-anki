// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork (share), ported from 白い熊 書類管理 (skui/SkShareEditor.kt); keep the two alike.
 *
 * The editor of a pill of the share dialog — "Edit…" in the menu of a long press.
 * The form was chosen by 白い熊 on 2026-12-31 and is the same in every sister app
 * (black-yellow-theme skill, "The editor of a share pill"): everything open, nothing behind a
 * further tap. This is the reference for apps built with Views.
 *
 * It opens by itself, on a target that is not saved yet, when the app that was asked for a
 * destination says that it is a protected one: Cancel then keeps nothing of it.
 *
 * Nothing is written before Save. "Reset" puts the form back to how the pill is by itself.
 */

package com.ichi2.anki.shiroikuma.share

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.ichi2.anki.R
import com.ichi2.anki.common.utils.android.showThemedToast
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.anki.shiroikuma.chrome.SkColorPickerDialog
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRoles
import com.ichi2.anki.shiroikuma.chrome.SkWidgets
import com.ichi2.anki.shiroikuma.chrome.skDialogTitle
import com.ichi2.anki.shiroikuma.chrome.skSwatch
import com.ichi2.anki.shiroikuma.file.SkFileContract
import com.ichi2.anki.shiroikuma.file.SkFlow
import com.ichi2.anki.shiroikuma.file.applySkPill
import com.ichi2.anki.shiroikuma.file.applySkRowIcon
import com.ichi2.anki.shiroikuma.file.skPillBackground
import kotlin.concurrent.thread

class SkShareEditor(
    private val activity: ComponentActivity,
    private var pill: SkSharePill,
    /** A direct target that is not in the dialog yet. */
    private val isNew: Boolean,
    isProtected: Boolean,
    private val onSaved: () -> Unit,
) {
    private val density = activity.resources.displayMetrics.density

    private fun dp(value: Int) = Math.round(value * density)

    private val oldKey = pill.key

    private var icon: String?
    private var color: Int?
    private var colorsFrame: Boolean
    private var colorsText: Boolean

    // The icon of some app or a picture of one's own (SkSharePicture), in the place of [icon].
    private var picture: String?
    private var isAppIcon: Boolean

    private val note = TextView(activity)
    private val preview = FrameLayout(activity)
    private val sendTo = FrameLayout(activity)
    private val nameEdit = EditText(activity)
    private val icons = SkFlow(activity, dp(6))
    private val otherIcons = SkFlow(activity, dp(8))
    private val colors = LinearLayout(activity)
    private val frameSwitch = MaterialSwitch(activity).also(SkWidgets::switch)
    private val textSwitch = MaterialSwitch(activity).also(SkWidgets::switch)
    private val frameRow = switchRow(frameSwitch, R.string.sk_share_color_frame)
    private val textRow = switchRow(textSwitch, R.string.sk_share_color_text)
    private val resetPill = TextView(activity)
    private val dialog: AlertDialog

    init {
        val edit = if (isNew) null else SkShare.edits[pill.key]
        icon = edit?.icon
        color = edit?.color
        colorsFrame = edit?.colorsFrame ?: false
        colorsText = edit?.colorsText ?: false
        picture = edit?.picture
        isAppIcon = edit?.isAppIcon ?: false

        note.setText(R.string.sk_share_protected)
        note.textSize = 14f
        val noteColor = SkRoles[SkRole.SHARE_CAUTION]
        note.setTextColor(noteColor)
        note.setPadding(dp(12), dp(8), dp(12), dp(8))
        note.background = box(noteColor, 1.25f)
        note.applySkRowIcon(R.drawable.sk_ic_lock, noteColor)
        note.isVisible = isProtected

        nameEdit.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            textSize = 17f
            setTextColor(SkRoles[SkRole.FIELD_TEXT])
            setPadding(dp(12), dp(9), dp(12), dp(9))

            fun frame(isFocused: Boolean) {
                background = box(SkRoles[SkRole.PILL_FRAME], if (isFocused) 2f else 1.25f)
            }
            frame(false)
            setOnFocusChangeListener { _, hasFocus -> frame(hasFocus) }
            setText(pill.shownName(edit))
            addTextChangedListener(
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

                    override fun afterTextChanged(s: Editable?) = refresh()
                },
            )
        }
        frameSwitch.isChecked = colorsFrame
        textSwitch.isChecked = colorsText
        frameSwitch.setOnCheckedChangeListener { _, isOn ->
            colorsFrame = isOn
            refresh()
        }
        textSwitch.setOnCheckedChangeListener { _, isOn ->
            colorsText = isOn
            refresh()
        }

        colors.gravity = Gravity.CENTER_VERTICAL
        val form =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(4), dp(20), dp(8))
                // The first field is not to open the keyboard by itself.
                isFocusableInTouchMode = true
                addView(note, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(preview)
                if (pill.link != null) {
                    addView(caption(R.string.sk_share_send_to))
                    addView(sendTo)
                }
                addView(caption(R.string.sk_share_name))
                addView(nameEdit, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(caption(R.string.sk_share_icon))
                addView(icons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(
                    otherIcons,
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) },
                )
                addView(caption(R.string.sk_share_color))
                addView(
                    HorizontalScrollView(activity).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(colors)
                    },
                )
                addView(frameRow)
                addView(textRow)
            }
        // What does not fit scrolls, the foot stays.
        val content =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    ScrollView(activity).apply { addView(form) },
                    LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f),
                )
                addView(buildFoot(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        rebuildSendTo()
        rebuildIcons()
        rebuildColors()
        refresh()
        // It has colours of its own.
        ShiroikumaDialogs.keep(content)
        dialog =
            MaterialAlertDialogBuilder(activity)
                .setCustomTitle(
                    skDialogTitle(activity, R.string.sk_share_editor_title, R.drawable.sk_ic_edit),
                ).setView(content)
                .show()
    }

    // --- Parts ---

    private fun box(
        frame: Int,
        widthDp: Float,
    ): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = 14 * density
            setColor(Color.TRANSPARENT)
            setStroke(maxOf(1, Math.round(widthDp * density)), frame)
        }

    private fun caption(textRes: Int) =
        TextView(activity).apply {
            setText(textRes)
            textSize = 13f
            setTextColor(SkRoles[SkRole.NOTE])
            setPadding(0, dp(12), 0, dp(4))
        }

    private fun switchRow(
        switch: MaterialSwitch,
        textRes: Int,
    ): View {
        switch.minHeight = 0
        switch.minimumHeight = 0
        return LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(switch)
            addView(
                TextView(activity).apply {
                    setText(textRes)
                    textSize = 16f
                    setTextColor(SkRoles[SkRole.TEXT])
                    setPaddingRelative(dp(12), 0, 0, 0)
                },
            )
            setOnClickListener { if (switch.isEnabled) switch.toggle() }
        }
    }

    private fun buildFoot(): View {
        resetPill.setText(R.string.sk_share_reset)
        val cancelPill = TextView(activity).apply { setText(android.R.string.cancel) }
        val savePill =
            TextView(activity).apply {
                setText(if (isNew) R.string.sk_share_editor_add else R.string.sk_file_save_button)
            }
        for (each in listOf(resetPill, cancelPill, savePill)) {
            each.textSize = 14f
            each.maxLines = 1
            each.gravity = Gravity.CENTER
            each.applySkPill(main = each === savePill)
        }
        resetPill.setOnClickListener { reset() }
        cancelPill.setOnClickListener { dialog.dismiss() }
        savePill.setOnClickListener { save() }
        return Foot(activity, resetPill, cancelPill, savePill).apply {
            setPadding(dp(20), dp(8), dp(20), dp(16))
        }
    }

    private fun rebuildSendTo() {
        val link = pill.link ?: return
        sendTo.removeAllViews()
        sendTo.addView(
            LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(12), dp(7), dp(14), dp(7))
                background = skPillBackground(density, SkRoles[SkRole.PILL_FRAME])
                addView(
                    ImageView(activity).apply {
                        setImageDrawable(
                            pill.appIcon() ?: SkSharePill.glyph(
                                activity,
                                R.drawable.sk_ic_share,
                                null,
                            ),
                        )
                    },
                    LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) },
                )
                addView(
                    TextView(activity).apply {
                        text = link.name
                        textSize = 15f
                        setSingleLine()
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(SkRoles[SkRole.PILL_TEXT])
                    },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                )
                addView(
                    ImageView(activity).apply {
                        setImageDrawable(
                            SkSharePill.glyph(
                                activity,
                                R.drawable.sk_ic_chevron,
                                SkRoles[SkRole.PILL_TEXT],
                            ),
                        )
                    },
                )
                setOnClickListener { chooseDestination(link) }
            },
        )
    }

    private fun rebuildIcons() {
        icons.removeAllViews()
        for (key in listOf(null) + SkShareGlyphs.GLYPHS.map { it.first }) {
            val isChosen = picture == null && key == icon
            icons.addView(
                ImageView(activity).apply {
                    setImageDrawable(
                        if (key == null) {
                            pill.ownIcon(activity)
                        } else {
                            SkSharePill.glyph(activity, SkShareGlyphs.glyphRes(key), color)
                        },
                    )
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    background =
                        GradientDrawable().apply {
                            cornerRadius = 10 * density
                            setColor(Color.TRANSPARENT)
                            setStroke(
                                dp(if (isChosen) 3 else 1),
                                SkRoles[if (isChosen) SkRole.ACCENT else SkRole.SHARE_TILE],
                            )
                        }
                    isSelected = isChosen
                    setOnClickListener {
                        icon = key
                        picture = null
                        rebuildIcons()
                        rebuildColors()
                        refresh()
                    }
                },
                ViewGroup.LayoutParams(dp(44), dp(44)),
            )
        }
        otherIcons.removeAllViews()
        otherIcons.addView(
            otherIconPill(R.string.sk_share_app_icon, R.drawable.sk_ic_apps, isAppIcon) {
                SkAppPicker(activity) { takePicture(SkSharePicture.ofIcon(it), true) }
            },
        )
        otherIcons.addView(
            otherIconPill(R.string.sk_share_picture, R.drawable.sk_ic_picture, !isAppIcon) { choosePicture() },
        )
    }

    // The one in use wears what was chosen.
    private fun otherIconPill(
        textRes: Int,
        iconRes: Int,
        isItsKind: Boolean,
        onClick: () -> Unit,
    ): View {
        val chosen = picture?.takeIf { isItsKind }?.let { SkSharePicture.decode(activity, it) }
        val ink = SkRoles[SkRole.PILL_TEXT]
        return LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(12), dp(7), dp(14), dp(7))
            background = skPillBackground(density, SkRoles[if (chosen != null) SkRole.ACCENT else SkRole.PILL_FRAME], chosen != null)
            addView(
                ImageView(activity).apply {
                    setImageDrawable(chosen ?: SkSharePill.glyph(activity, iconRes, ink))
                },
                LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) },
            )
            addView(
                TextView(activity).apply {
                    setText(textRes)
                    textSize = 15f
                    setTextColor(ink)
                    if (chosen != null) setTypeface(typeface, Typeface.BOLD)
                },
            )
            addView(
                ImageView(activity).apply {
                    setImageDrawable(SkSharePill.glyph(activity, R.drawable.sk_ic_chevron, ink))
                },
            )
            isSelected = chosen != null
            setOnClickListener { onClick() }
        }
    }

    private fun takePicture(
        newPicture: String,
        isOfApp: Boolean,
    ) {
        picture = newPicture
        isAppIcon = isOfApp
        icon = null
        rebuildIcons()
        rebuildColors()
        refresh()
    }

    private fun choosePicture() {
        var launcher: ActivityResultLauncher<String>? = null
        launcher =
            activity.activityResultRegistry.register(
                "sk_share_picture_${System.nanoTime()}",
                SkFileContract(ActivityResultContracts.GetContent(), R.string.sk_file_what_share_icon),
            ) { uri ->
                launcher?.unregister()
                if (uri == null) {
                    return@register
                }
                thread(name = "sk-share-picture") {
                    val newPicture = SkSharePicture.ofFile(activity.contentResolver, uri)
                    activity.runOnUiThread {
                        if (!dialog.isShowing) {
                            return@runOnUiThread
                        }
                        if (newPicture != null) {
                            takePicture(newPicture, false)
                        } else {
                            showThemedToast(activity, R.string.sk_share_picture_unreadable, false)
                        }
                    }
                }
            }
        launcher.launch("image/*")
    }

    // The chosen one has a ring around it with the ground between, so that yellow shows it too.
    private fun swatch(
        fill: Drawable,
        isChosen: Boolean,
    ): Drawable {
        if (!isChosen) {
            return fill
        }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), SkRoles[SkRole.ACCENT])
            }
        return LayerDrawable(arrayOf(ring, InsetDrawable(fill, dp(5))))
    }

    private fun rebuildColors() {
        colors.removeAllViews()
        val own = color
        // First: the colours the icon has by itself.
        val ownFill =
            if (icon == null) {
                GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(
                        SkRoles[SkRole.ICON_BLOCK],
                        SkRoles[SkRole.ICON_SHARE],
                        SkRoles[SkRole.ICON_CONTACT],
                        SkRoles[SkRole.ICON_MESSAGE],
                    ),
                ).apply {
                    shape = GradientDrawable.OVAL
                    setStroke(maxOf(1, dp(1)), SkRoles[SkRole.SHARE_TILE])
                }
            } else {
                skSwatch(density, SkSharePill.glyphColor)
            }
        colors.addView(
            LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(4), dp(4), dp(12), dp(4))
                background =
                    skPillBackground(
                        density,
                        SkRoles[if (own == null) SkRole.ACCENT else SkRole.PILL_FRAME],
                        own == null,
                    )
                addView(
                    View(activity).apply { background = ownFill },
                    LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) },
                )
                addView(
                    TextView(activity).apply {
                        setText(R.string.sk_share_own_colors)
                        textSize = 14f
                        setTextColor(SkRoles[SkRole.TEXT])
                        if (own == null) setTypeface(typeface, Typeface.BOLD)
                    },
                )
                setOnClickListener { pickColor(null) }
            },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) },
        )
        for (each in SkShareGlyphs.COLORS) {
            colors.addView(
                View(activity).apply {
                    background = swatch(skSwatch(density, each), own == each)
                    setOnClickListener { pickColor(each) }
                },
                LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) },
            )
        }
        // Last: any other colour. It shows the one in use when that is none of the swatches.
        val other = own?.takeIf { it !in SkShareGlyphs.COLORS }
        colors.addView(
            TextView(activity).apply {
                text = "…"
                gravity = Gravity.CENTER
                textSize = 16f
                setTextColor(SkRoles[SkRole.TEXT])
                background = swatch(skSwatch(density, other ?: Color.TRANSPARENT), other != null)
                setOnClickListener {
                    SkColorPickerDialog(
                        activity,
                        own ?: SkSharePill.glyphColor,
                        activity.getString(R.string.sk_share_color),
                        { pillView(edit(it)) },
                    ) { pickColor(it) }
                }
            },
            LinearLayout.LayoutParams(dp(34), dp(34)),
        )
    }

    private fun pickColor(value: Int?) {
        color = value
        rebuildColors()
        rebuildIcons()
        refresh()
    }

    // --- State ---

    /** What differs from the pill as it is by itself; null for nothing. */
    private fun edit(color: Int? = this.color): SkShare.Edit? =
        SkShare
            .Edit(
                nameEdit.text
                    .toString()
                    .trim()
                    .takeIf { it.isNotEmpty() && it != pill.name },
                icon,
                color,
                color != null && colorsFrame,
                color != null && colorsText,
                picture,
                isAppIcon,
            ).takeIf { it.isChanged }

    private fun refresh() {
        val edit = edit()
        nameEdit.hint = pill.name
        resetPill.isVisible = edit != null
        for ((row, switch) in listOf(frameRow to frameSwitch, textRow to textSwitch)) {
            switch.isEnabled = color != null
            // The switch has a dim look of its own.
            (row as ViewGroup).getChildAt(1).alpha = if (color != null) 1f else 0.38f
        }
        preview.removeAllViews()
        preview.addView(
            pillView(edit),
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) },
        )
    }

    /** The pill as it looks with [edit]. */
    private fun pillView(edit: SkShare.Edit?): View =
        LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(7), dp(14), dp(7))
            background =
                skPillBackground(
                    density,
                    pill.frameColor(edit),
                    true,
                )
            addView(
                ImageView(activity).apply { setImageDrawable(pill.icon(activity, edit)) },
                LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) },
            )
            addView(
                TextView(activity).apply {
                    text = pill.shownName(edit)
                    textSize = 16f
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(pill.textColor(edit))
                },
            )
        }

    private fun reset() {
        icon = null
        picture = null
        color = null
        frameSwitch.isChecked = false
        textSwitch.isChecked = false
        nameEdit.setText(pill.name)
        nameEdit.setSelection(nameEdit.length())
        rebuildIcons()
        rebuildColors()
        refresh()
    }

    private fun chooseDestination(link: SkShare.Link) {
        var launcher: ActivityResultLauncher<SkShareDestination.Request>? = null
        launcher =
            activity.activityResultRegistry.register(
                "sk_share_edit_${System.nanoTime()}",
                SkShareDestination.PickContract(),
            ) { picked ->
                launcher?.unregister()
                if (picked == null) {
                    return@register
                }
                val newLink = SkShare.Link.of(activity, link.packageName, picked)
                if (newLink.key != oldKey && SkShare.links.any { it.key == newLink.key }) {
                    showThemedToast(activity, R.string.sk_share_link_exists, false)
                    return@register
                }
                // A name of one's own stays, the name of the old destination does not.
                val hadOwnName = edit()?.name != null
                pill = SkSharePill(newLink.key, newLink.name, pill.appIcon, newLink)
                if (!hadOwnName) {
                    nameEdit.setText(newLink.name)
                }
                note.isVisible = picked.isProtected
                rebuildSendTo()
                rebuildIcons()
                refresh()
            }
        try {
            launcher.launch(SkShareDestination.Request(link.packageName, link.destination))
        } catch (e: Exception) {
            // The app went away, or does not let us in.
            launcher.unregister()
            showThemedToast(activity, R.string.sk_share_app_missing, false)
        }
    }

    private fun save() {
        val link = pill.link
        if (link == null) {
            SkShare.setEdit(pill.key, edit())
        } else if (!SkShare.saveLink(if (isNew) null else oldKey, link, edit())) {
            showThemedToast(activity, R.string.sk_share_link_exists, false)
            return
        }
        dialog.dismiss()
        onSaved()
    }

    /** Reset at the left, the others at the right; Reset on a line of its own when too narrow. */
    @SuppressLint("ViewConstructor")
    private inner class Foot(
        context: Context,
        private val reset: View,
        private val cancel: View,
        private val save: View,
    ) : ViewGroup(context) {
        private val gap = dp(8)
        private var isStacked = false

        init {
            addView(reset)
            addView(cancel)
            addView(save)
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val inner = width - paddingLeft - paddingRight
            val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            val most = MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST)
            for (each in listOf(reset, cancel, save)) {
                each.measure(most, free)
            }
            val right = cancel.measuredWidth + gap + save.measuredWidth
            isStacked = reset.isVisible && reset.measuredWidth + gap + right > inner
            val line = maxOf(cancel.measuredHeight, save.measuredHeight)
            val above = if (isStacked) reset.measuredHeight + gap else 0
            setMeasuredDimension(width, paddingTop + above + line + paddingBottom)
        }

        override fun onLayout(
            changed: Boolean,
            l: Int,
            t: Int,
            r: Int,
            b: Int,
        ) {
            val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL

            fun place(
                view: View,
                x: Int,
                y: Int,
            ) {
                val left = if (isRtl) width - x - view.measuredWidth else x
                view.layout(left, y, left + view.measuredWidth, y + view.measuredHeight)
            }
            val y = paddingTop + if (isStacked) reset.measuredHeight + gap else 0
            if (reset.isVisible) {
                place(reset, paddingLeft, paddingTop)
            }
            val saveX = width - paddingRight - save.measuredWidth
            place(save, saveX, y)
            place(cancel, saveX - gap - cancel.measuredWidth, y)
        }
    }
}
