// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma

import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.IntentHandler
import com.ichi2.anki.IntroductionActivity
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.common.permissions.isExternalStorageManager
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.common.storage.CollectionHelper
import com.ichi2.utils.Permissions
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The request for all-files access: the dialog, the way back from Android's page, and the next start. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShiroikumaAllFilesRequestTest : RobolectricTest() {
    @Before
    fun declareAccess() {
        mockkObject(Permissions)
        every { Permissions.canManageExternalStorage(any()) } returns true
        mockkStatic(::isExternalStorageManager)
        setGranted(false)
        // app-private: only a start by hand asks
        targetContext.sharedPrefs().edit {
            putString(CollectionHelper.PREF_COLLECTION_PATH, targetContext.filesDir.absolutePath)
        }
        startByHand()
    }

    @After
    fun forgetAccess() {
        unmockkObject(Permissions)
        unmockkStatic(::isExternalStorageManager)
        ShiroikumaAllFilesGate.skip()
        ShiroikumaAllFilesGate.isShowing = false
    }

    private fun setGranted(granted: Boolean) {
        every { isExternalStorageManager() } returns granted
    }

    private fun startByHand() {
        Robolectric.buildActivity(IntentHandler::class.java, Intent(Intent.ACTION_MAIN)).create().destroy()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun open() =
        Robolectric
            .buildActivity(ShiroikumaAllFilesGateActivity::class.java)
            .setup()
            .also(::saveControllerForCleanup)
            .also { idle() }

    private fun press(button: Int) {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        idle()
    }

    private fun needsGate() = ShiroikumaAllFilesGate.needsGate(targetContext)

    @Test
    fun `Not now lasts until the next start by hand`() {
        assertThat(needsGate(), equalTo(true))
        val screen = open().get()
        assertThat(ShiroikumaAllFilesGate.isShowing, equalTo(true))
        press(DialogInterface.BUTTON_NEGATIVE)
        assertThat(screen.isFinishing, equalTo(true))
        assertThat(ShiroikumaAllFilesGate.isShowing, equalTo(false))
        assertThat(needsGate(), equalTo(false))
        startByHand()
        assertThat(needsGate(), equalTo(true))
    }

    @Test
    fun `Grant opens Android's page for this app and the grant closes the dialog`() {
        val screen = open()
        press(DialogInterface.BUTTON_POSITIVE)
        assertThat(screen.get().isFinishing, equalTo(false))
        val page = shadowOf(screen.get()).nextStartedActivity
        assertThat(page.action, equalTo(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION))
        assertThat(page.dataString, equalTo("package:${targetContext.packageName}"))
        screen.pause()
        setGranted(true)
        screen.resume()
        assertThat(screen.get().isFinishing, equalTo(true))
        assertThat(ShiroikumaAllFilesGate.skippedThisLaunch, equalTo(false))
        assertThat(needsGate(), equalTo(false))
    }

    @Test
    fun `back without the grant the app goes on and does not ask again`() {
        val screen = open()
        press(DialogInterface.BUTTON_POSITIVE)
        screen.pause().resume()
        assertThat(screen.get().isFinishing, equalTo(true))
        assertThat(needsGate(), equalTo(false))
    }

    private fun requestsOpenedBy(deckPicker: DeckPicker) =
        generateSequence { shadowOf(deckPicker).nextStartedActivity }
            .count { it.component?.className == ShiroikumaAllFilesGateActivity::class.java.name }

    private fun openDeckPicker(): DeckPicker {
        targetContext.sharedPrefs().edit { putBoolean(IntroductionActivity.PREF_INTRODUCTION_SLIDES_SHOWN, true) }
        return Robolectric
            .buildActivity(DeckPicker::class.java)
            .setup()
            .also(::saveControllerForCleanup)
            .get()
            .also { idle() }
    }

    @Test
    fun `the deck list opens the request, and only one when it is recreated under it`() {
        assertThat(requestsOpenedBy(openDeckPicker()), equalTo(1))
        ShiroikumaAllFilesGate.isShowing = true
        assertThat(requestsOpenedBy(openDeckPicker()), equalTo(0))
    }

    @Test
    fun `with the access the deck list asks nothing`() {
        setGranted(true)
        assertThat(requestsOpenedBy(openDeckPicker()), equalTo(0))
    }

    @Test
    fun `leaving the app for a moment leaves the dialog open`() {
        val screen = open()
        screen.pause().resume()
        assertThat(screen.get().isFinishing, equalTo(false))
    }

    @Test
    fun `a file opened from another app does not make the request due`() {
        ShiroikumaAllFilesGate.skip()
        Robolectric
            .buildActivity(IntentHandler::class.java, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "x"))
            .create()
            .destroy()
        idle()
        assertThat(ShiroikumaAllFilesGate.skippedThisLaunch, equalTo(true))
        assertThat(needsGate(), equalTo(false))
    }
}
