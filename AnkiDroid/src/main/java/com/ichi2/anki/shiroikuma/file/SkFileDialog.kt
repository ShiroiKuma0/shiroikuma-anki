// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the one file dialog. Every app of 白い熊 shows this one, for every save, open and
 * choice of a directory (black-yellow-theme skill, "File dialog"). After 白い熊 書類管理
 * (filelist/SkSaveDialog.kt); the measures are 白い熊's, and none is made larger without asking.
 *
 * From the top: the head; the tools line; the search with its filters; the path; the storage bar;
 * the list in a box of its own; the name field when saving; the pills. The menus, the info of the
 * search and the panel of all tags are drawn over it, inside the panel.
 *
 * The screen it stands on is SkFileActivity. The search is in SkFileDialogSearch (the field) and
 * SkSearchSession (the names), the filters in SkFilterHead, the entries in SkFileDialogList.
 */

package com.ichi2.anki.shiroikuma.file

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ichi2.anki.R
import com.ichi2.anki.common.utils.android.showThemedToast
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRoles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

enum class SkFileMode { SAVE, OPEN, DIRECTORY }

/**
 * One operation. [what] is the line under the title: what is saved, or what the file or directory
 * is for. [mimeTypes] are the kinds that may be opened (none means any); [fileName] is the name a
 * save begins with.
 */
class SkFileRequest(
    val mode: SkFileMode,
    val use: SkFileUse,
    val what: String,
    val fileName: String,
    val mimeTypes: List<String>,
    val isMultiple: Boolean,
)

