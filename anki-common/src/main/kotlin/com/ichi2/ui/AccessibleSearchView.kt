// SPDX-License-Identifier: GPL-3.0-or-later
// SPDX-FileCopyrightText: Copyright (c) 2024 Arthur Milchior <Arthur@Milchior.fr>

package com.ichi2.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import com.ichi2.anki.CommonString
import com.ichi2.anki.compat.setTooltipTextCompat

/**
 * Same as androidx's SearchView, with an extra tooltip.
 * Use this class instead of [androidx.appcompat.widget.SearchView].
 * @see androidx.appcompat.widget.SearchView
 */
open class AccessibleSearchView : androidx.appcompat.widget.SearchView {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    init {
        // close_btn is the cross that deletes the search field content. It does not close the search view.
        findViewById<ImageView>(androidx.appcompat.R.id.search_close_btn)
            ?.setTooltipTextCompat(context.getString(CommonString.discard))
    }

    private var countView: TextView? = null

    /**
     * Shows “found / total” at the right of the field, before the ✕. A null [total] hides it.
     * Digits only: the count carries no words, so it needs no translation.
     */
    fun setMatchCount(
        found: Int,
        total: Int?,
    ) {
        val view = countView ?: createCountView() ?: return
        if (total == null) {
            view.visibility = GONE
        } else {
            view.visibility = VISIBLE
            view.text = "$found / $total"
        }
    }

    private fun createCountView(): TextView? {
        val close = findViewById<ImageView>(androidx.appcompat.R.id.search_close_btn) ?: return null
        val container = close.parent as? ViewGroup ?: return null
        val hint = findViewById<EditText>(androidx.appcompat.R.id.search_src_text)?.currentHintTextColor
        val view =
            TextView(context).apply {
                id = View.generateViewId()
                hint?.let { setTextColor(it) }
                setPadding(0, 0, 8, 0)
            }
        container.addView(view, container.indexOfChild(close))
        countView = view
        return view
    }

    // SearchView contains four buttons. The three others seems never to appear in ankidroid.
    // there is also an arrow to the trailing side, that should get a tooltip. Alas, I fail to see the id of this button, so I can't add it.
}
