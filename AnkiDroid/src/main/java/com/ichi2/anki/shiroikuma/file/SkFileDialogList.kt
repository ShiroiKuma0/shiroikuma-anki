// SPDX-License-Identifier: GPL-3.0-or-later

// Ported from 白い熊 書類管理 (filelist/SkFileDialogList.kt); keep the two alike.
/*
 * 白い熊 fork: the list of the file dialog (SkSaveDialog) — its entries in five looks, the thin
 * lines between them, and the scroll grip. The measures are 白い熊's ("make it tight") and the same
 * in every sister app: black-yellow-theme skill, "The list, its tools and the places". None is
 * made larger without asking.
 */

package com.ichi2.anki.shiroikuma.file

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.exifinterface.media.ExifInterface
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ichi2.anki.R
import com.ichi2.anki.shiroikuma.chrome.SkRole
import com.ichi2.anki.shiroikuma.chrome.SkRoles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@SuppressLint("NotifyDataSetChanged")
class SkFileDialogAdapter(
    private val mode: SkFileMode,
    // Lives as long as the dialog: the small pictures are made in it.
    private val scope: CoroutineScope,
    private val listener: Listener,
) : RecyclerView.Adapter<SkFileDialogAdapter.Holder>() {
    /** An entry: a file or directory, or the heading of what a search found in one directory. */
    private class Entry(
        val file: SkFileEntry?,
        val directory: File?,
        val label: String,
        val count: Int,
    ) {
        val key: Any
            get() = file?.file ?: directory!!

        override fun equals(other: Any?): Boolean =
            other is Entry && file == other.file && directory == other.directory &&
                count == other.count

        override fun hashCode(): Int = key.hashCode()
    }

    private var entries: List<Entry> = emptyList()
    private var isSearching = false
    private val marked = LinkedHashSet<File>()

    var look: SkFileLook = SkFileLook.COLUMNS
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    /** A panel of 560 dp and more: the compact look has room for the date too. */
    var isWide = false
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    /** The kinds that may be opened; none means any. */
    var mimeTypes: List<String> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    fun clear() {
        entries = emptyList()
        isSearching = false
        notifyDataSetChanged()
    }

    fun submit(
        files: List<SkFileEntry>,
        order: SkFileOrder,
        isSearching: Boolean,
        root: File,
    ) {
        val comparator = SkFileListing.comparatorOf(order)
        val newEntries =
            if (isSearching) {
                group(files, comparator, root)
            } else {
                files.sortedWith(comparator).map { Entry(it, null, "", 0) }
            }
        val oldEntries = entries
        val isSame = this.isSearching == isSearching
        this.isSearching = isSearching
        entries = newEntries
        if (!isSame || oldEntries.size > DIFF_MOST || newEntries.size > DIFF_MOST) {
            notifyDataSetChanged()
            return
        }
        DiffUtil
            .calculateDiff(
                object : DiffUtil.Callback() {
                    override fun getOldListSize(): Int = oldEntries.size

                    override fun getNewListSize(): Int = newEntries.size

                    override fun areItemsTheSame(
                        old: Int,
                        new: Int,
                    ): Boolean =
                        oldEntries[old].key == newEntries[new].key &&
                            (oldEntries[old].file == null) == (newEntries[new].file == null)

                    override fun areContentsTheSame(
                        old: Int,
                        new: Int,
                    ): Boolean = oldEntries[old] == newEntries[new]
                },
            ).dispatchUpdatesTo(this)
    }

    private fun group(
        files: List<SkFileEntry>,
        comparator: Comparator<SkFileEntry>,
        root: File,
    ): List<Entry> =
        files
            .groupBy { it.file.parentFile ?: root }
            .map { (directory, found) ->
                val label =
                    if (directory == root) {
                        "/"
                    } else {
                        directory.absolutePath
                            .removePrefix(root.absolutePath)
                            .split('/')
                            .filter { it.isNotEmpty() }
                            .joinToString("") { "/ $it " }
                            .trimEnd()
                    }
                Entry(null, directory, label, found.size) to found
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first.label })
            .flatMap { (heading, found) ->
                listOf(heading) + found.sortedWith(comparator).map { Entry(it, null, "", 0) }
            }

    fun setMarked(files: Set<File>) {
        val before = marked.toSet()
        marked.clear()
        marked.addAll(files)
        entries.forEachIndexed { index, entry ->
            val file = entry.file ?: return@forEachIndexed
            if ((file.file in before) != (file.file in marked)) {
                notifyItemChanged(index, PAYLOAD_MARK)
            }
        }
    }

    /** The files of the list that can be opened. */
    fun takableFiles(): List<SkFileEntry> = entries.mapNotNull { it.file }.filter { isTakable(it) }

    private fun isTakable(file: SkFileEntry): Boolean =
        mode == SkFileMode.OPEN && !file.isDirectory &&
            SkFileKinds.accepts(file.mime, mimeTypes)

    fun isHeading(position: Int): Boolean = entries.getOrNull(position)?.let { it.file == null } ?: false

    override fun getItemCount(): Int = entries.size

    override fun getItemViewType(position: Int): Int =
        if (isHeading(position)) {
            TYPE_HEADING
        } else {
            when (look) {
                SkFileLook.COLUMNS, SkFileLook.ONE_COLUMN -> TYPE_ROW
                SkFileLook.COMPACT -> TYPE_COMPACT
                SkFileLook.TILES -> TYPE_TILE
                SkFileLook.LARGE_TILES -> TYPE_LARGE_TILE
            }
        }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): Holder {
        val context = parent.context
        return when (viewType) {
            TYPE_COMPACT, TYPE_HEADING -> createCompact(context, viewType == TYPE_HEADING)
            TYPE_TILE -> createTile(context, false)
            TYPE_LARGE_TILE -> createTile(context, true)
            else -> createRow(context)
        }
    }

    // The place of an entry, with the entry in it: as high as the highest of its line, which the
    // grid sees to. The mark and the touch cover the entry, the line below the whole place.
    private fun holder(
        context: Context,
        inner: LinearLayout,
        margins: Rect,
        markDp: Float,
        name: TextView,
        icon: ImageView,
        description: TextView?,
        picture: ImageView?,
    ): Holder {
        val place =
            FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
        place.addView(
            inner,
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                setMargins(margins.left, margins.top, margins.right, margins.bottom)
            },
        )
        return Holder(place, inner, markDp, name, icon, description, picture)
    }

    private fun createRow(context: Context): Holder {
        val density = context.resources.displayMetrics.density

        fun dp(value: Float) = Math.round(value * density)
        val icon = ImageView(context)
        val name = text(context, 16f, 19f, 2)
        val description = text(context, 13f, 15f, 1)
        val texts =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(name)
                addView(description)
            }
        val inner =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(40f)
                setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
                addView(icon, LinearLayout.LayoutParams(dp(24f), dp(24f)))
                addView(
                    texts,
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12f) },
                )
            }
        return holder(
            context,
            inner,
            Rect(dp(4f), 0, dp(4f), 0),
            3f,
            name,
            icon,
            description,
            null,
        )
    }

    // One line; also the heading of a group, which is a little higher and bold.
    private fun createCompact(
        context: Context,
        isHeading: Boolean,
    ): Holder {
        val density = context.resources.displayMetrics.density

        fun dp(value: Float) = Math.round(value * density)
        val icon = ImageView(context)
        val name = if (isHeading) text(context, 15f, 19f, 2) else text(context, 14f, 17f, 1)
        if (!isHeading) {
            name.isSingleLine = true
            name.ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val description = text(context, 12f, 16f, 1)
        val inner =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(if (isHeading) 32f else 19f)
                val side = dp(if (isHeading) 10f else 8f)
                val above = dp(if (isHeading) 4f else 1f)
                setPadding(side, above, side, above)
                val iconSize = dp(if (isHeading) 20f else 16f)
                addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
                addView(
                    name,
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8f) },
                )
                addView(
                    description,
                    LinearLayout
                        .LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
                        .apply { marginStart = dp(10f) },
                )
            }
        return holder(
            context,
            inner,
            Rect(dp(4f), 0, dp(4f), 0),
            2f,
            name,
            icon,
            description,
            null,
        )
    }

    private fun createTile(
        context: Context,
        isLarge: Boolean,
    ): Holder {
        val density = context.resources.displayMetrics.density

        fun dp(value: Float) = Math.round(value * density)
        val icon = ImageView(context)
        val picture = ImageView(context)
        val box =
            SkRatioFrame(context).apply {
                ratio = if (isLarge) 4f / 3f else 5f / 4f
                clipToOutline = true
                outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(
                            view: View,
                            outline: Outline,
                        ) {
                            outline.setRoundRect(0, 0, view.width, view.height, 8 * density)
                        }
                    }
                addView(icon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(picture, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
        val name = text(context, 13f, 15f, 2).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val description =
            if (isLarge) {
                text(context, 12f, 14f, 1).apply { gravity = Gravity.CENTER_HORIZONTAL }
            } else {
                null
            }
        val inner =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4f), dp(4f), dp(4f), dp(2f))
                addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(
                    name,
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(1f) },
                )
                description?.let { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
            }
        return holder(
            context,
            inner,
            Rect(dp(1f), dp(1f), dp(1f), dp(1f)),
            3f,
            name,
            icon,
            description,
            picture,
        )
    }

    private fun text(
        context: Context,
        sizeSp: Float,
        lineSp: Float,
        lines: Int,
    ): TextView =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // Another script in the name does not make the line higher.
                isFallbackLineSpacing = false
            }
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            TextViewCompat.setLineHeight(
                this,
                Math.round(
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP,
                        lineSp,
                        resources.displayMetrics,
                    ),
                ),
            )
        }

    override fun onBindViewHolder(
        holder: Holder,
        position: Int,
    ): Unit = throw UnsupportedOperationException()

    override fun onBindViewHolder(
        holder: Holder,
        position: Int,
        payloads: List<Any>,
    ) {
        val entry = entries[position]
        val file = entry.file
        if (file == null) {
            bindHeading(holder, entry)
            return
        }
        holder.inner.foreground = touch(holder.inner, holder.markDp, file.file in marked)
        holder.inner.isSelected = file.file in marked
        if (payloads.isNotEmpty()) {
            return
        }
        val isDirectory = file.isDirectory
        val isBright = isDirectory || isTakable(file)
        val ink = SkRoles[if (isBright) SkRole.TEXT else SkRole.FILE_DIM]
        holder.name.text = file.name
        holder.name.setTextColor(ink)
        holder.icon.setImageResource(
            file.kind.iconRes,
        )
        holder.icon.imageTintList =
            ColorStateList.valueOf(
                if (isDirectory) SkRoles[SkRole.FILE_DIRECTORY] else ink,
            )
        holder.description?.apply {
            text = describe(file, holder.itemViewType)
            isVisible = text.isNotEmpty()
            setTextColor(SkRoles[SkRole.FILE_INFO])
        }
        bindPicture(holder, file, isDirectory, isBright)

        // When saving, a file that is there stands back and yet answers: a tap takes its name.
        val isTappable = isBright || mode == SkFileMode.SAVE
        holder.inner.isEnabled = isTappable
        if (isTappable) {
            holder.inner.setOnClickListener {
                if (isDirectory) listener.onOpenDirectory(file.file) else listener.onTapFile(file)
            }
        } else {
            holder.inner.setOnClickListener(null)
            holder.inner.isClickable = false
        }
    }

    private fun bindHeading(
        holder: Holder,
        entry: Entry,
    ) {
        holder.icon.setImageResource(R.drawable.sk_ic_directory)
        holder.icon.imageTintList = ColorStateList.valueOf(SkRoles[SkRole.SEARCH_GROUP_ICON])
        val text = SpannableStringBuilder(entry.label)
        text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val start = text.length
        text.append("  ").append(entry.count.toString())
        text.setSpan(
            ForegroundColorSpan(SkRoles[SkRole.SEARCH_CHIP_COUNT]),
            start,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        holder.name.text = text
        holder.name.setTextColor(SkRoles[SkRole.SEARCH_GROUP_TEXT])
        holder.description?.isVisible = false
        holder.inner.foreground = touch(holder.inner, holder.markDp, false)
        holder.inner.setOnClickListener { listener.onOpenDirectory(entry.directory!!) }
    }

    private fun describe(
        file: SkFileEntry,
        viewType: Int,
    ): String {
        val stamp = SkFilePrefs.formatTime(file.modified)
        val size = if (file.isDirectory) null else SkFilePrefs.formatSize(file.size)
        return when (viewType) {
            TYPE_COMPACT ->
                if (isWide) listOfNotNull(stamp, size).joinToString(" · ") else size.orEmpty()
            TYPE_LARGE_TILE -> size ?: stamp
            else -> listOfNotNull(stamp, size).joinToString(" · ")
        }
    }

    // A picture or a video as it looks, a package by its icon, all else the icon of its kind.
    private fun bindPicture(
        holder: Holder,
        file: SkFileEntry,
        isDirectory: Boolean,
        isBright: Boolean,
    ) {
        val picture = holder.picture ?: return
        // An icon is drawn with a margin inside its square; it is enlarged by just that margin.
        val scale = if (isDirectory) 1.5f else 1.2f
        holder.icon.scaleX = scale
        holder.icon.scaleY = scale
        holder.icon.scaleType = ImageView.ScaleType.FIT_CENTER
        holder.icon.isVisible = true
        picture.setImageDrawable(null)
        picture.alpha = if (isBright) 1f else 0.45f
        picture.tag = file.file
        if (isDirectory || !SkFileThumbs.hasPicture(file)) {
            return
        }
        picture.scaleType =
            if (file.kind == SkFileKind.PACKAGE) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        SkFileThumbs.cached(file)?.let {
            picture.setImageBitmap(it)
            holder.icon.isVisible = false
            return
        }
        holder.loading?.cancel()
        holder.loading =
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { SkFileThumbs.get(picture.context, file) } ?: return@launch
                // The tile may show another file by now.
                if (picture.tag == file.file) {
                    picture.setImageBitmap(bitmap)
                    holder.icon.isVisible = false
                }
            }
    }

    // A tile that has left the screen needs its picture no more.
    override fun onViewRecycled(holder: Holder) {
        holder.loading?.cancel()
        holder.loading = null
        holder.picture?.setImageDrawable(null)
    }

    // The touch feedback, and over it the frame of a marked file.
    private fun touch(
        view: View,
        markDp: Float,
        isMarked: Boolean,
    ): Drawable {
        val density = view.resources.displayMetrics.density

        fun shape(ground: Int) =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12 * density
                setColor(ground)
            }
        val ripple =
            RippleDrawable(
                ColorStateList.valueOf(SkRoles[SkRole.LIST_PRESSED]),
                null,
                shape(Color.WHITE),
            )
        if (!isMarked) {
            return ripple
        }
        val frame =
            shape(Color.TRANSPARENT).apply {
                setStroke(Math.round(markDp * density), SkRoles[SkRole.FILE_MARK])
            }
        return LayerDrawable(arrayOf(ripple, frame))
    }

    class Holder(
        place: View,
        val inner: LinearLayout,
        val markDp: Float,
        val name: TextView,
        val icon: ImageView,
        val description: TextView?,
        val picture: ImageView?,
    ) : RecyclerView.ViewHolder(place) {
        var loading: Job? = null
    }

    interface Listener {
        fun onOpenDirectory(directory: File)

        fun onTapFile(file: SkFileEntry)
    }

    companion object {
        private const val TYPE_ROW = 0
        private const val TYPE_COMPACT = 1
        private const val TYPE_TILE = 2
        private const val TYPE_LARGE_TILE = 3
        private const val TYPE_HEADING = 4

        private const val DIFF_MOST = 1500
        private val PAYLOAD_MARK = Any()
    }
}

