// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork (share), ported from 白い熊 書類管理 (skui/SkShareDialog.kt); keep the two alike.
 *
 * Our own share dialog in the place of the system's sheet (black-yellow-theme skill, "Share
 * dialog"): every app that takes the file is an outlined pill with its icon, in two columns where
 * the screen is wide. A pill held and moved keeps its new place (SkShare.order); held and let go it
 * opens its menu: edit, move, hide, reset the order, and remove for a direct target.
 *
 * "Add…", always the last pill and not to be dragged, adds a direct target — one destination inside
 * another app (SkShareDestination) — and brings back the hidden apps. "Edit…" (SkShareEditor)
 * changes the name, icon and colours of a pill; SkSharePill draws it with its edits. A protected
 * destination opens the editor before anything of it is kept.
 *
 * The list runs down to the frame and Cancel floats over it (SkScrollPane). The screen it stands on
 * is SkShareActivity.
 */

package com.ichi2.anki.shiroikuma.share

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.R
import com.ichi2.anki.common.utils.android.showThemedToast
import com.ichi2.anki.shiroikuma.ShiroikumaDialogs
import com.ichi2.anki.shiroikuma.chrome.SkIcons
import com.ichi2.anki.shiroikuma.chrome.SkIcons.Does
import com.ichi2.anki.shiroikuma.chrome.SkIcons.Icon
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRoles
import com.ichi2.anki.shiroikuma.chrome.skDialogTitle
import com.ichi2.anki.shiroikuma.file.applySkPill
import com.ichi2.anki.shiroikuma.file.skPillBackground
import timber.log.Timber

