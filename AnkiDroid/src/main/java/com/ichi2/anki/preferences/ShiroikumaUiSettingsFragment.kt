// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.preferences

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.SpannableString
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toFile
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceGroupAdapter
import androidx.preference.SwitchPreferenceCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.shiroikuma.AutomationAuth
import com.ichi2.anki.shiroikuma.SecondaryActionPreference
import com.ichi2.anki.shiroikuma.ShiroikumaAllFilesGate
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.anki.shiroikuma.ShiroikumaExport
import com.ichi2.anki.shiroikuma.ShiroikumaUi
import com.ichi2.anki.shiroikuma.chrome.Pills
import com.ichi2.anki.shiroikuma.chrome.SectionIndex
import com.ichi2.anki.shiroikuma.chrome.SkColorPickerDialog
import com.ichi2.anki.shiroikuma.chrome.SkIndexPreference
import com.ichi2.anki.shiroikuma.chrome.SkLanguage
import com.ichi2.anki.shiroikuma.chrome.SkPageState
import com.ichi2.anki.shiroikuma.chrome.SkPreferences
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRolePreference
import com.ichi2.anki.shiroikuma.chrome.SkRoles
import com.ichi2.anki.shiroikuma.chrome.SkSection
import com.ichi2.anki.shiroikuma.chrome.SkSectionCategory
import com.ichi2.anki.shiroikuma.chrome.SkSections
import com.ichi2.anki.shiroikuma.chrome.SkTheme
import com.ichi2.anki.shiroikuma.chrome.SkWidgets
import com.ichi2.anki.shiroikuma.file.SkFileContract
import com.ichi2.anki.shiroikuma.file.SkFilterPrefs
import com.ichi2.anki.shiroikuma.file.SkTagStore
import com.ichi2.anki.snackbar.showSnackbar
import com.ichi2.preferences.SliderPreference
import com.ichi2.utils.ContentResolverUtil
import com.ichi2.utils.TruncatedString
import com.ichi2.utils.copyToClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ankiweb.rsdroid.exceptions.BackendInterruptedException
import timber.log.Timber
import java.io.IOException
import java.io.OutputStream
import com.ichi2.anki.common.android.R as CommonR

/**
 * Fork: the "白い熊 暗記 UI" page — colour and font management for the app UI,
 * plus the category-based Export / Import panel at the top (Kōjiki flow,
 * kxkb styling, ArcaneChat pill buttons).
 * @see ShiroikumaUi
 * @see ShiroikumaExport
 */
class ShiroikumaUiSettingsFragment : SettingsFragment() {
    override val preferenceResource: Int
        get() = R.xml.preferences_shiroikuma_ui
    override val analyticsScreenNameConstant: String
        get() = "prefs.shiroikumaUi"

    private data class FontGroup(
        val role: String,
        @StringRes val fontKey: Int,
        @StringRes val resetKey: Int,
        @StringRes val sizeKey: Int,
        @StringRes val weightKey: Int,
        @StringRes val previewKey: Int,
    )

    private val fontGroups =
        listOf(
            FontGroup(
                ShiroikumaUi.ROLE_MENU,
                R.string.pref_sk_menu_font_key,
                R.string.pref_sk_menu_font_reset_key,
                R.string.pref_sk_menu_font_size_key,
                R.string.pref_sk_menu_font_weight_key,
                R.string.pref_sk_menu_font_preview_key,
            ),
            FontGroup(
                ShiroikumaUi.ROLE_DECK,
                R.string.pref_sk_deck_font_key,
                R.string.pref_sk_deck_font_reset_key,
                R.string.pref_sk_deck_font_size_key,
                R.string.pref_sk_deck_font_weight_key,
                R.string.pref_sk_deck_font_preview_key,
            ),
            FontGroup(
                ShiroikumaUi.ROLE_SETTINGS,
                R.string.pref_sk_settings_font_key,
                R.string.pref_sk_settings_font_reset_key,
                R.string.pref_sk_settings_font_size_key,
                R.string.pref_sk_settings_font_weight_key,
                R.string.pref_sk_settings_font_preview_key,
            ),
        )

    private fun group(role: String) = fontGroups.first { it.role == role }

    /** Which role the open SAF picker is choosing a font file for */
    private var pendingFontRole: String? = null

    private val fontPicker =
        registerForActivityResult(
            SkFileContract(
                ActivityResultContracts.OpenDocument(),
                R.string.sk_file_what_font,
                kinds = listOf("font/*", "application/octet-stream"),
            ),
        ) { uri ->
            val role = pendingFontRole
            pendingFontRole = null
            if (uri == null || role == null) return@registerForActivityResult
            val name =
                try {
                    ContentResolverUtil.getFileName(requireContext().contentResolver, uri)
                } catch (e: Exception) {
                    Timber.w(e, "could not obtain font file name")
                    "font"
                }
            if (ShiroikumaUi.importFont(requireContext(), uri, name, role)) {
                refreshFontSummary(role)
                refreshFontPreview(role)
            } else {
                showSnackbar(R.string.sk_font_import_failed)
            }
        }

    // Export / Import panel (Kōjiki flow: persisted export directory, category
    // checkboxes, ArcaneChat pill buttons, yellow-bordered result dialogs)

