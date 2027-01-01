// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma.share

import com.ichi2.anki.R

/** The glyphs and colours a pill of the share dialog can wear: the same in every sister app. */
object SkShareGlyphs {
    /** Key and icon. The keys are stored and the same in every app: never rename one. */
    val GLYPHS: List<Pair<String, Int>> =
        listOf(
            "folder" to R.drawable.sk_ic_directory,
            "move" to R.drawable.sk_ic_move,
            "send" to R.drawable.sk_ic_send,
            "terminal" to R.drawable.sk_ic_terminal,
            "movie" to R.drawable.sk_ic_movie,
            "video" to R.drawable.sk_ic_video,
            "image" to R.drawable.sk_ic_picture,
            "camera" to R.drawable.sk_ic_camera,
            "audio" to R.drawable.sk_ic_sound,
            "book" to R.drawable.sk_ic_book,
            "document" to R.drawable.sk_ic_document,
            "archive" to R.drawable.sk_ic_archive,
            "android" to R.drawable.sk_ic_package,
            "download" to R.drawable.sk_ic_download,
            "cloud" to R.drawable.sk_ic_cloud,
            "computer" to R.drawable.sk_ic_computer,
            "sd" to R.drawable.sk_ic_sd_card,
            "lock" to R.drawable.sk_ic_lock,
            "home" to R.drawable.sk_ic_home,
            "work" to R.drawable.sk_ic_work,
            "star" to R.drawable.sk_ic_star,
            "heart" to R.drawable.sk_ic_heart,
            "bookmark" to R.drawable.sk_ic_bookmark,
            "person" to R.drawable.sk_ic_person,
            "bolt" to R.drawable.sk_ic_bolt,
        )

    /** The colours the editor offers; the last swatch opens the picker. */
    val COLORS: IntArray =
        intArrayOf(
            0xFF3399FF.toInt(),
            0xFFFFFF00.toInt(),
            0xFF8C8C00.toInt(),
            0xFFFF2222.toInt(),
            0xFFFF8800.toInt(),
            0xFF33DD33.toInt(),
            0xFF00DDEE.toInt(),
            0xFFFFFFFF.toInt(),
        )

    fun glyphRes(key: String): Int = GLYPHS.firstOrNull { it.first == key }?.second ?: R.drawable.sk_ic_directory
}
