// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.widget.TextViewCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.R
import com.ichi2.anki.common.permissions.isExternalStorageManager
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.common.storage.CollectionHelper
import com.ichi2.anki.shiroikuma.chrome.skDialogTitle
import com.ichi2.utils.Permissions
import timber.log.Timber
import java.io.File

/**
 * Fork: all-files access, asked for at the start of the app (the global
 * black-yellow-theme skill, "All files access is requested at the start").
 *
 * ## When it asks
 *
 * - **At every start by hand** ([startedByHand]) while the grant is missing,
 *   wherever the collection is: the file dialog needs the access too.
 * - **Whenever the collection is on shared storage** and the grant is missing,
 *   however the deck list was reached. That is the state a restored install
 *   opens in (白い熊, 2026-09-27): the settings are back, `deckPath` included,
 *   the collection never left, and only the permission is gone. Everything
 *   looks restored and no deck can be read.
 *
 * It comes before the collection is looked at. Upstream's introduction and its
 * own question where to keep the collection come first; this one waits for them.
 *
 * ## Why it can be skipped
 *
 * A permission screen with no way past can make the app unopenable on a ROM
 * that will not grant it. "Not now" lasts until the next start by hand and is
 * never stored. A skip also stands in for upstream's own unskippable screen, so
 * the app opens on its "directory inaccessible" dialog, from which the path can
 * be changed. Nothing is opened or created: startup stops at the failed
 * directory check, before any collection is touched.
 */
object ShiroikumaAllFilesGate {
    /** "Not now", until the next start by hand; never persisted. */
    @Volatile
    var skippedThisLaunch = false
        private set

    /** The app was started from the launcher, and this start has not asked yet. */
    @Volatile
    private var isAskDue = false

    /** The request is on the screen: a deck list recreated under it must not open a second one. */
    @Volatile
    var isShowing = false
        internal set

    /** A start from the launcher: it asks again, whatever the last one was told. */
    fun startedByHand() {
        skippedThisLaunch = false
        isAskDue = true
    }

    /** Whether this build and platform have the access at all. */
    fun canRequest(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Permissions.canManageExternalStorage(context)

    fun isGranted(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isExternalStorageManager()

    /** Whether to ask now, on this device. */
    fun needsGate(context: Context): Boolean {
        // the cheap answers first: the platform is only asked once there is
        // something to ask it about (and Robolectric cannot answer it at all)
        if (skippedThisLaunch || !canRequest(context)) return false
        return needsGate(
            collectionPath = context.sharedPrefs().getString(CollectionHelper.PREF_COLLECTION_PATH, null),
            appPrivateRoots = appPrivateRoots(context),
            sdk = Build.VERSION.SDK_INT,
            canRequest = true,
            granted = isGranted(),
            skipped = false,
            byHand = isAskDue,
        )
    }

    /**
     * The decision, free of the platform. No path at all is upstream's first
     * run: its own set-up asks first, and this comes after it. An app-private
     * collection needs no permission itself, so only a start by hand asks. There
     * is nothing to ask for before Android 11 or in a flavor that does not
     * declare `MANAGE_EXTERNAL_STORAGE`.
     */
    @VisibleForTesting
    fun needsGate(
        collectionPath: String?,
        appPrivateRoots: List<File>,
        sdk: Int,
        canRequest: Boolean,
        granted: Boolean,
        skipped: Boolean,
        byHand: Boolean,
    ): Boolean {
        if (skipped || granted || !canRequest || sdk < Build.VERSION_CODES.R) return false
        if (collectionPath.isNullOrEmpty()) return false
        if (byHand) return true
        val path = File(collectionPath).absoluteFile.normalize()
        return appPrivateRoots.none { path.startsWith(it.absoluteFile.normalize()) }
    }

    /**
     * Where this app may write without any permission: its data directory,
     * and its `Android/data` and `Android/media` directories on every volume.
     */
    private fun appPrivateRoots(context: Context): List<File> =
        buildList {
            add(context.dataDir)
            // …/Android/data/<pkg>/files → …/Android/data/<pkg>
            context.getExternalFilesDirs(null).filterNotNull().mapNotNullTo(this) { it.parentFile }
            @Suppress("DEPRECATION") // still the only way to name the Android/media dirs
            addAll(context.externalMediaDirs.filterNotNull())
        }

    fun skip() {
        Timber.i("all-files gate: skipped for this start")
        skippedThisLaunch = true
        isAskDue = false
    }

    /**
     * The per-app page first, the global list as a fallback: EMUI has been
     * known to refuse the targeted intent, and a button that does nothing is
     * worse than one extra tap.
     *
     * @return whether a page opened
     */
    fun openAllFilesAccessSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val direct =
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                "package:${context.packageName}".toUri(),
            )
        return runCatching { context.startActivity(direct) }
            .recoverCatching {
                Timber.w(it, "all-files gate: per-app page refused; opening the list")
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }.onFailure { Timber.w(it, "all-files gate: no settings page at all") }
            .isSuccess
    }
}

/**
 * The request: a dialog over the deck list, on a transparent screen of its own
 * so that it outlives the folding of the phone. "Grant" opens Android's page;
 * back from there the app goes on, with the access or without it.
 */
class ShiroikumaAllFilesGateActivity : AnkiActivity() {
    private var dialog: Dialog? = null

    /** Android's page was opened: the next resume is the way back from it. */
    private var isPageOpened = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (showedActivityFailedScreen(savedInstanceState)) {
            return
        }
        super.onCreate(savedInstanceState)
        ShiroikumaAllFilesGate.isShowing = true
        window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        isPageOpened = savedInstanceState?.getBoolean(STATE_PAGE_OPENED) ?: false
        // on one line, also with a large system font
        val title =
            skDialogTitle(this, R.string.sk_all_files_gate_title, R.drawable.sk_ic_directory).apply {
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 12, 20, 1, TypedValue.COMPLEX_UNIT_SP)
            }
        dialog =
            MaterialAlertDialogBuilder(this)
                .setCustomTitle(title)
                .setMessage(R.string.sk_all_files_gate_body)
                .setPositiveButton(R.string.sk_all_files_gate_grant, null)
                .setNegativeButton(R.string.sk_all_files_gate_skip) { _, _ -> skipAndClose() }
                .setOnCancelListener { skipAndClose() }
                .create()
                .apply {
                    setCanceledOnTouchOutside(false)
                    show()
                    // not through the builder, which would close the dialog under Android's page
                    getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        isPageOpened = ShiroikumaAllFilesGate.openAllFilesAccessSettings(context)
                    }
                }
    }

    override fun onResume() {
        super.onResume()
        when {
            !ShiroikumaAllFilesGate.canRequest(this) || ShiroikumaAllFilesGate.isGranted() -> {
                Timber.i("all-files gate: access granted")
                setResult(RESULT_OK)
                finish()
            }
            isPageOpened -> skipAndClose()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PAGE_OPENED, isPageOpened)
    }

    override fun finish() {
        ShiroikumaAllFilesGate.isShowing = false
        super.finish()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        if (isFinishing) ShiroikumaAllFilesGate.isShowing = false
        super.onDestroy()
    }

    private fun skipAndClose() {
        ShiroikumaAllFilesGate.skip()
        setResult(RESULT_CANCELED)
        finish()
    }

    companion object {
        private const val STATE_PAGE_OPENED = "sk_page_opened"

        fun getIntent(context: Context) = Intent(context, ShiroikumaAllFilesGateActivity::class.java)
    }
}