    private var eximDialog: AlertDialog? = null
    private var eximDirValue: TextView? = null
    private var eximStatus: TextView? = null
    private var eximExportButton: Button? = null
    private var eximImportButton: Button? = null
    private var eximProgressDialog: AlertDialog? = null
    private var eximProgressText: TextView? = null

    /** Set by the "Cancel export" pill; polled by the export pipeline (any thread) */
    @Volatile
    private var eximCancelRequested = false

    /** Deletes the partial export file when the export fails or is cancelled */
    private var eximPartialDeleter: (() -> Unit)? = null

    /**
     * The media count+size tally: started once when the panel first opens,
     * rendered live under the Collection line, and read again by the export
     * meter — which thus picks up the running numbers instead of recounting.
     */
    private var eximMediaTally: ShiroikumaExport.MediaTally? = null
    private var eximMediaLine: TextView? = null
    private var eximIncludeMedia: CheckBox? = null

    private fun ensureMediaTally() {
        if (eximMediaTally != null) return
        val tally = ShiroikumaExport.MediaTally()
        eximMediaTally = tally
        lifecycleScope.launch {
            runCatching { ShiroikumaExport.tallyMedia(tally) }
                .onFailure { Timber.w(it, "media tally failed") }
        }
    }

    /** Repaints the media line every 250ms until the tally finishes (or the panel closes) */
    private fun startMediaLineUpdater() {
        lifecycleScope.launch {
            while (eximMediaLine != null) {
                renderMediaLine()
                if (eximMediaTally?.done == true) break
                delay(250)
            }
        }
    }

    private fun renderMediaLine() {
        val tally = eximMediaTally ?: return
        val line = eximMediaLine ?: return
        val text =
            getString(
                R.string.sk_eim_media_line,
                tally.files.get(),
                Formatter.formatShortFileSize(line.context, tally.bytes.get()),
            )
        line.text = if (tally.done) text else "$text…"
    }

    private val eximChecks = LinkedHashMap<ShiroikumaExport.Cat, CheckBox>()

    /** Categories ticked when the save-as / import file picker was launched */
    private var pendingExportCats: Set<ShiroikumaExport.Cat>? = null
    private var pendingExportName: String? = null
    private var pendingImportCats: Set<ShiroikumaExport.Cat>? = null

    /** The tag list that the search of the file dialog reads. */
    private val tagListPicker =
        registerForActivityResult(
            SkFileContract(
                ActivityResultContracts.OpenDocument(),
                R.string.sk_file_what_tag_list,
                asFile = true,
                kinds = listOf("text/plain"),
            ),
        ) { uri ->
            if (uri == null) return@registerForActivityResult
            // a document of Android's picker is readable after a restart only with this
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                runCatching {
                    requireContext().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            SkTagStore.set(requireContext(), uri)
            refreshTagListRow()
        }

    private val eximDirPicker =
        registerForActivityResult(
            SkFileContract(ActivityResultContracts.OpenDocumentTree(), R.string.sk_file_what_export_dir),
        ) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            ShiroikumaExport.setDirUri(requireContext(), uri)
            refreshEximStatus()
        }

    /** Save-as fallback when no export directory is configured yet */
    private val eximSaveAsPicker =
        registerForActivityResult(
            SkFileContract(ActivityResultContracts.CreateDocument("application/zip"), R.string.sk_file_what_export_zip),
        ) { uri ->
            val cats = pendingExportCats
            val name = pendingExportName
            pendingExportCats = null
            pendingExportName = null
            if (uri == null || cats == null || name == null) return@registerForActivityResult
            val context = requireContext()
            launchEximExport(cats, name) {
                eximPartialDeleter = {
                    if (uri.scheme == ContentResolver.SCHEME_FILE) {
                        uri.toFile().delete()
                    } else {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }
                }
                context.contentResolver.openOutputStream(uri)
                    ?: throw IOException("could not open the chosen file for writing")
            }
        }

    private val eximImportPicker =
        registerForActivityResult(
            SkFileContract(
                ActivityResultContracts.OpenDocument(),
                R.string.sk_file_what_import_zip,
                kinds = listOf("application/zip"),
            ),
        ) { uri ->
            val cats = pendingImportCats
            pendingImportCats = null
            if (uri == null || cats == null) return@registerForActivityResult
            runEximImport(uri, cats)
        }

