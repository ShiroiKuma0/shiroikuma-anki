// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the screen under the share dialog — transparent, over the one that shares. As an
 * activity of its own it outlives the folding of the phone, and with it an editor that is open.
 */

package com.ichi2.anki.shiroikuma.share

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import com.ichi2.anki.AnkiActivity
import timber.log.Timber

class SkShareActivity : AnkiActivity() {
    private var dialog: SkShareDialog? = null
    private var isWide = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (showedActivityFailedScreen(savedInstanceState)) {
            return
        }
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        val share = IntentCompat.getParcelableExtra(intent, EXTRA_SHARE, Intent::class.java)
        if (share == null) {
            finish()
            return
        }
        isWide = SkShareDialog.isWide(resources.configuration)
        showDialog(share)
    }

    private fun showDialog(share: Intent) {
        dialog = SkShareDialog(this, share, { showDialog(share) }, ::onSent, ::finish)
    }

    override fun onDestroy() {
        dialog?.takeDown()
        super.onDestroy()
    }

    // One column folded, two unfolded.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isWideNow = SkShareDialog.isWide(newConfig)
        if (isWideNow != isWide) {
            isWide = isWideNow
            dialog?.setWide(isWideNow)
        }
    }

    /** Tells the one who shares which app took it, in the way of Android's own sheet. */
    private fun onSent(component: ComponentName) {
        val callback = IntentCompat.getParcelableExtra(intent, EXTRA_CALLBACK, IntentSender::class.java) ?: return
        try {
            callback.sendIntent(this, 0, Intent().putExtra(Intent.EXTRA_CHOSEN_COMPONENT, component), null, null)
        } catch (e: IntentSender.SendIntentException) {
            Timber.w(e, "the chosen app could not be reported")
        }
    }

    companion object {
        private const val EXTRA_SHARE = "sk_share"
        private const val EXTRA_CALLBACK = "sk_callback"

        /** The share dialog for [share], in the place of [Intent.createChooser]. */
        fun chooser(
            context: Context,
            share: Intent,
            callback: IntentSender?,
        ): Intent =
            Intent(context, SkShareActivity::class.java)
                .putExtra(EXTRA_SHARE, share)
                .putExtra(EXTRA_CALLBACK, callback)
    }
}
