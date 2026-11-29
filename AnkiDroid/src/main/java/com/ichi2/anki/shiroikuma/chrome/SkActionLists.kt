// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma.chrome

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.widget.AbsListView
import android.widget.CheckedTextView
import android.widget.ListView
import android.widget.TextView
import com.ichi2.anki.R
import com.ichi2.anki.shiroikuma.chrome.SkIcons.Does
import com.ichi2.anki.shiroikuma.chrome.SkIcons.Icon

/**
 * Fork: the action list of a dialog (`setItems`: the deck's long-press menu, the import
 * choices, the database error options). Each row is a full-width outlined pill with its icon
 * inside at the left, coloured by what the row does; a row that deletes is red.
 *
 * Upstream builds these lists from plain labels, some of them backend strings, so what a row
 * does is told from its label, in English and in Japanese; a row nothing is known about gets
 * the "open" arrow in the accent. A list with selection marks is a choice list and is left
 * alone.
 */
object SkActionLists {
    private class What(
        val words: Regex,
        val icon: Icon,
        val does: Does,
    )

    // the first match wins: "Delete deck" deletes, "Deck options" is a setting
    private val table =
        listOf(
            What(Regex("delete|remove|削除|消去"), Icon.DELETE, Does.DELETE),
            What(Regex("empty|空に"), Icon.BLOCK, Does.BLOCK),
            What(Regex("export|share|shortcut|エクスポート|書き出|共有|ショートカット"), Icon.EXPORT, Does.SHARE),
            What(Regex("copy|コピー"), Icon.COPY, Does.SHARE),
            What(Regex("import|restore|backup|インポート|読み込|復元|バックアップ"), Icon.IMPORT, Does.SHARE),
            What(Regex("rename|edit|description|名前|編集|説明"), Icon.EDIT, Does.MESSAGE),
            What(Regex("add|create|new|追加|作成|新規|新しい"), Icon.ADD, Does.MESSAGE),
            What(Regex("option|setting|reminder|オプション|設定|リマインダー"), Icon.SLIDERS, Does.VIEW),
            What(Regex("rebuild|retry|repair|sync|unbury|再構築|再試行|修復|同期|延期を解除"), Icon.RESET, Does.CONNECT),
            What(Regex("study|学習"), Icon.PLAY, Does.CONNECT),
            What(Regex("browse|card|deck|folder|directory|ブラウ|カード|デッキ|フォルダ|ディレクトリ"), Icon.LAYERS, Does.CONTACT),
            What(Regex("help|info|ヘルプ|情報"), Icon.INFO, Does.VIEW),
        )

    private fun of(label: CharSequence): Pair<Icon, Does> {
        val text = label.toString().lowercase()
        return table.firstOrNull { it.words.containsMatchIn(text) }?.let { it.icon to it.does } ?: (Icon.RIGHT to Does.VIEW)
    }

    /** Called for every list of a dialog; rows are dressed at each layout pass (rows are recycled) */
    fun attach(list: AbsListView) {
        if (list !is ListView || list.getTag(R.id.tag_sk_action_list) != null) return
        list.setTag(R.id.tag_sk_action_list, true)
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> dress(list) }
    }

    private fun dress(list: ListView) {
        // selection marks make it a choice list
        if (list.choiceMode != AbsListView.CHOICE_MODE_NONE) return
        var any = false
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i) as? TextView ?: continue
            if (row is CheckedTextView && row.checkMarkDrawable != null) return
            any = true
            val signature = "${row.text}|${SkRoles.generation}|${row.isEnabled}"
            if (row.getTag(R.id.tag_sk_action_list) == signature) continue
            row.setTag(R.id.tag_sk_action_list, signature)
            style(row)
        }
        if (any && list.divider != null) {
            list.divider = null
            list.dividerHeight = 0
            // the pill carries the ripple; the list's own rectangular highlight is off
            list.selector = ColorDrawable(Color.TRANSPARENT)
        }
    }

    private fun style(row: TextView) {
        val context = row.context
        val (icon, does) = of(row.text)
        val deletes = does == Does.DELETE
        val frame = if (deletes) SkRoles[SkRole.DIALOG_DELETE] else SkRoles[SkRole.MENU_ROW_FRAME]
        val ink = if (deletes) SkRoles[SkRole.DIALOG_DELETE] else SkRoles[SkRole.DIALOG_TEXT]
        val side = Pills.dp(context, 8f)
        val gap = Pills.dp(context, 3f)
        row.background = InsetDrawable(Pills.background(context, frame, main = false), side, gap, side, gap)
        row.setPaddingRelative(
            side + Pills.dp(context, 14f),
            gap + Pills.dp(context, 9f),
            side + Pills.dp(context, 14f),
            gap + Pills.dp(context, 9f),
        )
        row.minHeight = 0
        row.minimumHeight = 0
        row.gravity = Gravity.CENTER_VERTICAL
        row.setTextColor(if (row.isEnabled) ink else SkRoles.disabled(ink))
        val size = maxOf(Pills.dp(context, 18f), (row.textSize * 1.25f).toInt())
        val glyph = SkIcons.drawable(context, icon, if (deletes) ink else SkIcons.color(does), 22f)
        glyph.setBounds(0, 0, size, size)
        row.setCompoundDrawablesRelative(glyph, null, null, null)
        row.compoundDrawablePadding = Pills.dp(context, 10f)
    }
}
