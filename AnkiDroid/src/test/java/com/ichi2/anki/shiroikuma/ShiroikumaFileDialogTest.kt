// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma

import android.app.Activity
import android.content.Intent
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.net.toFile
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.R
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.shiroikuma.file.SkFileActivity
import com.ichi2.anki.shiroikuma.file.SkFileDialogSearch
import com.ichi2.anki.shiroikuma.file.SkFileKinds
import com.ichi2.anki.shiroikuma.file.SkFilePrefs
import com.ichi2.anki.shiroikuma.file.SkFileUse
import com.ichi2.anki.shiroikuma.file.SkFilterHead
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/** The one file dialog: what it lists, what it answers, and the search with its filters. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w388dp-h850dp-xhdpi")
class ShiroikumaFileDialogTest : RobolectricTest() {
    private val root: File by lazy {
        File(Environment.getExternalStorageDirectory(), "dialog").apply {
            File(this, "sub").mkdirs()
            File(this, "deck.apkg").writeText("deck")
            File(this, "notes.csv").writeText("a,b")
            File(this, ".hidden.zip").writeText("zip")
            File(this, "sub/Old deck -- [227] (2019) sumo.apkg").writeText("old")
        }
    }

    private fun start(
        action: String,
        use: SkFileUse,
        fill: Intent.() -> Unit = {},
    ): ActivityController<SkFileActivity> {
        SkFilePrefs.setLastDirectory(targetContext, use, root)
        val intent = Intent(targetContext, SkFileActivity::class.java).setAction(action).apply(fill)
        val controller = Robolectric.buildActivity(SkFileActivity::class.java, intent).setup()
        saveControllerForCleanup(controller)
        return controller
    }

    private fun Activity.views(): List<View> {
        fun walk(view: View): List<View> =
            listOf(view) +
                ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } } ?: emptyList())
        return walk(findViewById(android.R.id.content))
    }

    private fun Activity.text(text: String): TextView? =
        views().filterIsInstance<TextView>().firstOrNull { it.isShown && it.text.toString() == text }

    /** Runs what the dialog does off the main thread until [isTrue]. */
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

    private fun tap(view: View?) {
        var target = view ?: throw AssertionError("nothing to tap")
        while (!target.hasOnClickListeners()) target = target.parent as View
        target.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun result(activity: Activity): Intent? {
        assertThat("finished", activity.isFinishing, equalTo(true))
        return shadowOf(activity).resultIntent
    }

    @Test
    fun `a marked file is opened with its name and content`() {
        val activity =
            start(Intent.ACTION_OPEN_DOCUMENT, SkFileUse.OPEN_FILE) {
                putExtra(Intent.EXTRA_MIME_TYPES, SkFileKinds.DECK_PACKAGES.toTypedArray())
            }.get()
        waitUntil("the list") { activity.text("deck.apkg") != null }
        assertThat("hidden files are not shown", activity.text(".hidden.zip"), equalTo(null))
        assertThat("nothing to open yet", activity.text(targetContext.getString(R.string.sk_file_dialog_open))!!.isEnabled, equalTo(false))
        tap(activity.text("deck.apkg"))
        assertThat("a tap marks and does not open", activity.isFinishing, equalTo(false))
        tap(activity.text(targetContext.getString(R.string.sk_file_dialog_open)))
        val uri = result(activity)!!.data!!
        assertThat(uri.scheme, equalTo("content"))
        assertThat(
            targetContext.contentResolver
                .openInputStream(uri)!!
                .bufferedReader()
                .readText(),
            equalTo("deck"),
        )
    }

    @Test
    fun `a save answers with the typed name in the open directory`() {
        val activity = start(Intent.ACTION_CREATE_DOCUMENT, SkFileUse.SAVE) { putExtra(Intent.EXTRA_TITLE, "new.zip") }.get()
        val field = activity.findViewById<EditText>(R.id.sk_file_name_field)
        assertThat(field.text.toString(), equalTo("new.zip"))
        field.setText("other.zip")
        tap(activity.text(targetContext.getString(R.string.sk_file_save_button)))
        assertThat(result(activity)!!.data!!.toFile(), equalTo(File(root, "other.zip")))
    }

    @Test
    fun `a name that exists is replaced only after a second word`() {
        val activity = start(Intent.ACTION_CREATE_DOCUMENT, SkFileUse.SAVE) { putExtra(Intent.EXTRA_TITLE, "deck.apkg") }.get()
        tap(activity.text(targetContext.getString(R.string.sk_file_save_button)))
        assertThat(activity.isFinishing, equalTo(false))
    }

    @Test
    fun `the directory that is open is the one chosen`() {
        val activity = start(Intent.ACTION_OPEN_DOCUMENT_TREE, SkFileUse.DIRECTORY).get()
        waitUntil("the list") { activity.text("sub") != null }
        tap(activity.text("sub"))
        tap(activity.text(targetContext.getString(R.string.sk_file_dialog_directory_use)))
        assertThat(result(activity)!!.data!!.toFile(), equalTo(File(root, "sub")))
    }

    @Test
    fun `the search looks below the open directory, filters, and lets the head step aside`() {
        val activity = start(Intent.ACTION_OPEN_DOCUMENT, SkFileUse.OPEN_FILE).get()
        waitUntil("the list") { activity.text("deck.apkg") != null }
        tap(activity.views().first { it.contentDescription == targetContext.getString(R.string.sk_fd_search_begin) })
        val search = activity.views().filterIsInstance<SkFileDialogSearch>().single()
        val field = activity.views().filterIsInstance<EditText>().first { it.isShown }
        field.setText("deck -- [227]")
        assertThat("the tag sign changes the way", search.way, equalTo(SkFileDialogSearch.Way.TAGS))
        waitUntil("the file below") { activity.text("Old deck -- [227] (2019) sumo.apkg") != null }
        waitUntil("only that one") { activity.text("deck.apkg") == null }
        val filters = activity.views().filterIsInstance<SkFilterHead>().single()
        waitUntil("the filters") { filters.isVisible }
        val title = targetContext.getString(R.string.sk_file_dialog_open_title)
        filters.setOpen(true)
        waitUntil("the head is away") { activity.text(title) == null }
        filters.setOpen(false)
        waitUntil("the head is back") { activity.text(title) != null }
    }

    @Test
    fun `the pills of the foot stand 12 dp apart`() {
        val activity = start(Intent.ACTION_OPEN_DOCUMENT, SkFileUse.OPEN_FILE).get()
        waitUntil("the list") { activity.text("deck.apkg") != null }
        val cancel = activity.text(targetContext.getString(android.R.string.cancel))!!
        val main = activity.text(targetContext.getString(R.string.sk_file_dialog_open))!!
        assertThat(main.left - cancel.right, equalTo(Math.round(12 * activity.resources.displayMetrics.density)))
    }

    @Test
    fun `without all files access Android's own picker is used`() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT)
        assertThat(SkFileActivity.over(targetContext, picker, R.string.sk_file_what_csv), sameInstance(picker))
    }
}
