// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.shiroikuma.chrome

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.icu.util.ULocale
import android.os.Build
import android.os.LocaleList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.R
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.utils.LanguageUtil
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.util.Locale
import com.ichi2.anki.common.android.R as CommonR

/**
 * Fork: the app's language — the first section of the 白い熊 暗記 UI page.
 *
 *  - [LISTED] is the short list, written once: Japanese and English, then only the languages
 *    upstream translates to four fifths or more, one row per language. Upstream's own picker
 *    in General settings is filtered through it ([offered]).
 *  - There is one stored value, upstream's own `language` preference; both pickers set it the
 *    way upstream does (backend language, per-app locale).
 *  - The stored language is asserted again at every start: EMUI does not keep the system's
 *    per-app locale across a sideload update.
 */
object SkLanguage {
    private const val PREF = "language"

    /** Always on top of the picker, outside the box that scrolls, in this order */
    private val PINNED = listOf("ja", "en")

    /**
     * The languages offered, as upstream's own tags. Measured on 2026-11-29 against the 1157
     * upstream strings a translation changes (those Japanese leaves as they are, names and
     * format strings, do not count): each of these has four fifths or more. Spanish is Spain's.
     * Not listed, below four fifths: Vietnamese 79 %, Chinese (traditional) 77 %, Portuguese
     * of Portugal 74 % — and Brazilian Portuguese, which is a regional variant.
     */
    val LISTED =
        listOf(
            "ja",
            "en",
            "ar",
            "be",
            "cs",
            "de",
            "eo",
            "es-ES",
            "fa",
            "fi",
            "fr",
            "gl",
            "heb",
            "it",
            "ko",
            "nl",
            "pl",
            "ru",
            "sc",
            "sv-SE",
            "tr",
            "ug",
            "uk",
            "uz",
            "zh-CN",
        )

    /** Country → bundled flag; by resource id, so the resource shrinker keeps them */
    private val FLAGS =
        mapOf(
            "JP" to R.drawable.sk_flag_jp,
            "US" to R.drawable.sk_flag_us,
            "EG" to R.drawable.sk_flag_eg,
            "BY" to R.drawable.sk_flag_by,
            "CZ" to R.drawable.sk_flag_cz,
            "DE" to R.drawable.sk_flag_de,
            "ES" to R.drawable.sk_flag_es,
            "IR" to R.drawable.sk_flag_ir,
            "FI" to R.drawable.sk_flag_fi,
            "FR" to R.drawable.sk_flag_fr,
            "IL" to R.drawable.sk_flag_il,
            "IT" to R.drawable.sk_flag_it,
            "KR" to R.drawable.sk_flag_kr,
            "NL" to R.drawable.sk_flag_nl,
            "PL" to R.drawable.sk_flag_pl,
            "RU" to R.drawable.sk_flag_ru,
            "SE" to R.drawable.sk_flag_se,
            "TR" to R.drawable.sk_flag_tr,
            "CN" to R.drawable.sk_flag_cn,
            "UA" to R.drawable.sk_flag_ua,
            "UZ" to R.drawable.sk_flag_uz,
        )

    /** Upstream's tags that are not BCP-47 */
    private val ALIASES = mapOf("heb" to "he", "ind" to "id", "tgl" to "tl")

    class Entry(
        val tag: String,
    ) {
        val locale: Locale = Locale.forLanguageTag(ALIASES[tag] ?: tag)

        // A language declared without a country shows the flag, the country and the tag of its
        // likely country; what is stored and applied stays the declared tag.
        val country: String =
            locale.country
                .ifEmpty { runCatching { ULocale.addLikelySubtags(ULocale.forLocale(locale)).country }.getOrDefault("") }
                .takeIf { it.length == 2 }
                .orEmpty()

        val name: String
            get() {
                val language = locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
                return if (tag == "zh-CN") "$language (简体)" else language
            }

        val countryName: String
            get() =
                if (country.isEmpty()) {
                    ""
                } else {
                    Locale
                        .Builder()
                        .setRegion(country)
                        .build()
                        .getDisplayCountry(locale)
                }

        val shownTag: String get() = if (country.isEmpty()) locale.language else "${locale.language}-$country"

        val flag: Int get() = FLAGS[country] ?: R.drawable.sk_flag_globe
    }