/** The thin line under each entry and between two columns; the tiles have none. */
class SkFileDialogLines(
    private val look: () -> SkFileLook,
) : RecyclerView.ItemDecoration() {
    private val paint = Paint()

    override fun onDraw(
        canvas: Canvas,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val hasLines = !look().isTiles
        val adapter = parent.adapter as? SkFileDialogAdapter ?: return
        val spanCount = (parent.layoutManager as GridLayoutManager).spanCount
        val thick = max(1f, parent.resources.displayMetrics.density)
        paint.color = SkRoles[SkRole.FILE_ROW_LINE]
        for (index in 0..<parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (!hasLines && !(position >= 0 && adapter.isHeading(position))) {
                continue
            }
            val top = child.top + child.translationY
            val bottom = child.bottom + child.translationY
            canvas.drawRect(
                child.left.toFloat(),
                bottom - thick,
                child.right.toFloat(),
                bottom,
                paint,
            )
            val params = child.layoutParams as GridLayoutManager.LayoutParams
            if (params.spanIndex + params.spanSize < spanCount) {
                canvas.drawRect(
                    child.right - thick,
                    top,
                    child.right.toFloat(),
                    bottom,
                    paint,
                )
            }
        }
    }
}

/**
 * The scroll grip over the right edge of the list: a grip on a thin line. Only the grip is
 * dragged, every other touch goes through to the list. Nothing is drawn where everything fits.
 * The same grip as in SkScrollPane, for a list whose entries differ in height.
 */
