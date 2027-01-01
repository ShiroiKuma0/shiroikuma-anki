// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the tag list the search of the file dialog reads — an Org file whose place is a
 * setting on the UI page. All sister apps read the same file, so all offer the same tags. It is
 * never written here.
 */

package com.ichi2.anki.shiroikuma.file

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toFile
import androidx.core.net.toUri
import com.ichi2.anki.common.preferences.sharedPrefs
import timber.log.Timber

object SkTagStore {
    private const val KEY = "sk_ui_tag_list"

    private var cached: List<SkTag> = emptyList()
    private var cachedOf = ""

    /** Where the list is: a file, or a document of Android's picker. Null while none is chosen. */
    fun uri(context: Context): Uri? = context.sharedPrefs().getString(KEY, null)?.toUri()

    fun set(
        context: Context,
        uri: Uri?,
    ) = context.sharedPrefs().edit { putString(KEY, uri?.toString()) }

    /** The tags of the list; read again when the file has changed. Empty without a list. */
    @Synchronized
    fun tags(context: Context): List<SkTag> {
        val uri = uri(context) ?: return emptyList()
        val state =
            if (uri.scheme == "file") {
                uri.toFile().let { "$uri|${it.length()}|${it.lastModified()}" }
            } else {
                uri.toString()
            }
        if (state != cachedOf) {
            cached =
                try {
                    val text =
                        context.contentResolver
                            .openInputStream(uri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                    SkTagList.parse(text.orEmpty())
                } catch (e: Exception) {
                    Timber.w(e, "the tag list cannot be read")
                    emptyList()
                }
            cachedOf = state
        }
        return cached
    }
}