class SkShareDialog(
    private val activity: ComponentActivity,
    private val baseIntent: Intent,
    /** Shows a new dialog, after something was changed. */
    private val onReopen: () -> Unit,
    /** Gets the app the file went to. */
    private val onSent: (ComponentName) -> Unit,
    /** The dialog is gone, and no other takes its place. */
    private val onClosed: () -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private var dialog: AlertDialog? = null
    private var isReopening = false

    // The rows, in the order they are shown — dragging rewrites this list.
    private val entries = mutableListOf<Entry>()
    private val adapter = EntryAdapter()
    private val edits = SkShare.edits
    private var recyclerView: RecyclerView? = null

    private fun dp(value: Int): Int = Math.round(value * density)

    // Two columns of equal pills where the screen is wide, one column where it is not.
    private var columns = if (isWide(activity.resources.configuration)) 2 else 1

    /** The phone was folded or unfolded. */
    fun setWide(isWide: Boolean) {
        columns = if (isWide) 2 else 1
        (recyclerView?.layoutManager as? GridLayoutManager)?.spanCount = columns
    }

    private fun isInstalled(packageName: String): Boolean =
        try {
            activity.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: Exception) {
            false
        }

    init {
        entries += SkShare.sortByOrder(buildEntries()) { it.key }

        val list =
            RecyclerView(activity).apply {
                layoutManager = GridLayoutManager(activity, columns)
                adapter = this@SkShareDialog.adapter
            }
        ItemTouchHelper(DragCallback()).attachToRecyclerView(list)
        recyclerView = list
        val cancel =
            TextView(activity).apply {
                setText(android.R.string.cancel)
                textSize = 14f
                // The ground of the dialog behind it: the list runs on below.
                applySkPill(
                    fill =
                        ColorUtils.compositeColors(
                            SkRoles[SkRole.PILL_GROUND],
                            ColorUtils.setAlphaComponent(SkRoles[SkRole.DIALOG_GROUND], 255),
                        ),
                )
                setPadding(paddingLeft, 0, paddingRight, 0)
                gravity = Gravity.CENTER
                setOnClickListener { dialog?.dismiss() }
            }
        // "Add…" is not counted.
        val pane =
            SkScrollPane(activity, list, cancel) { lastVisible ->
                "${minOf(lastVisible + 1, entries.size)}/${entries.size}"
            }

        // The pills have colours of their own.
        ShiroikumaDialogs.keep(pane)
        dialog =
            MaterialAlertDialogBuilder(activity)
                .setCustomTitle(
                    skDialogTitle(
                        activity,
                        R.string.sk_share_title,
                        R.drawable.sk_ic_share,
                    ),
                ).setView(pane)
                .apply {
                    if (entries.isEmpty()) {
                        setMessage(R.string.sk_share_no_apps)
                    }
                }.setOnDismissListener { if (!isReopening) onClosed() }
                .show()
    }

    // --- Rows ---

    // One row of the dialog. [key] identifies it across dialogs and app starts,
    // so the manual order can be stored and re-applied.
    private class Entry(
        val key: String,
        val label: String,
        val icon: Drawable?,
        // The tint of a glyph icon; null for an app's own icon, which keeps its colours.
        val iconTint: Int? = null,
        // Whether the row opens a further dialog or chooser — it then shows the ›.
        val opens: Boolean = false,
        val onClick: () -> Unit,
        // Row-specific entries of the long-press menu, after the move actions.
        val extraActions: List<SkAction> = emptyList(),
        // Whether the row can be hidden from the dialog and shown again.
        val canHide: Boolean = false,
        // The pill as it is by itself, for one that can be edited, and what was changed on it.
        val pill: SkSharePill? = null,
        val edit: SkShare.Edit? = null,
    )

    // A row that can be edited, as it looks with its edits.
    private fun pillEntry(
        pill: SkSharePill,
        opens: Boolean = false,
        canHide: Boolean = false,
        extraActions: List<SkAction> = emptyList(),
        onClick: () -> Unit,
    ): Entry {
        val edit = edits[pill.key]
        return Entry(
            pill.key,
            pill.shownName(edit),
            pill.icon(activity, edit),
            null,
            opens,
            onClick,
            extraActions,
            canHide,
            pill,
            edit,
        )
    }

    private fun buildEntries(): List<Entry> {
        val packageManager = activity.packageManager
        val built = mutableListOf<Entry>()
        val hidden = SkShare.hidden

        // Direct targets. One whose app is gone stays, so that it can be removed.
        SkShare.links.forEach { link ->
            built +=
                pillEntry(
                    linkPill(link),
                    extraActions =
                        listOf(
                            SkAction(
                                activity.getString(R.string.sk_share_remove_link),
                                Icon.DELETE,
                                Does.DELETE,
                            ) {
                                SkShare.removeLink(link)
                                reopen()
                            },
                        ),
                ) { sendToLink(link) }
        }

        // Then the apps, by their own names. A stored order overrides this.
        val infos =
            packageManager
                .queryIntentActivities(baseIntent, 0)
                .filter { it.activityInfo.packageName != activity.packageName }
                .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        infos.forEach { resolveInfo ->
            val component =
                ComponentName(
                    resolveInfo.activityInfo.packageName,
                    resolveInfo.activityInfo.name,
                )
            built +=
                pillEntry(
                    SkSharePill(
                        component.flattenToString(),
                        resolveInfo.loadLabel(packageManager).toString(),
                        { resolveInfo.loadIcon(packageManager) },
                    ),
                    canHide = true,
                ) {
                    send(Intent(baseIntent).setComponent(component), component)
                }
        }
        return built.filterNot { it.canHide && it.key in hidden }
    }

    // Lazy: the dialog is shown from the constructor.
    private val addEntry by lazy {
        Entry(
            key = "",
            label = activity.getString(R.string.sk_share_add),
            icon = AppCompatResources.getDrawable(activity, R.drawable.sk_ic_add_circle),
            iconTint = SkRoles[SkRole.ICON_SHARE],
            opens = true,
            onClick = { showAddMenu() },
        )
    }

    private fun linkPill(link: SkShare.Link) = SkSharePill(link.key, link.name, { appIconOrNull(link.packageName) }, link)

    private fun appIconOrNull(packageName: String) =
        try {
            activity.packageManager.getApplicationIcon(packageName)
        } catch (e: Exception) {
            null
        }

    /** Takes the dialog down with its screen, which Android may bring back. */
    fun takeDown() {
        isReopening = true
        dialog?.dismiss()
    }

    /** Closes the dialog and shows it anew, as it is kept now. */
    fun reopen() {
        takeDown()
        onReopen()
    }

    // --- Manual order ---

    private fun moveEntry(
        from: Int,
        to: Int,
    ) {
        if (from !in entries.indices || to !in entries.indices || from == to) {
            return
        }
        entries.add(to, entries.removeAt(from))
        adapter.notifyItemMoved(from, to)
        recyclerView?.scrollToPosition(to)
        persistOrder()
    }

    private fun persistOrder() {
        SkShare.saveOrder(entries.map { it.key })
    }

    // A long-press released without dragging: the row's own menu.
    private fun showEntryMenu(entry: Entry) {
        val index = entries.indexOf(entry)
        if (index < 0) {
            return
        }
        val actions = mutableListOf<SkAction>()
        entry.pill?.let { pill ->
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_edit),
                    Icon.EDIT,
                    Does.MESSAGE,
                    opens = true,
                ) { SkShareEditor(activity, pill, false, false) { reopen() } }
        }
        if (index > 0) {
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_move_to_top),
                    Icon.UP,
                    Does.VIEW,
                ) { moveEntry(index, 0) }
        }
        if (index < entries.size - 1) {
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_move_to_bottom),
                    Icon.DOWN,
                    Does.VIEW,
                ) { moveEntry(index, entries.size - 1) }
        }
        if (entry.canHide) {
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_hide),
                    Icon.CLOSE,
                    Does.BLOCK,
                ) {
                    SkShare.setHidden(entry.key, true)
                    reopen()
                }
        }
        if (SkShare.order.isNotEmpty()) {
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_reset_order),
                    Icon.RESET,
                    Does.BLOCK,
                ) {
                    SkShare.clearOrder()
                    reopen()
                }
        }
        // The one that removes stands last.
        actions += entry.extraActions
        if (actions.isEmpty()) {
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(entry.label)
            .setNegativeButton(android.R.string.cancel, null)
            .showActions(actions)
    }

    // --- Direct targets and hidden apps ---

    // "Add…": the apps that offer destinations of their own, and the hidden rows.
    private fun showAddMenu() {
        val actions = mutableListOf<SkAction>()
        SkShareDestination.offeringApps(activity).forEach { (packageName, label) ->
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_link_in_format, label),
                    Icon.ADD,
                    Does.SHARE,
                    opens = true,
                ) { pickLink(packageName) }
        }
        val hiddenCount = SkShare.hidden.size
        if (hiddenCount > 0) {
            actions +=
                SkAction(
                    activity.getString(R.string.sk_share_hidden_format, hiddenCount),
                    Icon.EYE,
                    Does.VIEW,
                    opens = true,
                ) { showHiddenRows() }
        }
        if (actions.isEmpty()) {
            showThemedToast(activity, R.string.sk_share_nothing_to_add, false)
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sk_share_add_title)
            .setNegativeButton(android.R.string.cancel, null)
            .showActions(actions)
    }

    private fun showHiddenRows() {
        val actions =
            SkShare.hidden.map { key ->
                SkAction(hiddenLabel(key), Icon.EYE, Does.VIEW) {
                    SkShare.setHidden(key, false)
                    reopen()
                }
            }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sk_share_hidden_title)
            .setNegativeButton(android.R.string.cancel, null)
            .showActions(actions)
    }

    // An app that is no longer installed goes by its address.
    private fun hiddenLabel(key: String): String =
        edits[key]?.name ?: ComponentName.unflattenFromString(key)?.let {
            try {
                activity.packageManager.run { getActivityInfo(it, 0).loadLabel(this).toString() }
            } catch (_: PackageManager.NameNotFoundException) {
                it.packageName
            }
        } ?: key

    private fun pickLink(packageName: String) {
        var launcher: ActivityResultLauncher<SkShareDestination.Request>? = null
        launcher =
            activity.activityResultRegistry.register(
                "sk_share_link_${System.nanoTime()}",
                SkShareDestination.PickContract(),
            ) { picked ->
                launcher?.unregister()
                if (picked != null) {
                    val link = SkShare.Link.of(activity, packageName, picked)
                    when {
                        SkShare.links.any { it.key == link.key } ->
                            showThemedToast(activity, R.string.sk_share_link_exists, false)
                        // Nothing of a protected contact is kept before it was looked at.
                        picked.isProtected ->
                            SkShareEditor(activity, linkPill(link), true, true) { reopen() }
                        else -> {
                            SkShare.saveLink(null, link, null)
                            reopen()
                        }
                    }
                }
            }
        try {
            launcher.launch(SkShareDestination.Request(packageName, null))
        } catch (e: Exception) {
            // The app went away, or does not let us in.
            launcher.unregister()
            showThemedToast(activity, R.string.sk_share_app_missing, false)
        }
    }

    // The app's own transfer dialog over our screen, or else its
    // ordinary share, which finds the destination in the intent.
    private fun sendToLink(link: SkShare.Link) {
        if (!isInstalled(link.packageName)) {
            showThemedToast(activity, R.string.sk_share_app_missing, false)
            return
        }
        val uris = sharedUris()
        val intent = Intent(baseIntent)
        if (uris.isEmpty() ||
            !SkShareDestination.address(
                activity,
                intent,
                link.packageName,
                link.destination,
                uris,
            )
        ) {
            val share =
                activity.packageManager
                    .queryIntentActivities(
                        Intent(baseIntent).setPackage(link.packageName),
                        PackageManager.MATCH_DEFAULT_ONLY,
                    ).firstOrNull { it.activityInfo.exported }
                    ?.activityInfo
            if (share == null) {
                showThemedToast(activity, R.string.sk_share_link_not_taken, false)
                return
            }
            intent.component = ComponentName(share.packageName, share.name)
        }
        intent.component?.let { send(intent, it) }
    }

    // Started before the dialog goes, for our screen goes with it.
    private fun send(
        intent: Intent,
        component: ComponentName,
    ) {
        grantSharedUrisTo(component.packageName)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            // The app went away, or does not let us in.
            Timber.w(e, "the file could not be handed over")
            showThemedToast(activity, R.string.sk_share_app_missing, false)
            return
        }
        onSent(component)
        dialog?.dismiss()
    }

    // --- URI grants ---

    private fun sharedUris(): List<Uri> {
        val uris = mutableListOf<Uri>()
        baseIntent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { uris += it }
            }
        }
        if (uris.isEmpty()) {
            @Suppress("DEPRECATION")
            baseIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            @Suppress("DEPRECATION")
            baseIntent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
        }
        return uris
    }

    private fun grantSharedUrisTo(packageName: String) {
        sharedUris().forEach {
            try {
                activity.grantUriPermission(
                    packageName,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (e: Exception) {
                // Best effort; the intent's own grant still applies for synchronous reads.
            }
        }
    }

    // --- List ---

    private class EntryHolder(
        itemView: View,
        val iconView: ImageView,
        val labelView: TextView,
        val chevronView: ImageView,
    ) : RecyclerView.ViewHolder(itemView)

    // The pill of a row; thick while the row is being dragged.
    private fun pillBackground(
        entry: Entry?,
        thick: Boolean,
    ): Drawable =
        skPillBackground(
            density,
            entry?.pill?.frameColor(entry.edit) ?: SkRoles[SkRole.MENU_ROW_FRAME],
            thick,
        )

    private inner class EntryAdapter : RecyclerView.Adapter<EntryHolder>() {
        // The last one is "Add…".
        override fun getItemCount(): Int = entries.size + 1

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): EntryHolder {
            val ink = SkRoles[SkRole.MENU_LABEL]
            val iconView =
                ImageView(activity).apply {
                    layoutParams =
                        LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                            marginEnd = dp(10)
                        }
                }
            val labelView =
                TextView(activity).apply {
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                    textSize = 16f
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(ink)
                }
            val chevronView =
                ImageView(activity).apply {
                    setImageDrawable(
                        AppCompatResources.getDrawable(activity, R.drawable.sk_ic_chevron),
                    )
                    imageTintList = ColorStateList.valueOf(ink)
                }
            val row =
                LinearLayout(activity).apply {
                    layoutParams =
                        RecyclerView
                            .LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(7), dp(14), dp(7))
                    addView(iconView)
                    addView(labelView)
                    addView(chevronView)
                }
            return EntryHolder(row, iconView, labelView, chevronView)
        }

        override fun onBindViewHolder(
            holder: EntryHolder,
            position: Int,
        ) {
            val entry = entries.getOrNull(position) ?: addEntry
            holder.iconView.setImageDrawable(entry.icon)
            holder.iconView.imageTintList = entry.iconTint?.let { ColorStateList.valueOf(it) }
            holder.labelView.text = entry.label
            holder.labelView.setTextColor(
                entry.pill?.textColor(entry.edit) ?: SkRoles[SkRole.MENU_LABEL],
            )
            holder.itemView.background = pillBackground(entry, false)
            holder.chevronView.visibility = if (entry.opens) View.VISIBLE else View.GONE
            holder.itemView.setOnClickListener { entry.onClick() }
        }
    }

    // Long-press to drag a row into place; a long-press released without moving
    // opens the row menu instead (same as the drawer's favorites).
    private inner class DragCallback : ItemTouchHelper.Callback() {
        private var hasMoved = false
        private var draggedEntry: Entry? = null

        override fun isLongPressDragEnabled(): Boolean = true

        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int =
            if (viewHolder.bindingAdapterPosition !in entries.indices) {
                0
            } else {
                makeMovementFlags(
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN or
                        if (columns > 1) ItemTouchHelper.START or ItemTouchHelper.END else 0,
                    0,
                )
            }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val fromPosition = viewHolder.bindingAdapterPosition
            val toPosition = target.bindingAdapterPosition
            if (fromPosition !in entries.indices || toPosition !in entries.indices) {
                return false
            }
            entries.add(toPosition, entries.removeAt(fromPosition))
            adapter.notifyItemMoved(fromPosition, toPosition)
            hasMoved = true
            return true
        }

        override fun onSwiped(
            viewHolder: RecyclerView.ViewHolder,
            direction: Int,
        ) {}

        override fun onSelectedChanged(
            viewHolder: RecyclerView.ViewHolder?,
            actionState: Int,
        ) {
            super.onSelectedChanged(viewHolder, actionState)

            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                hasMoved = false
                draggedEntry = entries.getOrNull(viewHolder.bindingAdapterPosition)
                viewHolder.itemView.background = pillBackground(draggedEntry, true)
            }
        }

        override fun clearView(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ) {
            super.clearView(recyclerView, viewHolder)

            viewHolder.itemView.background = pillBackground(draggedEntry, false)
            val entry = draggedEntry ?: return
            draggedEntry = null
            if (hasMoved) {
                hasMoved = false
                persistOrder()
            } else {
                showEntryMenu(entry)
            }
        }
    }

    companion object {
        fun isWide(configuration: Configuration): Boolean = configuration.screenWidthDp >= 600
    }
}