@SuppressLint("ViewConstructor")
class SkFileDialogGrip(
    context: Context,
    private val list: RecyclerView,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    private var hasGrip = false
    private var gripHeight = 0f
    private var gripTop = 0f
    private var isDown = false
    private var isHeld = false
    private var downY = 0f
    private var heldAt = 0f
    private var heldPart = 0f

    init {
        list.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    invalidate()
                }
            },
        )
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
    }

    private fun px(value: Float): Float = value * density

    private fun measureGrip() {
        val more = list.computeVerticalScrollRange() - list.computeVerticalScrollExtent()
        hasGrip = isHeld || (more > 0 && (list.canScrollVertically(1) || list.canScrollVertically(-1)))
        gripHeight = min(px(72f), height / 3f)
        val part =
            when {
                isHeld -> heldPart
                more <= 0 -> 0f
                !list.canScrollVertically(1) -> 1f
                else -> (list.computeVerticalScrollOffset() / more.toFloat()).coerceIn(0f, 1f)
            }
        gripTop = part * (height - gripHeight)
    }

    override fun onDraw(canvas: Canvas) {
        measureGrip()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects =
                if (hasGrip) {
                    listOf(
                        Rect(
                            (width - px(20f)).toInt(),
                            (gripTop - px(10f)).toInt(),
                            width,
                            (gripTop + gripHeight + px(10f)).toInt(),
                        ),
                    )
                } else {
                    emptyList()
                }
        }
        if (!hasGrip) {
            return
        }
        val right = width - px(2f)
        val middle = right - px(3f)
        paint.color = SkRoles[SkRole.FILE_DIVIDER]
        canvas.drawRect(
            middle - px(0.625f),
            0f,
            middle + px(0.625f),
            height.toFloat(),
            paint,
        )
        val wide = px(if (isHeld) 8f else 6f)
        paint.color = SkRoles[SkRole.FILE_GRIP]
        box.set(right - wide, gripTop, right, gripTop + gripHeight)
        canvas.drawRoundRect(box, wide / 2, wide / 2, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                measureGrip()
                if (!hasGrip || event.x < width - px(20f) || event.y < gripTop - px(10f) ||
                    event.y > gripTop + gripHeight + px(10f)
                ) {
                    return false
                }
                isDown = true
                downY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isDown) {
                    return false
                }
                if (!isHeld) {
                    if (abs(event.y - downY) < px(4f)) {
                        return true
                    }
                    measureGrip()
                    // From here on, so that the grip does not jump.
                    heldAt = event.y - gripTop
                    isHeld = true
                }
                heldPart = ((event.y - heldAt) / max(1f, height - gripHeight)).coerceIn(0f, 1f)
                scrollToPart(heldPart)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDown = false
                isHeld = false
                invalidate()
            }
        }
        return true
    }

    private fun scrollToPart(part: Float) {
        val manager = list.layoutManager as GridLayoutManager
        val total = list.adapter?.itemCount ?: 0
        val shown = manager.findLastVisibleItemPosition() - manager.findFirstVisibleItemPosition()
        val more = total - max(0, shown)
        if (more <= 0) {
            return
        }
        list.stopScroll()
        if (part >= 1f) {
            list.scrollToPosition(total - 1)
        } else {
            manager.scrollToPositionWithOffset(Math.round(part * more), 0)
        }
    }
}