    override fun initSubscreen() {
        for (fontGroup in fontGroups) setupFontGroup(fontGroup)

        requirePreference<Preference>(R.string.pref_sk_eximport_key).setOnPreferenceClickListener {
            showEximportDialog()
            true
        }
        // Fork spec: the export directory is queried when the page opens for
        // the latest export; the row summary carries the answer.
        refreshEximStatus()
        setupAutomationRows()

        requirePreference<Preference>(R.string.pref_sk_reset_key).setOnPreferenceClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.sk_reset_all_confirm)
                .setPositiveButton(CommonR.string.dialog_ok) { _, _ -> resetAll() }
                .setNegativeButton(CommonR.string.dialog_cancel, null)
                .show()
            true
        }

        // SliderPreference hardcodes its layoutResource in init, so the
        // kxkb-style indented slider layout must be assigned here
        applySliderLayouts(preferenceScreen)
        buildPage()
    }

    // The page: a folding accordion with a draggable chip index on top. The sections are the
    // SkSectionCategory nodes of the XML; their colour rows come from the role table.

    private val sections = mutableListOf<SkSectionCategory>()
    private var indexPref: SkIndexPreference? = null
    private var linkPref: Preference? = null

    /** Rows hidden for a reason of their own (the automation token), whatever the fold state */
    private val hiddenRows = mutableSetOf<String>()

    private fun buildPage() {
        val context = requireContext()
        val screen = preferenceScreen
        SkTheme.markCurrent(requireActivity())
        sections.clear()
        builtSections.clear()
        for (section in SkSection.entries) {
            val cat = screen.findPreference<SkSectionCategory>(SkSectionCategory.PREFIX + section.key) ?: continue
            // icon and colour come from the registry, the same pair the chip draws
            cat.section = section
            cat.onToggle = { setSectionOpen(it, !SkPageState.isOpen(context, it.sectionKey)) }
            sections += cat
            if (SkPageState.isOpen(context, section.key)) addRoleRows(cat)
        }

        // App language: one row, "Language: ‹current›", a pill that opens the picker
        sections.firstOrNull { it.sectionKey == SkSection.LANGUAGE.key }?.let { language ->
            language.addPreference(
                actionRow("sk_ui_language", R.string.sk_language_row, R.string.sk_language_row_summary) {
                    SkLanguage.showPicker(requireActivity())
                }.apply {
                    title = getString(R.string.sk_language_row, SkLanguage.currentName(context))
                    extras.putBoolean(SkPreferences.EXTRA_MAIN, true)
                    extras.putBoolean(SkPreferences.EXTRA_OPENS, true)
                },
            )
        }

        sections.firstOrNull { it.sectionKey == SkSection.MAINTENANCE.key }?.let { maintenance ->
            maintenance.addPreference(
                actionRow("sk_ui_reset_order", R.string.sk_reset_section_order, R.string.sk_reset_section_order_summary) {
                    SkPageState.resetOrder(context)
                    applySectionOrder()
                },
            )
            maintenance.addPreference(
                actionRow("sk_ui_reset_colours", R.string.sk_reset_all_colours, R.string.sk_reset_all_colours_summary) {
                    MaterialAlertDialogBuilder(context)
                        .setMessage(R.string.sk_reset_all_colours_confirm)
                        .setPositiveButton(CommonR.string.dialog_ok) { _, _ ->
                            SkRoles.resetAll()
                            requireActivity().recreate()
                        }.setNegativeButton(CommonR.string.dialog_cancel, null)
                        .show()
                },
            )
        }
        sections.firstOrNull { it.sectionKey == SkSection.MAINTENANCE.key }?.addPreference(
            actionRow("sk_ui_reset_filter_order", R.string.sk_ui_reset_filter_order, R.string.sk_ui_reset_filter_order_desc) {
                SkFilterPrefs.resetOrder()
            },
        )
        // the tag list of the file dialog's search
        tagListPref =
            actionRow("sk_ui_tag_list_row", R.string.sk_file_tag_list_title, R.string.sk_file_tag_list_none) {
                tagListPicker.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
            }.apply { extras.putBoolean(SkPreferences.EXTRA_OPENS, true) }
        sections.firstOrNull { it.sectionKey == SkSection.DIALOGS.key }?.addPreference(tagListPref!!)
        refreshTagListRow()
        if (ShiroikumaAllFilesGate.canRequest(context)) {
            allFilesPref =
                actionRow("sk_ui_all_files_row", R.string.sk_all_files_gate_title, R.string.sk_all_files_row_missing) {
                    ShiroikumaAllFilesGate.openAllFilesAccessSettings(context)
                }.apply { extras.putBoolean(SkPreferences.EXTRA_OPENS, true) }
            sections.firstOrNull { it.sectionKey == SkSection.DIALOGS.key }?.addPreference(allFilesPref!!)
            refreshAllFilesRow()
        }
        // the section's one panel is its main action; it opens something
        requirePreference<Preference>(R.string.pref_sk_eximport_key).extras.apply {
            putBoolean(SkPreferences.EXTRA_MAIN, true)
            putBoolean(SkPreferences.EXTRA_OPENS, true)
        }
        for (fontGroup in fontGroups) {
            requirePreference<Preference>(fontGroup.fontKey).extras.putBoolean(SkPreferences.EXTRA_OPENS, true)
        }

        // the link to the app's own settings: the first, thick pill of the page
        linkPref =
            actionRow("sk_ui_app_settings", R.string.sk_app_settings, R.string.sk_app_settings_summary) {
                startActivity(PreferencesActivity.getIntent(context))
            }.apply {
                extras.putBoolean(SkPreferences.EXTRA_MAIN, true)
                extras.putBoolean(SkPreferences.EXTRA_OPENS, true)
            }
        indexPref =
            SkIndexPreference(
                context,
                {
                    orderedSections().map {
                        SectionIndex.Item(it.sectionKey, it.title ?: "", it.section.icon, SkSections.color(it.section))
                    }
                },
                object : SectionIndex.Listener {
                    override fun onJump(key: String) {
                        sections.firstOrNull { it.sectionKey == key }?.let { jumpToSection(it) }
                    }

                    override fun onReordered(order: List<String>) {
                        // posted: the drag is still being dispatched to the chips this rebuild replaces
                        view?.post {
                            SkPageState.setOrder(context, order)
                            applySectionOrder()
                        }
                    }
                },
            )
        screen.addPreference(linkPref!!)
        screen.addPreference(indexPref!!)
        applySectionOrder()
        sections.forEach(::applyFold)
        SkPreferences.decorate(screen)
    }

    private var tagListPref: Preference? = null

    private var allFilesPref: Preference? = null

    /** Says whether all-files access is granted; it is changed on a page of Android's. */
    private fun refreshAllFilesRow() {
        allFilesPref?.setSummary(
            if (ShiroikumaAllFilesGate.isGranted()) R.string.sk_all_files_row_granted else R.string.sk_all_files_row_missing,
        )
    }

    override fun onResume() {
        super.onResume()
        refreshAllFilesRow()
    }

    /** Says which tag list is set and how many tags it holds. */
    private fun refreshTagListRow() {
        val context = context ?: return
        val uri = SkTagStore.uri(context)
        if (uri == null) {
            tagListPref?.setSummary(R.string.sk_file_tag_list_none)
            return
        }
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { SkTagStore.tags(context).size }
            tagListPref?.summary =
                (uri.lastPathSegment ?: uri.toString()) + "\n" + getString(R.string.sk_file_tag_list_count_format, count)
        }
    }

    private val builtSections = mutableSetOf<String>()

    /** The colour rows of a section, one per role; built when the section is first opened */
    private fun addRoleRows(cat: SkSectionCategory) {
        if (!builtSections.add(cat.sectionKey)) return
        val context = requireContext()
        SkRole.entries.filter { it.section.key == cat.sectionKey }.forEachIndexed { i, role ->
            cat.addPreference(
                SkRolePreference(context, role).apply {
                    order = -1000 + i
                    setOnPreferenceClickListener {
                        showColorDialog(role)
                        true
                    }
                },
            )
        }
        SkPreferences.decorate(cat)
    }

    private fun actionRow(
        rowKey: String,
        @StringRes titleRes: Int,
        @StringRes summaryRes: Int,
        onClick: () -> Unit,
    ): Preference =
        Preference(requireContext()).apply {
            key = rowKey
            isPersistent = false
            layoutResource = R.layout.sk_preference_row
            setTitle(titleRes)
            setSummary(summaryRes)
            setOnPreferenceClickListener {
                onClick()
                true
            }
        }

    private fun orderedSections(): List<SkSectionCategory> {
        val order = SkPageState.order(requireContext(), sections.map { it.sectionKey })
        return order.mapNotNull { k -> sections.firstOrNull { it.sectionKey == k } }
    }

    /** The settings link and the index stay on top; the sections follow in their stored order */
    private fun applySectionOrder() {
        linkPref?.order = 0
        indexPref?.order = 1
        orderedSections().forEachIndexed { i, cat -> cat.order = 10 + i }
        indexPref?.refresh()
    }

    private fun applyFold(cat: SkSectionCategory) {
        val open = SkPageState.isOpen(requireContext(), cat.sectionKey)
        for (i in 0 until cat.preferenceCount) {
            val row = cat.getPreference(i)
            row.isVisible = open && row.key !in hiddenRows
        }
    }

    private fun setSectionOpen(
        cat: SkSectionCategory,
        open: Boolean,
    ) {
        SkPageState.setOpen(requireContext(), cat.sectionKey, open)
        if (open) addRoleRows(cat)
        applyFold(cat)
        cat.refresh()
    }

    /** A tap on a chip: unfold the section and bring its heading to the top of the page */
    @SuppressLint("RestrictedApi")
    private fun jumpToSection(cat: SkSectionCategory) {
        setSectionOpen(cat, true)
        listView?.post {
            val list = listView ?: return@post
            val position = (list.adapter as? PreferenceGroupAdapter)?.getPreferenceAdapterPosition(cat) ?: return@post
            if (position >= 0) (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(position, 0)
        }
    }

    /** Shows or hides a row for a reason of its own, on top of its section's fold state */
    private fun setRowHidden(
        row: Preference,
        hidden: Boolean,
    ) {
        if (hidden) hiddenRows.add(row.key) else hiddenRows.remove(row.key)
        val cat = row.parent as? SkSectionCategory
        row.isVisible = !hidden && (cat == null || SkPageState.isOpen(requireContext(), cat.sectionKey))
    }

    private fun applySliderLayouts(preferenceGroup: PreferenceGroup) {
        for (i in 0 until preferenceGroup.preferenceCount) {
            when (val preference = preferenceGroup.getPreference(i)) {
                is PreferenceGroup -> applySliderLayouts(preference)
                is SliderPreference -> preference.layoutResource = R.layout.sk_preference_slider
            }
        }
    }

    private fun resetAll() {
        ShiroikumaUi.resetAll(requireContext())
        // every screen is rebuilt: upstream's layouts read the colours through the theme
        requireActivity().recreate()
    }

    /** Relaunch into a fresh DeckPicker so colours, controls and theme all reload. */
    private fun restartApp() {
        val intent =
            Intent(requireContext(), DeckPicker::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
        startActivity(intent)
        requireActivity().finish()
    }

    /**
     * The automation surface's three rows — the master switch, "Use
     * authorization token?", and the token itself — appended below the
     * Export / Import row because this is a backup feature and every sister app
     * puts them in the same place.
     *
     * The token row is shown **only while a token is being asked for**: a
     * 48-character secret sitting under an off switch invites 白い熊 to paste it
     * somewhere it will do nothing.
     *
     * All three values live in [AutomationAuth]'s own device-local prefs file,
     * so they are neither exported nor touched by "Reset all to defaults":
     * repainting the UI must not silently break 白い熊's 保存復元 batch.
     */
    private fun setupAutomationRows() {
        val context = requireContext()
        val switch = requirePreference<SwitchPreferenceCompat>(R.string.pref_sk_automation_enabled_key)
        switch.isChecked = AutomationAuth.enabled(context)
        switch.setOnPreferenceChangeListener { _, newValue ->
            AutomationAuth.setEnabled(context, newValue as Boolean)
            true
        }

        val requireToken = requirePreference<SwitchPreferenceCompat>(R.string.pref_sk_automation_require_token_key)
        val tokenRow = requirePreference<SecondaryActionPreference>(R.string.pref_sk_automation_token_key)
        requireToken.isChecked = AutomationAuth.requireToken(context)
        setRowHidden(tokenRow, !requireToken.isChecked)
        requireToken.setOnPreferenceChangeListener { _, newValue ->
            val on = newValue as Boolean
            AutomationAuth.setRequireToken(context, on)
            setRowHidden(tokenRow, !on)
            true
        }

        fun showToken() {
            // a colour span, because styleSettingsList repaints plain summary
            // text with the configured summary colour on every draw
            tokenRow.summary =
                SpannableString(AutomationAuth.abbreviate(AutomationAuth.token(context))).apply {
                    setSpan(ForegroundColorSpan(SkRoles[SkRole.TEXT]), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
        }
        showToken()

        tokenRow.setOnPreferenceClickListener {
            context.copyToClipboard(TruncatedString.from(AutomationAuth.token(context)), R.string.sk_automation_token_copied)
            true
        }
        tokenRow.onActionClick = {
            AutomationAuth.regenerateToken(context)
            showToken()
            showSnackbar(R.string.sk_automation_token_regenerated)
        }
    }

    // The Export / Import panel

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun eximText(
        text: CharSequence,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
    ): TextView =
        TextView(requireContext()).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun eximCheckbox(
        label: String,
        bold: Boolean = false,
        checked: Boolean = true,
    ): CheckBox =
        CheckBox(requireContext()).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            // a selection mark, in the mark roles
            buttonTintList =
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(SkRoles[SkRole.DIALOG_MARK], SkRoles[SkRole.MARK_OFF]),
                )
            setTextColor(eximInk)
            setPadding(dp(8), dp(7), 0, dp(7))
            isChecked = checked
        }

    private fun eximDivider(topGap: Int = 0): View =
        View(requireContext()).apply {
            layoutParams =
                LinearLayout
                    .LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                    .apply { topMargin = dp(topGap) }
            setBackgroundColor(SkRoles[SkRole.MENU_DIVIDER])
        }

    private fun eximBorderBox(cornerDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(eximGround)
            cornerRadius = dp(cornerDp).toFloat()
            setStroke(Pills.dp(requireContext(), Pills.REGULAR_DP).coerceAtLeast(1), eximFrame)
        }

    /**
     * A pill of the panel: outlined, never filled; [main] is the one action the box is for
     * (3 dp and bold), every other is 1.25 dp.
     */
    private fun eximPillButton(
        label: String,
        main: Boolean = false,
        onClick: () -> Unit,
    ): Button =
        Button(requireContext()).apply {
            text = label
            Pills.style(this, main = main, color = SkRoles[SkRole.DIALOG_BUTTON_FRAME])
            setTextColor(SkWidgets.stateful(SkRoles[SkRole.DIALOG_BUTTON_TEXT]))
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setOnClickListener { onClick() }
        }

    @SuppressLint("CheckResult")
    private fun showEximportDialog() {
        val context = requireContext()

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(16), dp(20), dp(20))
                background = eximBorderBox(16)
            }

        root.addView(
            eximText(getString(R.string.sk_eim_title), 18f, eximInk, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, dp(6))
            },
        )
        root.addView(
            eximText(getString(R.string.sk_eim_desc), 13f, eximDim).apply {
                setPadding(0, 0, 0, dp(10))
            },
        )

        // the persisted export directory — a bordered, clearly-tappable box
        val dirBox =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = eximBorderBox(10)
                setOnClickListener { eximDirPicker.launch(ShiroikumaExport.dirUri(context)) }
            }
        dirBox.addView(eximText(getString(R.string.sk_eim_dir), 12f, eximInk))
        eximDirValue = eximText("", 15f, eximDim, bold = true)
        dirBox.addView(eximDirValue)
        root.addView(
            dirBox,
            LinearLayout
                .LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                },
        )

        eximStatus = eximText("", 14f, eximDim).apply { setPadding(dp(2), 0, 0, dp(8)) }
        root.addView(eximStatus)

        root.addView(eximDivider())

        // every box starts on the answer we give automation callers in
        // LIST_CATEGORIES, so both pickers open on the same selection
        val selectAll =
            eximCheckbox(
                getString(R.string.sk_eim_select_all),
                bold = true,
                checked = ShiroikumaExport.Cat.entries.all { it.defaultOn },
            )
        root.addView(selectAll)
        eximChecks.clear()
        for (cat in ShiroikumaExport.Cat.entries) {
            val checkBox = eximCheckbox(getString(cat.labelRes), checked = cat.defaultOn)
            eximChecks[cat] = checkBox
            root.addView(checkBox)
            if (cat == ShiroikumaExport.Cat.COLLECTION) {
                // media is decided separately: the include-media toggle and the
                // live count/size tally sit indented under the Collection line
                eximIncludeMedia =
                    eximCheckbox(
                        getString(R.string.sk_eim_include_media),
                        checked = ShiroikumaExport.MEDIA_DEFAULT_ON,
                    ).apply {
                        setPadding(dp(8), dp(2), 0, dp(2))
                    }
                root.addView(
                    eximIncludeMedia,
                    LinearLayout
                        .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { marginStart = dp(32) },
                )
                eximMediaLine = eximText("…", 13f, eximDim).apply { setPadding(dp(48), 0, 0, dp(4)) }
                root.addView(eximMediaLine)
                checkBox.setOnCheckedChangeListener { _, checked ->
                    eximIncludeMedia?.isEnabled = checked
                    eximIncludeMedia?.alpha = if (checked) 1f else 0.4f
                }
            }
        }
        selectAll.setOnCheckedChangeListener { _, isChecked ->
            eximChecks.values.forEach { it.isChecked = isChecked }
        }

        root.addView(eximDivider(topGap = 8))

        // ArcaneChat-style dialog button row: round pills, Cancel alone on the
        // left, the Import / Export actions grouped on the right
        val buttons =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(14), 0, 0)
            }
        buttons.addView(eximPillButton(getString(CommonR.string.dialog_cancel)) { eximDialog?.dismiss() })
        buttons.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        eximImportButton =
            eximPillButton(getString(R.string.sk_eim_import_label)) { onEximImportClicked() }.also {
                buttons.addView(
                    it,
                    LinearLayout
                        .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { marginEnd = dp(8) },
                )
            }
        eximExportButton =
            eximPillButton(getString(R.string.sk_eim_export_label), main = true) { onEximExportClicked() }.also {
                buttons.addView(it)
            }
        root.addView(buttons)

        val scroll =
            NestedScrollView(context).apply {
                addView(
                    root,
                    ViewGroup
                        .MarginLayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) },
                )
            }

        eximDialog =
            MaterialAlertDialogBuilder(context)
                .setView(scroll)
                .setOnDismissListener {
                    eximDialog = null
                    eximDirValue = null
                    eximStatus = null
                    eximExportButton = null
                    eximImportButton = null
                    eximMediaLine = null
                    eximIncludeMedia = null
                    eximChecks.clear()
                }.create()
                .apply {
                    ShiroikumaDialogs.keepOwnChrome(this)
                    show()
                    window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                }

        refreshEximStatus()
        // the media tally starts (or resumes rendering) the moment the panel
        // opens, so the count/size can inform the media decision up front
        ensureMediaTally()
        startMediaLineUpdater()
    }

    private fun selectedCats(): Set<ShiroikumaExport.Cat> = eximChecks.filterValues { it.isChecked }.keys

    /**
     * Refreshes the "latest export" answer everywhere it shows: the directory
     * box and status line of the open panel, and the summary of the
     * Export / Import row on the page itself.
     */
    private fun refreshEximStatus() {
        val context = requireContext()
        lifecycleScope.launch {
            val (dirSet, dirName, statusAndWarn) =
                withContext(Dispatchers.IO) {
                    val dir = ShiroikumaExport.exportDir(context)
                    val name = dir?.name ?: ShiroikumaExport.dirUri(context)?.lastPathSegment
                    val textAndWarn =
                        when {
                            dir == null -> context.getString(R.string.sk_eim_warn_nodir) to true
                            else -> {
                                val newest = ShiroikumaExport.latestExport(context)
                                if (newest == null) {
                                    context.getString(R.string.sk_eim_warn_none) to true
                                } else {
                                    context.getString(
                                        R.string.sk_eim_last,
                                        ShiroikumaExport.formatTimestamp(newest.lastModified()),
                                    ) to false
                                }
                            }
                        }
                    Triple(dir != null, name, textAndWarn)
                }
            val (statusText, warn) = statusAndWarn
            eximDirValue?.text = dirName ?: getString(R.string.sk_eim_dir_unset)
            eximDirValue?.setTextColor(if (dirName == null) eximWarn else eximDim)
            showEximStatusText(statusText, warn)
            // The page row carries the same answer, queried on page open: red
            // while no export directory is set, yellow once there is one. A
            // colour span, because styleSettingsList repaints plain summary
            // text with the configured summary colour on every draw.
            val rowColor = if (dirSet) SkRoles[SkRole.SETTINGS_SUMMARY] else eximWarn
            findPreference<Preference>(getString(R.string.pref_sk_eximport_key))?.summary =
                SpannableString(statusText).apply {
                    setSpan(ForegroundColorSpan(rowColor), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
        }
    }

    private fun showEximStatusText(
        text: String,
        warn: Boolean,
    ) {
        eximStatus?.text = text
        eximStatus?.setTextColor(if (warn) eximWarn else eximDim)
    }

    private fun setEximBusy(busy: Boolean) {
        for (button in listOfNotNull(eximExportButton, eximImportButton)) {
            button.isEnabled = !busy
            button.alpha = if (busy) 0.4f else 1f
        }
    }

    private fun onEximExportClicked() {
        val cats = selectedCats()
        if (cats.isEmpty()) {
            showEximStatusText(getString(R.string.sk_eim_none_selected), warn = true)
            return
        }
        val context = requireContext()
        val name = ShiroikumaExport.exportFileName()
        val dir = ShiroikumaExport.exportDir(context)
        if (dir == null) {
            // no directory configured — fall back to a save-as picker
            pendingExportCats = cats
            pendingExportName = name
            eximSaveAsPicker.launch(name)
            return
        }
        launchEximExport(cats, name) {
            val file =
                dir.createFile("application/zip", name)
                    ?: throw IOException("could not create $name in the export directory")
            eximPartialDeleter = { file.delete() }
            context.contentResolver.openOutputStream(file.uri)
                ?: throw IOException("could not open $name for writing")
        }
    }

    private fun launchEximExport(
        cats: Set<ShiroikumaExport.Cat>,
        displayName: String,
        openOutput: () -> OutputStream,
    ) {
        val context = requireContext()
        setEximBusy(true)
        eximCancelRequested = false
        eximPartialDeleter = null
        showEximStatusText(getString(R.string.sk_eim_exporting), warn = false)
        // the meter dialog opens BEFORE any work: the collection/media export
        // takes minutes, and a dead blank screen reads as a freeze
        showEximProgressDialog()
        val includeMedia = eximIncludeMedia?.isChecked ?: true
        lifecycleScope.launch {
            try {
                ShiroikumaExport.export(
                    context,
                    cats,
                    ::onEximProgress,
                    { eximCancelRequested },
                    includeMedia = includeMedia,
                    mediaTally = eximMediaTally,
                    openOutput = openOutput,
                )
                eximPartialDeleter = null
                refreshEximStatus()
                dismissEximProgress()
                showEximInfoDialog(
                    getString(R.string.sk_eim_export_done_title),
                    getString(R.string.sk_eim_export_done_body, cats.size, displayName),
                    getString(CommonR.string.dialog_ok) to { dialog -> closeEximChain(dialog) },
                )
            } catch (e: Exception) {
                dismissEximProgress()
                deletePartialExport()
                if (eximCancelRequested ||
                    e is ShiroikumaExport.ExportCancelledException ||
                    e is BackendInterruptedException
                ) {
                    Timber.i("settings export cancelled")
                    showEximStatusText(getString(R.string.sk_eim_cancelled), warn = true)
                    refreshEximStatus()
                } else {
                    Timber.w(e, "settings export failed")
                    showEximStatusText(
                        getString(R.string.sk_eim_export_failed, e.message ?: e.javaClass.simpleName),
                        warn = true,
                    )
                }
            } finally {
                dismissEximProgress()
                setEximBusy(false)
            }
        }
    }

    /** Removes a partial export file left behind by a failed/cancelled export */
    private fun deletePartialExport() {
        val deleter = eximPartialDeleter
        eximPartialDeleter = null
        if (deleter == null) return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { deleter() }
                .onFailure { Timber.w(it, "could not delete the partial export") }
        }
    }

    /**
     * The live export meter — a black, yellow-bordered box with a single
     * progress line fed by the backend's media counts and the zip byte meter.
     */
    private fun showEximProgressDialog() {
        val context = requireContext()
        val box =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(20), dp(22), dp(20))
                background = eximBorderBox(16)
            }
        box.addView(eximText(getString(R.string.sk_eim_exporting), 19f, eximInk, bold = true))
        eximProgressText =
            eximText("…", 15f, eximInk).apply { setPadding(0, dp(12), 0, 0) }
        box.addView(eximProgressText)
        val buttons =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(16), 0, 0)
            }
        buttons.addView(
            eximPillButton(getString(R.string.sk_eim_cancel_export)) {
                eximCancelRequested = true
                eximProgressText?.text = getString(R.string.sk_eim_cancelling)
            }.apply { setPadding(dp(18), dp(8), dp(18), dp(8)) },
        )
        box.addView(buttons)
        eximProgressDialog =
            MaterialAlertDialogBuilder(context)
                .setView(NestedScrollView(context).apply { addView(box) })
                .setCancelable(false)
                .create()
                .apply {
                    ShiroikumaDialogs.keepOwnChrome(this)
                    show()
                    window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                }
    }

    private fun dismissEximProgress() {
        eximProgressDialog?.dismiss()
        eximProgressDialog = null
        eximProgressText = null
    }

    /** May be called from any thread (backend poller is main, zip meter is IO) */
    private fun onEximProgress(progress: ShiroikumaExport.Progress) {
        // once cancelled, "Cancelling…" must not be overwritten by late meter lines
        if (eximCancelRequested) return
        eximProgressText?.post { eximProgressText?.text = progress.text }
    }

    private fun onEximImportClicked() {
        val cats = selectedCats()
        if (cats.isEmpty()) {
            showEximStatusText(getString(R.string.sk_eim_none_selected), warn = true)
            return
        }
        pendingImportCats = cats
        eximImportPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
    }

    private fun runEximImport(
        uri: Uri,
        cats: Set<ShiroikumaExport.Cat>,
    ) {
        val context = requireContext()
        setEximBusy(true)
        showEximStatusText(getString(R.string.sk_eim_importing), warn = false)
        lifecycleScope.launch {
            try {
                val summary =
                    ShiroikumaExport.import(context, cats) {
                        context.contentResolver.openInputStream(uri)
                            ?: throw IOException("could not open the chosen file for reading")
                    }
                showEximInfoDialog(
                    getString(R.string.sk_eim_import_done_title),
                    getString(R.string.sk_eim_import_done_body, summary),
                    getString(R.string.sk_eim_restart_later) to { dialog -> closeEximChain(dialog) },
                    getString(R.string.sk_restart_now) to { dialog ->
                        dialog.dismiss()
                        eximDialog?.dismiss()
                        restartApp()
                    },
                )
            } catch (e: Exception) {
                Timber.w(e, "settings import failed")
                showEximStatusText(
                    getString(R.string.sk_eim_import_failed, e.message ?: e.javaClass.simpleName),
                    warn = true,
                )
            } finally {
                setEximBusy(false)
            }
        }
    }

    /**
     * A black, yellow-bordered info dialog with pill action buttons — the
     * window itself is transparent so the hand-drawn bordered box is the only
     * visible surface.
     */
    private fun showEximInfoDialog(
        title: String,
        body: String,
        vararg actions: Pair<String, (AlertDialog) -> Unit>,
    ) {
        val context = requireContext()
        val box =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(20), dp(22), dp(16))
                background = eximBorderBox(16)
            }
        box.addView(eximText(title, 19f, eximInk, bold = true))
        box.addView(eximText(body, 14f, eximInk).apply { setPadding(0, dp(10), 0, 0) })

        val dialog =
            MaterialAlertDialogBuilder(context)
                .setView(NestedScrollView(context).apply { addView(box) })
                .setCancelable(false)
                .create()

        val buttons =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(16), 0, 0)
            }
        for ((index, action) in actions.withIndex()) {
            val (label, onClick) = action
            buttons.addView(
                eximPillButton(label, main = index == actions.size - 1) { onClick(dialog) }.apply {
                    setPadding(dp(18), dp(8), dp(18), dp(8))
                },
                LinearLayout
                    .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { if (index < actions.size - 1) marginEnd = dp(10) },
            )
        }
        box.addView(buttons)

        ShiroikumaDialogs.keepOwnChrome(dialog)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    /**
     * Fork spec: acknowledging a successful export/import closes the whole
     * chain — the info dialog, the Export / Import panel beneath it, and the
     * UI settings page itself (back to Settings when the page was opened from
     * there, back to the deck picker when opened directly).
     */
    private fun closeEximChain(infoDialog: AlertDialog) {
        infoDialog.dismiss()
        eximDialog?.dismiss()
        requireActivity().onBackPressedDispatcher.onBackPressed()
    }

    // Fonts and colours

    private fun setupFontGroup(fontGroup: FontGroup) {
        val role = fontGroup.role
        refreshFontSummary(role)
        refreshFontPreview(role)
        requirePreference<Preference>(fontGroup.fontKey).setOnPreferenceClickListener {
            pendingFontRole = role
            fontPicker.launch(arrayOf("*/*"))
            true
        }
        requirePreference<Preference>(fontGroup.resetKey).setOnPreferenceClickListener {
            ShiroikumaUi.resetFont(requireContext(), role)
            refreshFontSummary(role)
            refreshFontPreview(role)
            true
        }
        requirePreference<Preference>(fontGroup.sizeKey).setOnPreferenceChangeListener { _, newValue ->
            refreshFontPreview(role, sizeSp = newValue as Int)
            true
        }
        requirePreference<Preference>(fontGroup.weightKey).setOnPreferenceChangeListener { _, newValue ->
            refreshFontPreview(role, weight = newValue as Int)
            true
        }
    }

    private fun refreshFontSummary(role: String) {
        requirePreference<Preference>(group(role).fontKey).summary =
            ShiroikumaUi.fontName(requireContext(), role)
                ?: getString(R.string.sk_menu_font_summary_default)
    }

    private fun refreshFontPreview(
        role: String,
        sizeSp: Int = ShiroikumaUi.fontSizeSp(requireContext(), role),
        weight: Int = ShiroikumaUi.fontWeight(requireContext(), role),
    ) {
        val preview = requirePreference<Preference>(group(role).previewKey)
        // Preference.setTitle ignores a title whose characters are unchanged
        // (TextUtils.equals compares text only, not spans), so when just the
        // size/typeface/colour spans change the row would never re-render.
        // Clearing the title first forces the rebind.
        preview.title = null
        preview.title = ShiroikumaUi.buildFontPreview(requireContext(), role, sizeSp, weight)
    }

    /** Colour picker: four RGBA sliders with a live preview swatch */
    @SuppressLint("CheckResult", "SetTextI18n")
    private fun showColorDialog(role: SkRole) {
        SkColorPickerDialog(requireActivity(), SkRoles[role], getString(role.labelRes), hasOpacity = true) { color ->
            // null is "Default": it resets this one role
            SkRoles.set(role, color)
            // every screen is rebuilt: upstream's layouts read the colours through the theme
            requireActivity().recreate()
        }
    }

    companion object {
        // The Export / Import panel draws itself; its colours are the dialog roles.
        private val eximGround get() = SkRoles[SkRole.DIALOG_GROUND]
        private val eximFrame get() = SkRoles[SkRole.DIALOG_FRAME]
        private val eximInk get() = SkRoles[SkRole.DIALOG_TEXT]
        private val eximDim get() = SkRoles[SkRole.NOTE]
        private val eximWarn get() = SkRoles[SkRole.ERROR]
    }
}
