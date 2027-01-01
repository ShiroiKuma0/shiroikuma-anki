// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.R
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.shiroikuma.chrome.SkColorPickerDialog
import com.ichi2.anki.shiroikuma.share.SkShare
import com.ichi2.anki.shiroikuma.share.SkShareActivity
import com.ichi2.anki.shiroikuma.share.SkShareEditor
import com.ichi2.anki.shiroikuma.share.SkSharePicture
import com.ichi2.anki.shiroikuma.share.SkSharePill
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.TimeUnit

/** The share dialog: its pills, what is remembered of them, and where the file goes. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w388dp-h850dp-xhdpi")
class ShiroikumaShareDialogTest : RobolectricTest() {
    private fun component(name: String) = ComponentName("test.${name.lowercase()}", "test.${name.lowercase()}.Send")

    private fun key(name: String) = component(name).flattenToString()

    private fun installApps(vararg names: String) {
        val packages = shadowOf(targetContext.packageManager)
        for (name in names) {
            val component = component(name)
            packages.addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = component.packageName
                    this.name = component.className
                    nonLocalizedLabel = name
                    exported = true
                },
            )
            packages.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_SEND).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataType("*/*")
                },
            )
        }
    }

    private fun open(): SkShareActivity {
        val share =
            Intent(Intent.ACTION_SEND)
                .setType("application/apkg")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://test/deck.apkg"))
        val callback =
            PendingIntent.getBroadcast(
                targetContext,
                0,
                Intent("test.SHARED").setPackage(targetContext.packageName),
                PendingIntent.FLAG_MUTABLE,
            )
        val controller =
            Robolectric
                .buildActivity(
                    SkShareActivity::class.java,
                    SkShareActivity.chooser(targetContext, share, callback.intentSender),
                ).setup()
        saveControllerForCleanup(controller)
        idle()
        return controller.get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun views(): List<View> {
        fun walk(view: View): List<View> =
            listOf(view) +
                ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }.orEmpty())
        return walk(ShadowDialog.getLatestDialog().window!!.decorView)
    }

    private fun pills(): List<String> {
        val list = views().filterIsInstance<RecyclerView>().single()
        return (0 until list.childCount).map { ((list.getChildAt(it) as ViewGroup).getChildAt(1) as TextView).text.toString() }
    }

    private fun tap(text: String) {
        var target: View = views().filterIsInstance<TextView>().first { it.isShown && it.text.toString() == text }
        while (!target.hasOnClickListeners()) target = target.parent as View
        target.performClick()
        idle()
    }

    private fun string(id: Int) = targetContext.getString(id)

    @Test
    fun `the apps stand by name until they are ordered, and Add stands last`() {
        installApps("Mail", "Archive", "Chat")
        open()
        assertThat(pills(), equalTo(listOf("Archive", "Chat", "Mail", string(R.string.sk_share_add))))
        SkShare.saveOrder(listOf(key("Mail"), key("Archive"), key("Chat")))
        open()
        assertThat(pills(), equalTo(listOf("Mail", "Archive", "Chat", string(R.string.sk_share_add))))
    }

    @Test
    fun `a hidden app comes back through Add`() {
        installApps("Mail", "Chat")
        SkShare.setHidden(key("Mail"), true)
        open()
        assertThat(pills(), equalTo(listOf("Chat", string(R.string.sk_share_add))))
        tap(string(R.string.sk_share_add))
        tap(targetContext.getString(R.string.sk_share_hidden_format, 1))
        tap("Mail")
        assertThat(pills(), equalTo(listOf("Chat", "Mail", string(R.string.sk_share_add))))
        assertThat(SkShare.hidden.size, equalTo(0))
    }

    @Test
    fun `an edit changes the pill and leaves its place`() {
        installApps("Mail", "Archive", "Chat")
        SkShare.setEdit(key("Archive"), SkShare.Edit("Zeta", "star", 0xFF33DD33.toInt(), colorsFrame = true, colorsText = false))
        open()
        assertThat(pills(), equalTo(listOf("Zeta", "Chat", "Mail", string(R.string.sk_share_add))))
    }

    @Test
    fun `the file goes to the app that was tapped, and the sharer hears of it`() {
        installApps("Mail")
        val activity = open()
        tap("Mail")
        val started = shadowOf(activity).nextStartedActivity
        assertThat(started.component, equalTo(component("Mail")))
        assertThat(started.type, equalTo("application/apkg"))
        val told =
            shadowOf(
                targetContext.applicationContext as android.app.Application,
            ).broadcastIntents.last { it.action == "test.SHARED" }
        @Suppress("DEPRECATION")
        assertThat(told.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT), equalTo(component("Mail")))
        assertThat("our screen is gone", activity.isFinishing, equalTo(true))
    }

    @Test
    fun `Cancel sends nothing and closes the screen`() {
        installApps("Mail")
        val activity = open()
        tap(string(android.R.string.cancel))
        assertThat(shadowOf(activity).nextStartedActivity, nullValue())
        assertThat(activity.isFinishing, equalTo(true))
    }

    @Test
    fun `the editor keeps a new name, and Reset takes it back`() {
        installApps("Mail", "Chat")
        val activity = open()
        val pill =
            SkSharePill(key("Mail"), "Mail", { null })
        var saved = 0

        fun edit() {
            SkShareEditor(activity, pill, isNew = false, isProtected = false) { saved++ }
            idle()
        }
        edit()
        views().filterIsInstance<EditText>().single().setText("Post")
        tap(string(R.string.sk_file_save_button))
        assertThat(SkShare.edits[key("Mail")]?.name, equalTo("Post"))
        edit()
        tap(string(R.string.sk_share_reset))
        tap(string(R.string.sk_file_save_button))
        assertThat(SkShare.edits[key("Mail")], nullValue())
        assertThat(saved, equalTo(2))
    }

    @Test
    fun `a direct target whose app is gone stays, to be removed`() {
        installApps("Mail")
        SkShare.saveLink(null, SkShare.Link("test.gone", "42", "Family"), null)
        open()
        assertThat(pills(), equalTo(listOf("Family", "Mail", string(R.string.sk_share_add))))
    }

    @Test
    fun `what is remembered travels in the export`() {
        SkShare.saveOrder(listOf("a", "b"))
        SkShare.setHidden("c", true)
        SkShare.setEdit("a", SkShare.Edit("Post", null, null, colorsFrame = false, colorsText = false))
        SkShare.saveLink(null, SkShare.Link("test.gone", "42", "Family"), null)
        val json = ShiroikumaUi.exportSettingsJson(targetContext) { it.startsWith("sk_") }
        for (each in listOf("order", "hidden", "edits", "links")) assertThat(json, containsString("sk_ui_share_$each"))
    }

    private fun edit(activity: SkShareActivity) {
        SkShareEditor(activity, SkSharePill(key("Mail"), "Mail", { null }), isNew = false, isProtected = false) {}
        idle()
    }

    private fun waitUntil(
        what: String,
        isTrue: () -> Boolean,
    ) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            if (isTrue()) return
            Thread.sleep(20)
        }
        throw AssertionError("not in time: $what")
    }

    @Test
    fun `any app's icon can be taken, found by its name`() {
        installApps("Mail")
        for (name in listOf("Weather", "Maps")) {
            shadowOf(targetContext.packageManager).installPackage(
                PackageInfo().apply {
                    packageName = "test.icons.${name.lowercase()}"
                    applicationInfo =
                        ApplicationInfo().apply {
                            packageName = "test.icons.${name.lowercase()}"
                            nonLocalizedLabel = name
                        }
                },
            )
        }
        edit(open())
        val save = views().first { it is TextView && it.text.toString() == string(R.string.sk_file_save_button) }
        tap(string(R.string.sk_share_app_icon))
        val search = views().filterIsInstance<EditText>().single()
        waitUntil("the apps") { views().any { it is TextView && it.text.toString() == "Weather" } }
        search.setText("MAP icons")
        idle()
        assertThat("only the one with both words", views().none { it is TextView && it.text.toString() == "Weather" }, equalTo(true))
        tap("Maps")
        save.performClick()
        val kept = SkShare.edits[key("Mail")]!!
        assertThat(kept.isAppIcon, equalTo(true))
        assertThat(SkSharePicture.decode(targetContext, kept.picture!!)!!.intrinsicWidth > 0, equalTo(true))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a picture gives its middle square, 96 px on each side`() {
        val wide = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) for (y in 0 until 200) wide.setPixel(x, y, if (x in 100 until 300) Color.GREEN else Color.RED)
        val file = File(targetContext.cacheDir, "wide.png")
        file.outputStream().use { wide.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val made = SkSharePicture.ofFile(targetContext.contentResolver, Uri.fromFile(file))!!
        val bytes = android.util.Base64.decode(made, android.util.Base64.DEFAULT)
        val square = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertThat(square.width to square.height, equalTo(96 to 96))
        for (at in listOf(3, 48, 92)) assertThat("at $at", square.getPixel(at, 48), equalTo(Color.GREEN))
        file.writeText("no picture")
        assertThat(SkSharePicture.ofFile(targetContext.contentResolver, Uri.fromFile(file)), nullValue())
    }

    @Test
    fun `a picture kept with a pill is read again, and a glyph takes its place`() {
        val picture = SkSharePicture.ofIcon(ColorDrawable(Color.GREEN))
        SkShare.setEdit(
            key("Mail"),
            SkShare.Edit(null, null, null, colorsFrame = false, colorsText = false, picture = picture, isAppIcon = false),
        )
        assertThat(SkShare.edits[key("Mail")]!!.picture, equalTo(picture))
        assertThat(SkShare.edits[key("Mail")]!!.isAppIcon, equalTo(false))
        installApps("Mail")
        edit(open())
        tap(string(R.string.sk_share_reset))
        tap(string(R.string.sk_file_save_button))
        assertThat(SkShare.edits[key("Mail")], nullValue())
    }

    @Test
    fun `in the colour picker sliders, field and preview follow each other`() {
        val activity = open()
        val seen = mutableListOf<Int>()
        var result: Int? = null
        SkColorPickerDialog(activity, 0xFF102030.toInt(), "Colour", {
            seen += it
            View(activity)
        }) { result = it }
        idle()
        val sliders = views().filterIsInstance<SeekBar>()
        assertThat(sliders.map { it.progress }, equalTo(listOf(0x10, 0x20, 0x30)))
        sliders[0].progress = 0xFF
        val field = views().filterIsInstance<EditText>().single()
        assertThat(field.text.toString(), equalTo("#FFFF2030"))
        field.setText("#FF00FF01")
        assertThat(sliders.map { it.progress }, equalTo(listOf(0, 0xFF, 1)))
        field.setText("#FF00")
        assertThat("half a code changes nothing", sliders.map { it.progress }, equalTo(listOf(0, 0xFF, 1)))
        assertThat(seen.last(), equalTo(0xFF00FF01.toInt()))
        views().first { it.id == android.R.id.button1 }.performClick()
        idle()
        assertThat(result, equalTo(0xFF00FF01.toInt()))
    }
}