/** A frame that keeps the ratio of its width to its height. */
@SuppressLint("ViewConstructor")
private class SkRatioFrame(
    context: Context,
) : FrameLayout(context) {
    var ratio = 1f

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(width / ratio), MeasureSpec.EXACTLY),
        )
    }
}

/** The small pictures of the tiles: made off the main thread, and kept while the app runs. */
object SkFileThumbs {
    // Enough for a large tile on every screen.
    private const val PIXELS = 512

    private val cache =
        object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.byteCount / 1024
        }

    fun hasPicture(file: SkFileEntry): Boolean =
        file.kind == SkFileKind.PICTURE || file.kind == SkFileKind.VIDEO ||
            (file.kind == SkFileKind.PACKAGE && SkFileKinds.extension(file.name) == "apk")

    private fun key(file: SkFileEntry) = "${file.file.absolutePath}@${file.modified}"

    fun cached(file: SkFileEntry): Bitmap? = cache.get(key(file))

    /** Null when the file cannot be read as a picture: its icon stays then. */
    fun get(
        context: Context,
        file: SkFileEntry,
    ): Bitmap? =
        cached(file) ?: try {
            when (file.kind) {
                SkFileKind.PICTURE -> picture(file.file)
                SkFileKind.VIDEO -> frame(file.file)
                else -> icon(context, file.file)
            }?.also { cache.put(key(file), it) }
        } catch (e: Exception) {
            Timber.d(e, "no small picture")
            null
        } catch (e: OutOfMemoryError) {
            Timber.w(e, "no room for a small picture")
            null
        }

    private fun picture(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PIXELS) {
            sample *= 2
        }
        val bitmap =
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
        // A photo taken upright is stored lying down, with a note how to turn it.
        val degrees =
            try {
                ExifInterface(file.absolutePath).rotationDegrees
            } catch (_: IOException) {
                0
            }
        if (degrees == 0) {
            return bitmap
        }
        val turn = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
    }

    private fun frame(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val frame = retriever.frameAtTime ?: return null
            val scale = PIXELS / min(frame.width, frame.height).toFloat()
            return if (scale >= 1) {
                frame
            } else {
                frame.scale(Math.round(frame.width * scale), Math.round(frame.height * scale))
            }
        } finally {
            retriever.release()
        }
    }

    private fun icon(
        context: Context,
        file: File,
    ): Bitmap? {
        val packages = context.packageManager
        val info = packages.getPackageArchiveInfo(file.absolutePath, 0)?.applicationInfo ?: return null
        // Without the paths the icon would be looked for in an installed app.
        info.sourceDir = file.absolutePath
        info.publicSourceDir = file.absolutePath
        return info.loadIcon(packages).toBitmap(PIXELS / 2, PIXELS / 2)
    }
}