/** One row of an action menu. */
private class SkAction(
    val label: CharSequence,
    val icon: Icon,
    val does: Does,
    val opens: Boolean = false,
    val run: () -> Unit,
)

/** Shows the dialog with the actions as full-width pills; a tap runs one and closes the dialog. */
private fun MaterialAlertDialogBuilder.showActions(actions: List<SkAction>) {
    val context = context
    val density = context.resources.displayMetrics.density

    fun dp(value: Int) = Math.round(value * density)
    val list =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
    ShiroikumaDialogs.keep(list)
    val dialog = setView(ScrollView(context).apply { addView(list) }).create()
    for (action in actions) {
        val deletes = action.does == Does.DELETE
        val row =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = skPillBackground(density, SkRoles[if (deletes) SkRole.DIALOG_DELETE else SkRole.MENU_ROW_FRAME])
                setOnClickListener {
                    dialog.dismiss()
                    action.run()
                }
            }
        row.addView(
            ImageView(context).apply { setImageDrawable(SkIcons.drawable(context, action.icon, action.does, 24f)) },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) },
        )
        row.addView(
            TextView(context).apply {
                text = action.label
                textSize = 16f
                setTextColor(SkRoles[if (deletes) SkRole.DIALOG_DELETE else SkRole.MENU_LABEL])
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (action.opens) {
            row.addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.sk_ic_chevron)
                    imageTintList = ColorStateList.valueOf(SkRoles[SkRole.MENU_LABEL])
                },
            )
        }
        list.addView(
            row,
            LinearLayout
                .LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) },
        )
    }
    dialog.show()
}