    /** The tag in force, empty for the system's language */
    fun tag(context: Context): String =
        runCatching { context.sharedPrefs().getString(PREF, LanguageUtil.SYSTEM_LANGUAGE_TAG) }.getOrNull().orEmpty()

    /** The name of the language in force, for the row on the UI page */
    fun currentName(context: Context): String {
        val tag = tag(context)
        return if (tag.isEmpty()) context.getString(R.string.sk_language_system) else Entry(tag).name
    }

    /**
     * What upstream's picker offers: its own map cut down to [LISTED], plus a language chosen
     * earlier that is no longer listed, which stays in force until another is picked.
     */
    fun offered(
        context: Context,
        all: Map<String, String>,
    ): Map<String, String> {
        val current = tag(context)
        return all.filterValues { it in LISTED || it == current }
    }

    /** Sets the language as upstream's picker does, and stores it */
    fun set(
        context: Context,
        tag: String,
    ) {
        context.sharedPrefs().edit { putString(PREF, tag) }
        LanguageUtil.setDefaultBackendLanguages(tag)
        runBlocking { CollectionManager.discardBackend() }
        applyToApplication(context.applicationContext)
        AppCompatDelegate.setApplicationLocales(
            if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }

    /** At application start: put the stored language back in force where the system lost it */
    fun reassert(application: Application) {
        runCatching {
            val stored = tag(application)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val system = LocaleManagerCompat.getApplicationLocales(application).toLanguageTags()
                if (system.isEmpty() && stored.isNotEmpty()) {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(stored))
                }
                return
            }
            applyToApplication(application)
            application.registerComponentCallbacks(
                object : ComponentCallbacks {
                    override fun onConfigurationChanged(newConfig: Configuration) = applyToApplication(application)

                    @Deprecated("Deprecated in Java")
                    override fun onLowMemory() = Unit
                },
            )
        }.onFailure { Timber.w(it, "could not re-assert the app language") }
    }

    // Below Android 13 AppCompat wraps activities only, so the application's own resources —
    // read by notifications, services and toasts — are given the language here.
    @Suppress("DEPRECATION")
    private fun applyToApplication(application: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        val tag = tag(application)
        val resources = application.resources
        val wanted =
            if (tag.isEmpty()) {
                Resources.getSystem().configuration.locales
            } else {
                LocaleList(Locale.forLanguageTag(ALIASES[tag] ?: tag))
            }
        if (resources.configuration.locales == wanted) return
        val configuration = Configuration(resources.configuration)
        configuration.setLocales(wanted)
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }

    /**
     * The picker: 日本語 and English as two pills that never scroll, under them one framed box
     * that scrolls by itself — "System default" first, then the other languages by their own
     * name — and a Cancel pill below. Choosing applies at once.
     */
    fun showPicker(activity: Activity) {
        fun dp(value: Float) = Pills.dp(activity, value)
        val current = tag(activity)
        // A language chosen earlier that is no longer listed stays in force and is shown.
        val others =
            (LISTED - PINNED.toSet() + listOfNotNull(current.takeIf { it.isNotEmpty() && it !in LISTED }))
                .map { Entry(it) }
                .sortedWith(compareBy({ it.name.lowercase(it.locale) }, { it.tag }))

        var dialog: AlertDialog? = null

        fun choose(tag: String) {
            dialog?.dismiss()
            if (tag != current) set(activity, tag)
        }

        val content =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16f), dp(8f), dp(16f), 0)
            }
        // every colour here is set from its role; the dialog pass must not repaint it
        ShiroikumaDialogs.keep(content)
        for (pinned in PINNED) {
            content.addView(
                row(activity, Entry(pinned), pinned == current, pill = true) { choose(pinned) },
                LinearLayout
                    .LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6f) },
            )
        }

        val rows =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            }
        var currentRow: View? = null
        // "System default" has no flag, no country and no tag: the app follows the phone.
        val entries: List<Entry?> = listOf<Entry?>(null) + others
        entries.forEachIndexed { index, entry ->
            val rowTag = entry?.tag.orEmpty()
            val isCurrent = rowTag == current
            val previousIsCurrent = index > 0 && entries[index - 1]?.tag.orEmpty() == current
            // a hairline between two rows, but none touching the current one's pill
            if (index > 0 && !isCurrent && !previousIsCurrent) {
                rows.addView(
                    View(activity).apply { setBackgroundColor(SkRoles[SkRole.MENU_DIVIDER]) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = dp(10f)
                        marginEnd = dp(10f)
                    },
                )
            }
            val view = row(activity, entry, isCurrent, pill = isCurrent) { choose(rowTag) }
            if (isCurrent) currentRow = view
            rows.addView(view)
        }
        val scroll =
            ScrollView(activity).apply {
                addView(rows)
                isVerticalScrollBarEnabled = false
            }
        content.addView(
            LinearLayout(activity).apply {
                background =
                    GradientDrawable().apply {
                        cornerRadius = dp(14f).toFloat()
                        setStroke(maxOf(1, dp(Pills.REGULAR_DP)), SkRoles[SkRole.DIALOG_FRAME])
                    }
                addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4f) },
        )

        dialog =
            MaterialAlertDialogBuilder(activity)
                .setCustomTitle(title(activity))
                .setView(content)
                .setNegativeButton(CommonR.string.dialog_cancel, null)
                .show()
        // open with the current row in view
        currentRow?.let { view -> scroll.post { scroll.scrollTo(0, maxOf(0, view.top - dp(48f))) } }
    }

    /** The title: the globe in the colour of the section, then the words */
    private fun title(context: Context): TextView =
        TextView(context).apply {
            setText(R.string.sk_section_language)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(SkRoles[SkRole.DIALOG_TITLE])
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Pills.dp(context, 22f), Pills.dp(context, 20f), Pills.dp(context, 22f), Pills.dp(context, 6f))
            val size = (textSize * 1.25f).toInt()
            val globe = SkIcons.drawable(context, SkIcons.Icon.GLOBE, SkSections.color(SkSection.LANGUAGE), 24f)
            globe.setBounds(0, 0, size, size)
            compoundDrawablePadding = Pills.dp(context, 10f)
            setCompoundDrawablesRelative(globe, null, null, null)
            ShiroikumaDialogs.keep(this)
        }

    // One language: selection mark, flag, its name in its own language over its country in
    // dim gold, and its tag at the right. A null entry is "System default", with the globe.
    private fun row(
        context: Context,
        entry: Entry?,
        isCurrent: Boolean,
        pill: Boolean,
        onClick: () -> Unit,
    ): View {
        fun dp(value: Float) = Pills.dp(context, value)
        val note = SkRoles[SkRole.NOTE]
        val row =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(7f), dp(16f), dp(7f))
                if (pill) {
                    background = Pills.background(context, SkRoles[SkRole.PILL_FRAME], main = isCurrent)
                } else {
                    val selectable = TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)
                    setBackgroundResource(selectable.resourceId)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        row.addView(View(context).apply { background = mark(context, isCurrent) }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
        row.addView(
            ImageView(context).apply { setImageResource(entry?.flag ?: R.drawable.sk_flag_globe) },
            LinearLayout.LayoutParams(dp(27f), dp(25.5f)).apply {
                marginStart = dp(12f)
                marginEnd = dp(12f)
            },
        )
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.addView(
            TextView(context).apply {
                text = entry?.name ?: context.getString(R.string.sk_language_system)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(SkRoles[SkRole.DIALOG_TEXT])
                if (isCurrent) setTypeface(typeface, Typeface.BOLD)
            },
        )
        entry?.countryName?.takeIf { it.isNotEmpty() }?.let { country ->
            names.addView(
                TextView(context).apply {
                    text = country
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(note)
                },
            )
        }
        row.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (entry != null) {
            row.addView(
                TextView(context).apply {
                    text = entry.shownTag
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.MONOSPACE
                    setTextColor(note)
                    // the tag column is at the right also for a right-to-left language
                    textDirection = View.TEXT_DIRECTION_LTR
                },
            )
        }
        return row
    }

    // A radio ring: the mark-on colour with a dot on the current row, the dim one elsewhere.
    private fun mark(
        context: Context,
        on: Boolean,
    ): LayerDrawable {
        val color = SkRoles[if (on) SkRole.MARK_ON else SkRole.MARK_OFF]
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(Pills.dp(context, 2f), color)
            }
        val dot =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) color else 0)
            }
        return LayerDrawable(arrayOf(ring, dot)).apply {
            val inset = Pills.dp(context, 5f)
            setLayerInset(1, inset, inset, inset, inset)
        }
    }
}
