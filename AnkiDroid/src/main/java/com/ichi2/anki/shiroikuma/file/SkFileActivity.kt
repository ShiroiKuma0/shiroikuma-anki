// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the one file dialog as a screen of its own, over the one that asks.
 *
 * It stands in for Android's picker: the place that asks builds the picker's intent as before and
 * passes it through [SkFileActivity.over] (or wraps its contract in [SkFileContract]). With all
 * files access the dialog opens and answers as the picker would; without it Android's picker opens,
 * so the action never fails. As an activity it outlives the folding of the phone, which builds most
 * screens of the app anew.
 *
 * An opened file is answered with a content:// address (the picker's kind: it has a name and a
 * size); a saved file and a directory with a file:// address.
 */

package com.ichi2.anki.shiroikuma.file

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.android.input.ShortcutGroup
import java.io.File

class SkFileActivity : AnkiActivity() {
    private lateinit var dialog: SkFileDialog

    override fun onCreate(savedInstanceState: Bundle?) {
        if (showedActivityFailedScreen(savedInstanceState)) {
            return
        }
        super.onCreate(savedInstanceState)
        // The surround is the dialog's own: the screen behind shows through it.
        window.setBackgroundDrawable(
            android.graphics.Color.TRANSPARENT
                .toDrawable(),
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val request = requestOf(intent)
        dialog = SkFileDialog(this, request, lifecycleScope, savedInstanceState?.getBundle(STATE), ::answer)
        setContentView(dialog)
        onBackPressedDispatcher.addCallback(this) {
            if (!dialog.closeOverlay()) {
                answer(emptyList())
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::dialog.isInitialized) {
            outState.putBundle(STATE, dialog.saveState())
        }
    }

    override fun onDestroy() {
        if (::dialog.isInitialized) {
            dialog.close()
        }
        super.onDestroy()
    }

    private fun answer(files: List<File>) {
        if (files.isEmpty()) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        val isOpened = intent.action == Intent.ACTION_OPEN_DOCUMENT && !intent.getBooleanExtra(EXTRA_AS_FILE, false)
        val uris = files.map { if (isOpened) contentUri(it) else Uri.fromFile(it) }
        // With this app's own component the answer may carry file:// addresses.
        val answer = Intent(this, SkFileActivity::class.java)
        if (uris.size == 1) {
            answer.data = uris[0]
        } else {
            val clip = ClipData.newRawUri(null, uris[0])
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            answer.clipData = clip
        }
        setResult(Activity.RESULT_OK, answer)
        finish()
    }

    private fun contentUri(file: File): Uri =
        try {
            FileProvider.getUriForFile(this, "$packageName.apkgfileprovider", file)
        } catch (_: IllegalArgumentException) {
            // Outside of what the provider covers.
            Uri.fromFile(file)
        }

    override val shortcuts: ShortcutGroup? = null

    companion object {
        private const val STATE = "dialog"
        private const val EXTRA_WHAT = "sk_what"
        private const val EXTRA_AS_FILE = "sk_as_file"

        /**
         * The file dialog in the place of Android's picker that [picker] would open, or [picker]
         * itself where the app has no all files access. [what] says what the file or directory is
         * for; with [asFile] an opened file is answered with its file:// address. [kinds] names the kinds
         * that can be used, where [picker] asks for more than those (types differ between providers).
         */
        fun over(
            context: Context,
            picker: Intent,
            @StringRes what: Int,
            asFile: Boolean = false,
            kinds: List<String>? = null,
        ): Intent {
            if (!SkFilePrefs.hasAllFilesAccess(context)) {
                return picker
            }
            return Intent(context, SkFileActivity::class.java).apply {
                action = if (picker.action == Intent.ACTION_GET_CONTENT) Intent.ACTION_OPEN_DOCUMENT else picker.action
                type = picker.type
                val types = kinds?.toTypedArray() ?: picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                types?.let { putExtra(Intent.EXTRA_MIME_TYPES, it) }
                if (kinds != null) type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, picker.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
                putExtra(Intent.EXTRA_TITLE, picker.getStringExtra(Intent.EXTRA_TITLE))
                putExtra(EXTRA_WHAT, context.getString(what))
                putExtra(EXTRA_AS_FILE, asFile)
            }
        }

        private fun requestOf(intent: Intent): SkFileRequest {
            val more = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty().toList()
            // A type for everything beside a list of kinds is there for old pickers only.
            val mimeTypes = (more + listOfNotNull(intent.type).filter { more.isEmpty() || it != "*/*" }).distinct()
            val mode =
                when (intent.action) {
                    Intent.ACTION_CREATE_DOCUMENT -> SkFileMode.SAVE
                    Intent.ACTION_OPEN_DOCUMENT_TREE -> SkFileMode.DIRECTORY
                    else -> SkFileMode.OPEN
                }
            val arePictures = mimeTypes.isNotEmpty() && mimeTypes.all { it.startsWith("image/") || it.startsWith("video/") }
            return SkFileRequest(
                mode = mode,
                use =
                    when (mode) {
                        SkFileMode.SAVE -> SkFileUse.SAVE
                        SkFileMode.DIRECTORY -> SkFileUse.DIRECTORY
                        SkFileMode.OPEN -> if (arePictures) SkFileUse.OPEN_PICTURES else SkFileUse.OPEN_FILE
                    },
                what = intent.getStringExtra(EXTRA_WHAT).orEmpty(),
                fileName = intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty(),
                mimeTypes = mimeTypes,
                isMultiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false),
            )
        }
    }
}

/** A contract of Android's picker, answered by the file dialog where that can be used. */
class SkFileContract<I, O>(
    private val picker: ActivityResultContract<I, O>,
    @StringRes private val what: Int,
    private val asFile: Boolean = false,
    private val kinds: List<String>? = null,
) : ActivityResultContract<I, O>() {
    override fun createIntent(
        context: Context,
        input: I,
    ): Intent = SkFileActivity.over(context, picker.createIntent(context, input), what, asFile, kinds)

    override fun parseResult(
        resultCode: Int,
        intent: Intent?,
    ): O = picker.parseResult(resultCode, intent)
}