@SuppressLint("ViewConstructor")
class SkFileDialog(
    private val activity: Activity,
    private val request: SkFileRequest,
    private val scope: CoroutineScope,
    state: Bundle?,
    /** Gets what was chosen; nothing when the dialog was cancelled. */
    private val onAnswer: (List<File>) -> Unit,
) : FrameLayout(activity) {
    private val density = resources.displayMetrics.density
    private val mode = request.mode
    private val isSaving = mode == SkFileMode.SAVE
    private val isOpening = mode == SkFileMode.OPEN

    private val modeIconRes =
        when (mode) {
            SkFileMode.SAVE -> R.drawable.sk_ic_save
            SkFileMode.OPEN -> R.drawable.sk_ic_file
            SkFileMode.DIRECTORY -> R.drawable.sk_ic_directory
        }

    private val modeColor =
        SkRoles[
            when (mode) {
                SkFileMode.SAVE -> SkRole.FILE_SAVE
                SkFileMode.OPEN -> SkRole.FILE_OPEN
                SkFileMode.DIRECTORY -> SkRole.FILE_DIRECTORY
            },
        ]

    // ---- what is shown

    private var directory: File =
        state?.getString(STATE_DIRECTORY)?.let(::File)?.takeIf { it.isDirectory }
            ?: SkFilePrefs.lastDirectory(context, request.use)
            ?: SkFileStorage.volumes(context).first().root
    private var look = SkFilePrefs.look(context, request.use)
    private var order = SkFilePrefs.order(context)
    private var isHiddenShown = SkFilePrefs.hidden(context)
    private val marked = LinkedHashSet<File>()
    private var loading: Job? = null

    // The files of the open directory; null when it cannot be read.
    private var listed: List<SkFileEntry>? = emptyList()

    // The search: the walked tree, the chips that are on, and a number for each new question.
    private var session: SkSearchSession? = null
    private val chips = LinkedHashSet<String>()
    private var facets: SkSearchFacets? = null
    private var asked = 0
    private val isSearching: Boolean get() = search.isVisible && search.query.isNotBlank()

    // ---- the views

    private val panel = FrameLayout(context)
    private val body = column()
    private val overlay = FrameLayout(context)

    private val head = LinearLayout(context)
    private val headDivider = View(context)

    private val tools = LinearLayout(context)
    private val searchTool = ImageView(context)
    private val orderTool = ImageView(context)
    private val lookTool = ImageView(context)
    private val hiddenTool = ImageView(context)
    private val search = SkFileDialogSearch(context)

    private val pathBox = LinearLayout(context)
    private val crumbs = LinearLayout(context)
    private val crumbScroll = HorizontalScrollView(context)
    private val storageRow = LinearLayout(context)
    private val storageBar = StorageBar(context)
    private val storageText = TextView(context)
    private val filters = SkFilterHead(context)

    private val listHead = LinearLayout(context)
    private val countText = TextView(context)
    private val markAllPill = TextView(context)
    private val messageText = TextView(context)
    private val list = RecyclerView(context)
    private val layoutManager = GridLayoutManager(context, 1)
    private val adapter =
        SkFileDialogAdapter(
            mode,
            scope,
            object : SkFileDialogAdapter.Listener {
                override fun onOpenDirectory(directory: File) = open(directory)

                override fun onTapFile(file: SkFileEntry) = tap(file)
            },
        )

    private val foot = column()
    private val nameLabel = TextView(context)
    private val nameBox = LinearLayout(context)
    private val nameIcon = ImageView(context)
    private val nameEdit = EditText(context)
    private val mainPill = TextView(context)

    private var openPanel: SkFileDialogSearch.Panel? = null

    // The menu that is open hangs under it.
    private var menuAnchor: View? = null
    private var isKeyboardOpen = false
    private var wasFiltering = false

    init {
        // A tap beside the panel does nothing: a name that was typed is not lost by accident.
        isClickable = true
        setBackgroundColor(SkRoles[SkRole.FILE_SURROUND])
        val frame = dp(3f)
        panel.background = skBox(density, SkRoles[SkRole.FILE_GROUND], SkRoles[SkRole.FILE_FRAME], frame, 24f)
        panel.setPadding(frame, frame, frame, frame)
        panel.clipToOutline = true

        buildHead()
        buildTools()
        buildSearch()
        buildPath()
        buildStorage()
        body.addView(
            filters,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(6f)
                marginStart = dp(8f)
                marginEnd = dp(8f)
            },
        )
        buildList()
        buildFoot(state)

        panel.addView(body, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        overlay.isVisible = false
        overlay.isSoundEffectsEnabled = false
        overlay.setOnClickListener { closeOverlay() }
        panel.addView(overlay, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(panel, LayoutParams(MATCH_PARENT, MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.ime(),
                )
            val margin = dp(10f)
            isKeyboardOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            setPadding(bars.left + margin, bars.top + margin, bars.right + margin, bars.bottom + margin)
            post { updateRoom() }
            WindowInsetsCompat.CONSUMED
        }
        updateTools()
        open(directory)
    }

    private fun dp(value: Float): Int = Math.round(value * density)

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun text(
        sizeSp: Float,
        role: SkRole,
        isBold: Boolean = false,
    ) = TextView(context).apply { style(sizeSp, role, isBold) }

    private fun TextView.style(
        sizeSp: Float,
        role: SkRole,
        isBold: Boolean = false,
    ) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(SkRoles[role])
        typeface = if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun ImageView.tint(role: SkRole) {
        imageTintList = ColorStateList.valueOf(SkRoles[role])
    }

    fun saveState() =
        Bundle().apply {
            putString(STATE_DIRECTORY, directory.absolutePath)
            putString(STATE_NAME, nameEdit.text.toString())
        }

    /** The dialog is gone: nothing runs on. */
    fun close() {
        session?.close()
        session = null
    }

    // ------------------------------------------------------------------------ building

    private fun buildHead() {
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        val icon = ImageView(context)
        icon.setImageResource(modeIconRes)
        icon.setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
        icon.imageTintList = ColorStateList.valueOf(modeColor)
        icon.background =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2.5f), modeColor)
            }
        head.addView(icon, LinearLayout.LayoutParams(dp(50f), dp(50f)))
        val texts = column()
        val title = text(22f, SkRole.FILE_TITLE, isBold = true)
        title.setText(
            when (mode) {
                SkFileMode.SAVE -> R.string.sk_file_title_save
                SkFileMode.OPEN -> R.string.sk_file_dialog_open_title
                SkFileMode.DIRECTORY -> R.string.sk_file_dialog_directory_title
            },
        )
        ViewCompat.setAccessibilityHeading(title, true)
        texts.addView(title)
        val what = text(14f, SkRole.FILE_INFO)
        what.maxLines = 2
        what.ellipsize = TextUtils.TruncateAt.END
        what.text = request.what
        what.isVisible = request.what.isNotEmpty()
        texts.addView(what, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2f) })
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14f) })
        body.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        headDivider.setBackgroundColor(SkRoles[SkRole.FILE_DIVIDER])
        body.addView(headDivider, LinearLayout.LayoutParams(MATCH_PARENT, dp(1f)))
    }

    private fun buildTools() {
        tools.gravity = Gravity.CENTER_VERTICAL
        tools.setPadding(dp(18f), 0, dp(8f), 0)
        val where = text(20f, SkRole.FILE_TITLE)
        where.setText(if (isSaving) R.string.sk_save_where else R.string.sk_file_dialog_where)
        where.maxLines = 1
        where.ellipsize = TextUtils.TruncateAt.END
        tools.addView(where, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        searchTool.setOnClickListener { if (search.isVisible) endSearch() else beginSearch() }
        orderTool.contentDescription = context.getString(R.string.sk_fd_order)
        orderTool.setOnClickListener { showOrderMenu() }
        lookTool.contentDescription = context.getString(R.string.sk_fd_look)
        lookTool.setOnClickListener { showLookMenu() }
        hiddenTool.setOnClickListener { switchHidden() }
        for (tool in listOf(searchTool, orderTool, lookTool, hiddenTool)) {
            tool.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            tool.tint(SkRole.FILE_TOOL)
            val round =
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            tool.background = RippleDrawable(ColorStateList.valueOf(SkRoles[SkRole.LIST_PRESSED]), null, round)
            tools.addView(tool, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        }
        body.addView(tools, LinearLayout.LayoutParams(MATCH_PARENT, dp(52f)))
    }

    // Each tool says by its icon how it stands.
    private fun updateTools() {
        searchTool.setImageResource(if (search.isVisible) R.drawable.sk_ic_close else R.drawable.sk_ic_search)
        searchTool.contentDescription =
            context.getString(if (search.isVisible) R.string.sk_fd_search_end else R.string.sk_fd_search_begin)
        orderTool.setImageResource(order.iconRes)
        lookTool.setImageResource(look.iconRes)
        hiddenTool.setImageResource(if (isHiddenShown) R.drawable.sk_ic_eye else R.drawable.sk_ic_eye_off)
        hiddenTool.contentDescription =
            context.getString(if (isHiddenShown) R.string.sk_fd_hidden_shown else R.string.sk_fd_hidden_not_shown)
    }

    private fun buildSearch() {
        search.isVisible = false
        search.onQuery = { _, _ -> ask() }
        search.onEnd = { endSearch() }
        search.onTyping = { post { updateRoom() } }
        search.onInfo = { if (search.isInfoOpen) closeOverlay() else showInfo() }
        search.onAllTags = { if (search.isTagPanelOpen) closeOverlay() else showTagPanel() }
        search.onWayChanged = {
            if (search.isInfoOpen) {
                showInfo()
            } else if (search.isTagPanelOpen && search.way != SkFileDialogSearch.Way.TAGS) {
                closeOverlay()
            }
        }
        body.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        filters.isVisible = false
        filters.screen = SkSearchFilters.SCREEN
        filters.listener =
            object : SkFilterHead.Listener {
                override fun onClearAll() = narrow { chips.clear() }

                override fun onState(stateId: String?) =
                    narrow {
                        chips.removeAll { it.startsWith(SkSearchChip.KIND) }
                        stateId?.let { chips += it }
                    }

                override fun onChip(
                    group: SkFilterModel.Group,
                    chip: SkFilterModel.Chip,
                ) = narrow { if (!chips.remove(chip.id)) chips += chip.id }
            }
        // What lies over the content keeps to its place in it, when the keyboard goes for one.
        body.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (overlay.isVisible) {
                post { placeOverlay() }
            }
            // The filters were opened or closed, or the search has ended.
            if (isFiltering() != wasFiltering) {
                post { updateRoom() }
            }
        }
    }

    private fun buildPath() {
        pathBox.gravity = Gravity.CENTER_VERTICAL
        pathBox.background = skBox(density, SkRoles[SkRole.FILE_GROUND], SkRoles[SkRole.FILE_BOX_FRAME], dp(1.25f), 14f)
        val icon = ImageView(context)
        icon.setImageResource(R.drawable.sk_ic_directory)
        icon.tint(SkRole.FILE_DIRECTORY)
        icon.setOnClickListener { showPlacesMenu() }
        pathBox.addView(icon, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginStart = dp(12f) })
        crumbs.gravity = Gravity.CENTER_VERTICAL
        crumbs.setPadding(0, 0, dp(8f), 0)
        crumbScroll.isHorizontalScrollBarEnabled = false
        crumbScroll.isFillViewport = true
        crumbScroll.addView(crumbs)
        pathBox.addView(crumbScroll, LinearLayout.LayoutParams(0, dp(42f), 1f))
        // Anywhere on the box, beside the steps too.
        for (view in listOf(pathBox, icon, crumbs)) {
            view.setOnLongClickListener { askPath() }
        }
        body.addView(
            pathBox,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                marginStart = dp(14f)
                marginEnd = dp(14f)
            },
        )
    }

    private fun showPath() {
        val volume = SkFileStorage.volumeOf(context, directory)
        val steps = if (volume != null) SkFileStorage.crumbsOf(volume, directory) else listOf(directory)
        crumbs.removeAllViews()

        fun step(
            label: String,
            isOpen: Boolean,
            onTap: () -> Unit,
        ): TextView {
            val view = text(16f, if (isOpen) SkRole.FILE_TITLE else SkRole.FILE_INFO, isOpen)
            view.text = label
            view.maxLines = 1
            view.gravity = Gravity.CENTER_VERTICAL
            view.setPadding(dp(8f), 0, dp(4f), 0)
            view.setOnClickListener { onTap() }
            view.setOnLongClickListener { askPath() }
            crumbs.addView(view, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            return view
        }
        // The first step is the storage, and opens the places.
        val storage = step(volume?.label ?: "/", volume?.root == directory) { showPlacesMenu() }
        context.getDrawable(R.drawable.sk_ic_drop_down)?.mutate()?.let {
            it.setTint(SkRoles[SkRole.FILE_INFO])
            storage.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, it, null)
        }
        for (part in steps) {
            val arrow = text(16f, SkRole.FILE_INFO)
            arrow.text = "›"
            crumbs.addView(arrow)
            step(part.name.ifEmpty { part.path }, part == directory) { open(part) }
        }
        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun buildStorage() {
        storageRow.gravity = Gravity.CENTER_VERTICAL
        storageRow.setPadding(dp(18f), dp(8f), dp(18f), 0)
        storageRow.addView(storageBar, LinearLayout.LayoutParams(0, dp(6f), 1f).apply { marginEnd = dp(10f) })
        storageRow.addView(storageText)
        body.addView(storageRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun showStorage() {
        val total = directory.totalSpace
        val free = directory.usableSpace
        val isNearlyFull = total > 0 && free * 10 < total
        storageBar.show(
            if (total > 0) 1f - free.toFloat() / total else 0f,
            SkRoles[if (isNearlyFull) SkRole.FILE_WARNING else SkRole.FILE_DIRECTORY],
        )
        storageText.style(12f, if (isNearlyFull) SkRole.FILE_WARNING else SkRole.FILE_INFO)
        storageText.text =
            if (total > 0) {
                context.getString(R.string.sk_file_storage_free_format, SkFilePrefs.formatSize(free), SkFilePrefs.formatSize(total))
            } else {
                ""
            }
    }

    private fun buildList() {
        val box = FrameLayout(context)
        val boxFrame = SkRoles[SkRole.FILE_BOX_FRAME]
        box.background = skBox(density, SkRoles[SkRole.FILE_GROUND], boxFrame, dp(1.25f), 16f)
        // Drawn again over the rows, which would otherwise cover it at the sides.
        box.foreground = skBox(density, Color.TRANSPARENT, boxFrame, dp(1.25f), 16f)
        box.clipToOutline = true
        val content = column()

        listHead.gravity = Gravity.CENTER_VERTICAL
        listHead.setPadding(dp(16f), 0, dp(8f), 0)
        countText.style(14f, SkRole.FILE_INFO)
        countText.maxLines = 2
        countText.ellipsize = TextUtils.TruncateAt.END
        listHead.addView(countText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        if (!isOpening) {
            val pill = TextView(context)
            pill.setText(R.string.sk_save_new_directory)
            styleHeadPill(pill, R.drawable.sk_ic_directory_new, SkRoles[SkRole.FILE_DIRECTORY])
            pill.setOnClickListener { askNewDirectory() }
            listHead.addView(pill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        markAllPill.isVisible = false
        markAllPill.setOnClickListener {
            val takable = adapter.takableFiles().map { it.file }
            if (marked.containsAll(takable)) marked.removeAll(takable.toSet()) else marked.addAll(takable)
            showMarks()
        }
        listHead.addView(markAllPill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        content.addView(listHead, LinearLayout.LayoutParams(MATCH_PARENT, dp(48f)))
        val divider = View(context)
        divider.setBackgroundColor(SkRoles[SkRole.FILE_DIVIDER])
        content.addView(divider, LinearLayout.LayoutParams(MATCH_PARENT, dp(1f)))

        val place = FrameLayout(context)
        adapter.mimeTypes = request.mimeTypes
        layoutManager.spanSizeLookup =
            object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (adapter.isHeading(position)) layoutManager.spanCount else 1
            }
        list.layoutManager = layoutManager
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        list.addItemDecoration(SkFileDialogLines { look })
        list.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                list.post { applyLook() }
            }
        }
        place.addView(list, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        place.addView(SkFileDialogGrip(context, list), LayoutParams(MATCH_PARENT, MATCH_PARENT))
        messageText.style(14f, SkRole.FILE_INFO)
        messageText.gravity = Gravity.CENTER
        messageText.setPadding(dp(16f), dp(4f), dp(16f), dp(4f))
        place.addView(messageText, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        content.addView(place, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        box.addView(content, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        body.addView(
            box,
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { setMargins(dp(14f), dp(10f), dp(14f), dp(4f)) },
        )
    }

    private fun styleHeadPill(
        pill: TextView,
        @DrawableRes icon: Int,
        color: Int,
    ) {
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        pill.maxLines = 1
        pill.applySkPill()
        pill.setPadding(dp(12f), dp(6f), dp(14f), dp(6f))
        pill.applySkRowIcon(icon, color)
    }

    private fun buildFoot(state: Bundle?) {
        foot.setPadding(dp(14f), dp(6f), dp(14f), dp(14f))
        if (isSaving) {
            buildName(state)
        }
        val pills = PillRow(context)
        val cancelPill = TextView(context)
        cancelPill.setText(android.R.string.cancel)
        cancelPill.setOnClickListener { onAnswer(emptyList()) }
        mainPill.setText(
            when (mode) {
                SkFileMode.SAVE -> R.string.sk_file_save_button
                SkFileMode.OPEN -> R.string.sk_file_dialog_open
                SkFileMode.DIRECTORY -> R.string.sk_file_dialog_directory_use
            },
        )
        mainPill.setOnClickListener { finish() }
        for (pill in listOf(cancelPill, mainPill)) {
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            pill.gravity = Gravity.CENTER
            pills.addView(pill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        cancelPill.applySkPill()
        cancelPill.applySkRowIcon(R.drawable.sk_ic_close, SkRoles[SkRole.PILL_TEXT])
        mainPill.applySkPill(main = true)
        mainPill.applySkRowIcon(modeIconRes, modeColor)
        foot.addView(pills, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12f) })
        body.addView(foot, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        updateMainPill()
    }

    private fun buildName(state: Bundle?) {
        nameLabel.setText(R.string.sk_file_name_label)
        nameLabel.style(14f, SkRole.DIALOG_TEXT, isBold = true)
        nameLabel.setPadding(dp(4f), 0, 0, dp(4f))
        nameLabel.applySkRowIcon(R.drawable.sk_ic_edit, SkRoles[SkRole.FILE_NAME])
        foot.addView(nameLabel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        nameEdit.id = R.id.sk_file_name_field
        nameLabel.labelFor = nameEdit.id
        nameEdit.style(17f, SkRole.FIELD_TEXT)
        nameEdit.background = null
        nameEdit.setPadding(0, 0, 0, 0)
        nameEdit.minimumHeight = dp(46f)
        nameEdit.gravity = Gravity.CENTER_VERTICAL
        nameEdit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        nameEdit.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        nameEdit.setOnFocusChangeListener { _, _ -> styleNameBox() }
        nameEdit.doAfterTextChanged {
            nameIcon.setImageResource(SkFileKinds.kindOf(it.toString()).iconRes)
            updateMainPill()
        }
        nameEdit.setText(state?.getString(STATE_NAME) ?: request.fileName)
        nameIcon.tint(SkRole.FILE_NAME)
        nameBox.gravity = Gravity.CENTER_VERTICAL
        nameBox.setPadding(dp(12f), dp(2f), dp(12f), dp(2f))
        nameBox.addView(nameIcon, LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(10f) })
        nameBox.addView(nameEdit, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        styleNameBox()
        foot.addView(nameBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // The keyboard comes with a tap on the field, not by itself.
        body.isFocusableInTouchMode = true
    }

    // The field is heavier while it is written in.
    private fun styleNameBox() {
        val width = dp(if (nameEdit.isFocused) 2f else 1.25f)
        nameBox.background = skBox(density, SkRoles[SkRole.FILE_GROUND], SkRoles[SkRole.FIELD_FRAME], width, 14f)
    }

    // ------------------------------------------------------------------------ directories

    /** Enters a directory. That ends a search, and what was marked is dropped. */
    private fun open(target: File) {
        endSearch()
        closeOverlay()
        directory = target
        marked.clear()
        listed = emptyList()
        adapter.clear()
        showMarks()
        showPath()
        showStorage()
        load(toTop = true)
    }

    private fun load(toTop: Boolean) {
        loading?.cancel()
        val target = directory
        loading =
            scope.launch {
                listed = withContext(Dispatchers.IO) { SkFileListing.list(target, isHiddenShown) }
                if (!isSearching) {
                    showDirectory()
                    if (toTop) {
                        list.scrollToPosition(0)
                    }
                }
            }
    }

    private fun showDirectory() {
        val files = listed
        adapter.submit(files.orEmpty(), order, false, directory)
        countText.text = context.getString(R.string.sk_file_count_format, files.orEmpty().size)
        showMessage(if (files.isNullOrEmpty()) R.string.sk_file_no_files else null)
        updateMarkAll()
    }

    private fun showMessage(
        @StringRes message: Int?,
    ) {
        messageText.text = message?.let { context.getString(it) }
        messageText.isVisible = message != null
    }

    private fun switchHidden() {
        isHiddenShown = !isHiddenShown
        SkFilePrefs.setHidden(context, isHiddenShown)
        updateTools()
        load(toTop = false)
        if (search.isVisible) {
            // The tree is walked again, for the same question.
            startSession()
            ask()
        }
    }

    // As many entries side by side as the box holds.
    private fun applyLook() {
        val widthDp = list.width / density
        if (widthDp <= 0) {
            return
        }
        layoutManager.spanCount =
            when (look) {
                SkFileLook.COLUMNS -> (widthDp / 300).toInt()
                SkFileLook.ONE_COLUMN, SkFileLook.COMPACT -> 1
                SkFileLook.TILES -> (widthDp / 104).toInt()
                SkFileLook.LARGE_TILES -> (widthDp / 168).toInt()
            }.coerceAtLeast(1)
        list.setPadding(0, if (look.isTiles) dp(2f) else 0, 0, dp(8f))
        adapter.isWide = panel.width / density >= 560
        adapter.look = look
        list.invalidateItemDecorations()
    }

    // ------------------------------------------------------------------------ marks and the answer

    private fun tap(file: SkFileEntry) {
        if (isSaving) {
            nameEdit.setText(file.name)
            nameEdit.setSelection(nameEdit.length())
            return
        }
        if (!isOpening) {
            return
        }
        if (!request.isMultiple) {
            marked.clear()
            marked += file.file
        } else if (!marked.remove(file.file)) {
            marked += file.file
        }
        showMarks()
    }

    private fun showMarks() {
        adapter.setMarked(marked)
        updateMarkAll()
        updateMainPill()
    }

    private fun updateMainPill() {
        if (isOpening) {
            mainPill.text =
                if (marked.size > 1) {
                    context.getString(R.string.sk_file_dialog_open_count_format, marked.size)
                } else {
                    context.getString(R.string.sk_file_dialog_open)
                }
        }
        val isReady =
            when (mode) {
                SkFileMode.SAVE -> name().let { it.isNotEmpty() && '/' !in it && it != "." && it != ".." }
                SkFileMode.OPEN -> marked.isNotEmpty()
                SkFileMode.DIRECTORY -> true
            }
        mainPill.isEnabled = isReady
        mainPill.alpha = if (isReady) 1f else 0.38f
    }

    // Where several files may be opened: all that can be taken at once, and none again.
    private fun updateMarkAll() {
        val takable = if (isOpening && request.isMultiple) adapter.takableFiles().map { it.file } else emptyList()
        markAllPill.isVisible = takable.isNotEmpty()
        if (takable.isEmpty()) {
            return
        }
        val areAllMarked = marked.containsAll(takable)
        markAllPill.setText(if (areAllMarked) R.string.sk_fd_mark_none else R.string.sk_fd_mark_all)
        styleHeadPill(
            markAllPill,
            if (areAllMarked) R.drawable.sk_ic_close else R.drawable.sk_ic_mark_all,
            SkRoles[SkRole.PILL_TEXT],
        )
    }

    private fun name(): String =
        nameEdit.text
            .toString()
            .trim()

    private fun finish() {
        when (mode) {
            SkFileMode.DIRECTORY -> answer(listOf(directory))
            SkFileMode.OPEN -> answer(marked.toList())
            SkFileMode.SAVE -> {
                val target = File(directory, name())
                when {
                    target.isDirectory -> showThemedToast(context, R.string.sk_fd_name_is_directory, false)
                    target.exists() -> askReplace(target)
                    else -> answer(listOf(target))
                }
            }
        }
    }

    private fun answer(files: List<File>) {
        SkFilePrefs.setLastDirectory(context, request.use, directory)
        onAnswer(files)
    }

    private fun askReplace(target: File) {
        val dialog =
            AlertDialog
                .Builder(activity)
                .setTitle(R.string.sk_file_replace_title)
                .setMessage(context.getString(R.string.sk_file_replace_message, target.name))
                .setPositiveButton(R.string.sk_file_replace) { _, _ -> answer(listOf(target)) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        // The pill of a button that destroys something is red.
        val red = SkRoles[SkRole.DIALOG_DELETE]
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.post {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(red)
                background = skPillBackground(density, red, main = true)
            }
        }
    }

    // ------------------------------------------------------------------------ typed names

    private fun askPath(): Boolean {
        askText(R.string.sk_fd_go_to_path, R.string.sk_fd_path, directory.path, R.string.sk_fd_go) { typed ->
            val target = File(typed)
            when {
                target.isDirectory -> open(target)
                target.exists() -> target.parentFile?.let(::open)
                else -> showThemedToast(context, R.string.sk_fd_nothing_at_path, false)
            }
        }
        return true
    }

    private fun askNewDirectory() =
        askText(R.string.sk_save_new_directory, null, "", R.string.sk_file_create) { name ->
            val target = File(directory, name)
            if ('/' !in name && (target.mkdir() || target.isDirectory)) {
                open(target)
            } else {
                showThemedToast(context, R.string.sk_file_create_failed, false)
            }
        }

    private fun askText(
        @StringRes title: Int,
        @StringRes hint: Int?,
        filled: String,
        @StringRes action: Int,
        onText: (String) -> Unit,
    ) {
        closeOverlay()
        val field = EditText(activity)
        hint?.let { field.setHint(it) }
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.setText(filled)
        field.setSelection(field.length())
        val place = FrameLayout(activity)
        place.setPadding(dp(20f), dp(8f), dp(20f), 0)
        place.addView(field)
        AlertDialog
            .Builder(activity)
            .setTitle(title)
            .setView(place)
            .setPositiveButton(action) { _, _ ->
                val typed =
                    field.text
                        .toString()
                        .trim()
                if (typed.isNotEmpty()) {
                    onText(typed)
                }
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
        field.requestFocus()
        field.post { field.keyboard(true) }
    }

    // ------------------------------------------------------------------------ the search

    /** Every search begins with Name, in the open directory and with no filter on. */
    private fun beginSearch() {
        closeOverlay()
        chips.clear()
        startSession()
        search.isVisible = true
        search.begin("", false)
        updateTools()
        updateRoom()
        search.startTyping()
    }

    private fun endSearch() {
        if (!search.isVisible) {
            return
        }
        ++asked
        closeOverlay()
        search.stopTyping()
        search.isVisible = false
        search.setError(null)
        filters.isVisible = false
        session?.close()
        session = null
        facets = null
        updateTools()
        updateRoom()
        showDirectory()
        list.scrollToPosition(0)
    }

    private fun startSession() {
        session?.close()
        search.allTags = null
        lateinit var started: SkSearchSession
        started =
            SkSearchSession(
                context.applicationContext,
                directory,
                isHiddenShown,
                onAllTags = { tags -> post { if (session === started) setAllTags(tags) } },
                onFacets = { counted ->
                    val question = asked
                    post { if (session === started && question == asked) showFacets(counted) }
                },
            )
        session = started
    }

    private fun narrow(change: () -> Unit) {
        change()
        ask()
    }

    /** Looks for what stands in the field now, with the chips that are on. */
    private fun ask() {
        val question = ++asked
        val session = session ?: return
        if (!isSearching) {
            search.setError(null)
            facets = null
            filters.isVisible = false
            showDirectory()
            return
        }
        val spec = SkSearchSpec(search.query, search.way == SkFileDialogSearch.Way.REGEX, chips.toSet())
        // A chip lights up at once, before its files are found.
        facets?.let(::showFacets)
        session.setSpec(spec) { files, isDone ->
            post { if (question == asked) showFound(files, isDone) }
        }
    }

    private fun showFound(
        files: List<SkFileEntry>,
        isDone: Boolean,
    ) {
        adapter.submit(files, order, true, directory)
        countText.setText(R.string.sk_fd_results)
        showMessage(if (isDone && files.isEmpty()) R.string.sk_file_nothing_found else null)
        updateMarkAll()
    }

    private fun showFacets(counted: SkSearchFacets) {
        facets = counted
        search.setError(counted.error?.let { context.getString(R.string.sk_search_regex_error, it) })
        val model = SkSearchFilters.model(context, counted, chips)
        // Said under the field already.
        model.error = null
        filters.setModel(model)
        filters.isVisible = isSearching
    }

    private fun setAllTags(tags: SkAllTags) {
        search.allTags = tags
        // Not at every step of the count: the panel would be built again and again.
        if (tags.isDone && search.isTagPanelOpen) {
            openPanel?.let { showTagPanel(it.scroll.scrollY) }
        }
    }

    // ------------------------------------------------------------------------ menus and cards

    private fun showOrderMenu() =
        showMenu(tools, 250f, isAtStart = false) { menu ->
            for (choice in SkFileOrder.entries) {
                menu.addRow(choice.iconRes, SkRole.FILE_TOOL, context.getString(choice.labelRes), null, choice == order) {
                    order = choice
                    SkFilePrefs.setOrder(context, choice)
                    updateTools()
                    if (isSearching) ask() else showDirectory()
                    list.scrollToPosition(0)
                }
            }
        }

    private fun showLookMenu() =
        showMenu(tools, 250f, isAtStart = false) { menu ->
            for (choice in SkFileLook.entries) {
                menu.addRow(choice.iconRes, SkRole.FILE_TOOL, context.getString(choice.labelRes), null, choice == look) {
                    look = choice
                    SkFilePrefs.setLook(context, request.use, choice)
                    updateTools()
                    applyLook()
                }
            }
        }

    private fun showPlacesMenu() =
        showMenu(pathBox, 360f, isAtStart = true) { menu ->
            val inUse = SkFileStorage.volumeOf(context, directory)?.root
            menu.addWord(R.string.sk_fd_storages)
            for (volume in SkFileStorage.volumes(context)) {
                menu.addRow(R.drawable.sk_ic_directory, SkRole.FILE_DIRECTORY, volume.label, null, volume.root == inUse) {
                    open(volume.root)
                }
            }
            val used = SkFilePrefs.usedLast(context).filter { it != directory }.take(SkFilePrefs.MAX_USED_LAST)
            if (used.isNotEmpty()) {
                menu.addWord(R.string.sk_fd_used_last)
                for (place in used) {
                    val name = place.name.ifEmpty { place.path }
                    menu.addRow(R.drawable.sk_ic_order_newest, SkRole.FILE_DIRECTORY, name, place.path, false) { open(place) }
                }
            }
            menu.addRow(R.drawable.sk_ic_keyboard, SkRole.FILE_TOOL, context.getString(R.string.sk_fd_type_path), null, false) {
                askPath()
            }
        }

    // A menu is drawn inside the panel and not as a popup, so that it stays within it in every
    // size. A tap beside it closes it.
    private fun showMenu(
        anchor: View,
        widthDp: Float,
        isAtStart: Boolean,
        fill: (Menu) -> Unit,
    ) {
        closeOverlay()
        if (search.isTyping) {
            search.stopTyping()
        }
        val menu = Menu(context)
        fill(menu)
        val scroll = ScrollView(context)
        scroll.isClickable = true
        scroll.clipToOutline = true
        scroll.background = skBox(density, SkRoles[SkRole.MENU_GROUND], SkRoles[SkRole.MENU_FRAME], dp(1.5f), 18f)
        scroll.addView(menu)
        val room = panel.width - panel.paddingLeft - panel.paddingRight - dp(28f)
        overlay.addView(
            scroll,
            LayoutParams(
                min(dp(widthDp), room),
                WRAP_CONTENT,
                Gravity.TOP or if (isAtStart) Gravity.START else Gravity.END,
            ).apply { setMargins(dp(14f), 0, dp(14f), dp(14f)) },
        )
        menuAnchor = anchor
        overlay.isVisible = true
        placeOverlay()
    }

    private fun showInfo() {
        clearOverlay()
        search.stopTyping()
        showPanel(search.buildInfo(panel.width / density >= 560) { closeOverlay() })
        search.isInfoOpen = true
    }

    private fun showTagPanel(scrollY: Int = 0) {
        clearOverlay()
        search.stopTyping()
        val card =
            search.buildTagPanel(
                onClose = { closeOverlay() },
                // Chosen and not chosen are drawn again, where one was.
                onChanged = {
                    if (search.isTagPanelOpen) {
                        openPanel?.let { showTagPanel(it.scroll.scrollY) }
                    }
                },
            )
        showPanel(card)
        search.isTagPanelOpen = true
        if (scrollY > 0) {
            card.scroll.post { card.scroll.scrollTo(0, scrollY) }
        }
    }

    // The card lies under the pills of the search and above the foot. The tools and the search
    // above it stay in use, so it is only as large as it looks.
    private fun showPanel(card: SkFileDialogSearch.Panel) {
        openPanel = card
        overlay.addView(card, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        overlay.isVisible = true
        overlay.isClickable = false
        placeOverlay()
    }

    private fun bottomOf(view: View): Int {
        val rect = Rect(0, 0, view.width, view.height)
        body.offsetDescendantRectToMyCoords(view, rect)
        return rect.bottom
    }

    private fun placeOverlay() {
        val view = overlay.getChildAt(0) ?: return
        val anchor = menuAnchor
        val params = view.layoutParams as LayoutParams
        val top = if (anchor != null) bottomOf(anchor) + dp(2f) else bottomOf(search) - dp(4f)
        val bottom = if (anchor == null && foot.isVisible) foot.height else dp(14f)
        if (params.topMargin != top || params.bottomMargin != bottom) {
            params.topMargin = top
            params.bottomMargin = bottom
            view.layoutParams = params
        }
    }

    private fun clearOverlay() {
        overlay.removeAllViews()
        overlay.isVisible = false
        overlay.isClickable = true
        openPanel = null
        menuAnchor = null
        search.isInfoOpen = false
        search.isTagPanelOpen = false
    }

    /** Closes the menu, the info or the panel that is open. Whether there was one. */
    fun closeOverlay(): Boolean {
        if (!overlay.isVisible) {
            return false
        }
        clearOverlay()
        return true
    }

    // ------------------------------------------------------------------------ room

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        post {
            // A menu is as wide as the panel allowed when it was opened.
            if (menuAnchor != null && w != oldw) {
                closeOverlay()
            }
            updateRoom()
        }
    }

    // While the filters are open on the folded or half-open screen, the head, the path and the
    // storage bar step aside for the list (白い熊, 2026-12-31). The fully unfolded screen is told by
    // its longer side, whichever way it is held: folded, the screen is narrow and yet high.
    private fun isFiltering(): Boolean =
        search.isVisible && filters.isVisible && filters.isOpen && openPanel == null &&
            max(width, height) / density < UNFOLDED_DP

    // With the keyboard open, or on a low screen, the list keeps its room: first the head and the
    // storage bar step aside, then the tools of the list. While a search is typed there, the path,
    // the filters and the foot step aside too, so that what is found can be seen; they are back as
    // soon as the keyboard is closed.
    private fun updateRoom() {
        if (height == 0) {
            return
        }
        val room = (height - paddingTop - paddingBottom) / density
        val isLow = room < 560 || isKeyboardOpen
        val isFiltering = isFiltering()
        wasFiltering = isFiltering
        val isHeadShown = !isLow && !isFiltering
        head.isVisible = isHeadShown
        headDivider.isVisible = isHeadShown
        storageRow.isVisible = isHeadShown
        // The line with the search field stays while it is written in.
        val isVeryLow = room < 330 && !(search.isVisible && search.isTyping)
        tools.isVisible = !isVeryLow
        nameLabel.isVisible = !isVeryLow
        val isTypingSearch = isLow && isKeyboardOpen && search.isVisible && search.isTyping
        pathBox.isVisible = !isTypingSearch && !isFiltering
        filters.isVisible = isSearching && facets != null && !isTypingSearch
        foot.isVisible = !isTypingSearch
    }

    // ------------------------------------------------------------------------ views of its own

    private inner class Menu(
        context: Context,
    ) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            setPadding(dp(10f), dp(2f), dp(10f), dp(10f))
        }

        fun addWord(
            @StringRes word: Int,
        ) {
            val view = text(13f, SkRole.FILE_INFO)
            view.setText(word)
            view.setPadding(dp(6f), 0, 0, 0)
            addView(view, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8f) })
        }

        /** The one in use has the thick frame, bold words and a tick. */
        fun addRow(
            @DrawableRes icon: Int,
            iconRole: SkRole,
            name: String,
            below: String?,
            isChosen: Boolean,
            onTap: () -> Unit,
        ) {
            val row = LinearLayout(context)
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = dp(42f)
            row.setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            row.background = skPillBackground(density, SkRoles[SkRole.MENU_ROW_FRAME], isChosen)
            row.isSelected = isChosen
            row.setOnClickListener {
                closeOverlay()
                onTap()
            }
            val image = ImageView(context)
            image.setImageResource(icon)
            image.tint(iconRole)
            row.addView(image, LayoutParams(dp(22f), dp(22f)))
            val texts = column()
            val label = text(16f, SkRole.MENU_LABEL, isChosen)
            label.text = name
            label.isSingleLine = true
            label.ellipsize = TextUtils.TruncateAt.MIDDLE
            texts.addView(label)
            if (below != null) {
                val path = text(12f, SkRole.FILE_INFO)
                path.text = below
                path.isSingleLine = true
                path.ellipsize = TextUtils.TruncateAt.START
                texts.addView(path)
            }
            row.addView(texts, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
            if (isChosen) {
                val tick = ImageView(context)
                tick.setImageResource(R.drawable.sk_ic_check)
                tick.tint(SkRole.MENU_LABEL)
                row.addView(tick, LayoutParams(dp(20f), dp(20f)).apply { marginStart = dp(8f) })
            }
            addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8f) })
        }
    }

    /**
     * The pills of the foot in one line at the right. Where they are too wide for one — "Use this
     * directory" in Japanese on the folded screen — they stand under each other, the main one last.
     */
    private inner class PillRow(
        context: Context,
    ) : LinearLayout(context) {
        init {
            gravity = Gravity.END
            isBaselineAligned = false
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val gap = dp(12f)
            var needed = gap * (childCount - 1)
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                needed += child.measuredWidth
            }
            val isStacked = needed > MeasureSpec.getSize(widthMeasureSpec)
            val newOrientation = if (isStacked) VERTICAL else HORIZONTAL
            if (orientation != newOrientation) {
                orientation = newOrientation
            }
            for (index in 0 until childCount) {
                (getChildAt(index).layoutParams as LayoutParams).apply {
                    height = if (isStacked) WRAP_CONTENT else MATCH_PARENT
                    marginStart = if (isStacked || index == 0) 0 else gap
                    topMargin = if (isStacked && index > 0) dp(8f) else 0
                    // A start margin changed while measuring counts only once it is resolved.
                    resolveLayoutDirection(this@PillRow.layoutDirection)
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /** How full the storage is: the part in use over a dim whole. */
    private class StorageBar(
        context: Context,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private var part = 0f
        private var color = Color.TRANSPARENT

        fun show(
            part: Float,
            color: Int,
        ) {
            this.part = part.coerceIn(0f, 1f)
            this.color = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val round = height / 2f
            paint.color = (color and 0x00FFFFFF) or 0x40000000
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(box, round, round, paint)
            paint.color = color
            box.right = width * part
            canvas.drawRoundRect(box, round, round, paint)
        }
    }

    companion object {
        private const val STATE_DIRECTORY = "directory"
        private const val STATE_NAME = "name"

        // The longer side of the fully unfolded screen is more than this, that of the others less.
        private const val UNFOLDED_DP = 1100
    }
}
