// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * 白い熊 fork: the model of the one file dialog — what a directory holds, how it is ordered,
 * what a file is by its name, the storage volumes, the names and searches of the tags (ported,
 * see SkTagNames.kt), and what the dialog remembers. No views in this file.
 */

package com.ichi2.anki.shiroikuma.file

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.ichi2.anki.R
import com.ichi2.utils.Permissions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The uses whose look and last directory are remembered separately. */
enum class SkFileUse(
    val key: String,
) {
    DIRECTORY("directory"),
    OPEN_FILE("open"),
    OPEN_PICTURES("pictures"),
    SAVE("save"),
}

enum class SkFileLook(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
) {
    COLUMNS(R.string.sk_fd_look_columns, R.drawable.sk_ic_look_columns),
    ONE_COLUMN(R.string.sk_fd_look_one_column, R.drawable.sk_ic_look_list),
    COMPACT(R.string.sk_fd_look_compact, R.drawable.sk_ic_look_compact),
    TILES(R.string.sk_fd_look_tiles, R.drawable.sk_ic_look_tiles),
    LARGE_TILES(R.string.sk_fd_look_large_tiles, R.drawable.sk_ic_look_large_tiles),
    ;

    val isTiles: Boolean get() = this == TILES || this == LARGE_TILES
}

enum class SkFileOrder(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
) {
    NAME(R.string.sk_fd_order_name, R.drawable.sk_ic_order_name),
    NEWEST(R.string.sk_fd_order_newest, R.drawable.sk_ic_order_newest),
    LARGEST(R.string.sk_fd_order_largest, R.drawable.sk_ic_order_size),
    KIND(R.string.sk_fd_order_kind, R.drawable.sk_ic_order_kind),
}

enum class SkFileKind(
    @DrawableRes val iconRes: Int,
) {
    DIRECTORY(R.drawable.sk_ic_directory),
    PICTURE(R.drawable.sk_ic_picture),
    VIDEO(R.drawable.sk_ic_video),
    SOUND(R.drawable.sk_ic_sound),
    PACKAGE(R.drawable.sk_ic_package),
    ARCHIVE(R.drawable.sk_ic_archive),
    PDF(R.drawable.sk_ic_document),
    FONT(R.drawable.sk_ic_text),
    TEXT(R.drawable.sk_ic_text_file),
    OTHER(R.drawable.sk_ic_file),
}

data class SkFileEntry(
    val file: File,
    val isDirectory: Boolean,
    val name: String,
    val modified: Long,
    val size: Long,
    val kind: SkFileKind,
    val mime: String,
)

object SkFileKinds {
    /** What the import takes; a package whose ending was lost on the way counts as unknown. */
    val DECK_PACKAGES = listOf("application/apkg", "application/colpkg", "application/zip", "application/octet-stream")

    private val PICTURE = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
    private val VIDEO = setOf("mp4", "mkv", "webm", "3gp", "avi", "mov", "m4v")
    private val SOUND = setOf("mp3", "ogg", "oga", "opus", "wav", "flac", "m4a", "aac", "wma")
    private val PACKAGE = setOf("apk", "apkg", "colpkg", "apks", "xapk")
    private val ARCHIVE = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz")
    private val FONT = setOf("ttf", "otf", "woff", "woff2")
    private val TEXT = setOf("txt", "md", "org", "csv", "json", "xml", "html", "htm", "tsv")

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun kindOf(file: File): SkFileKind = if (file.isDirectory) SkFileKind.DIRECTORY else kindOf(file.name)

    /** What a file of this name is. */
    fun kindOf(name: String): SkFileKind =
        when (extension(name)) {
            in PICTURE -> SkFileKind.PICTURE
            in VIDEO -> SkFileKind.VIDEO
            in SOUND -> SkFileKind.SOUND
            in PACKAGE -> SkFileKind.PACKAGE
            in ARCHIVE -> SkFileKind.ARCHIVE
            "pdf" -> SkFileKind.PDF
            in FONT -> SkFileKind.FONT
            in TEXT -> SkFileKind.TEXT
            else -> SkFileKind.OTHER
        }

    fun mimeOf(file: File): String {
        if (file.isDirectory) return "inode/directory"
        val ext = extension(file.name)
        return when (kindOf(file)) {
            SkFileKind.PICTURE -> "image/" + if (ext == "jpg") "jpeg" else ext
            SkFileKind.VIDEO -> "video/$ext"
            SkFileKind.SOUND -> "audio/$ext"
            SkFileKind.PDF -> "application/pdf"
            SkFileKind.ARCHIVE -> if (ext == "zip") "application/zip" else "application/octet-stream"
            SkFileKind.TEXT -> "text/plain"
            SkFileKind.FONT -> "font/$ext"
            SkFileKind.PACKAGE -> if (ext == "apk") "application/vnd.android.package-archive" else "application/$ext"
            else ->
                android.webkit.MimeTypeMap
                    .getSingleton()
                    .getMimeTypeFromExtension(ext)
                    ?: "application/octet-stream"
        }
    }

    /** Whether a file of [mime] may be taken: a wildcard pattern of a whole kind, or an exact type. */
    fun accepts(
        mime: String,
        patterns: List<String>,
    ): Boolean {
        if (patterns.isEmpty() || "*/*" in patterns) return true
        return patterns.any { pattern ->
            if (pattern.endsWith("/*")) mime.startsWith(pattern.dropLast(1)) else mime == pattern
        }
    }
}

object SkFileListing {
    /** The entries of [dir], not ordered; null when it cannot be read. */
    fun list(
        dir: File,
        hidden: Boolean,
    ): List<SkFileEntry>? {
        val children = dir.listFiles() ?: return null
        return children
            .filter { hidden || !it.name.startsWith(".") }
            .map(::entryOf)
    }

    fun entryOf(file: File): SkFileEntry =
        SkFileEntry(
            file = file,
            isDirectory = file.isDirectory,
            name = file.name,
            modified = file.lastModified(),
            size = if (file.isDirectory) 0L else file.length(),
            kind = SkFileKinds.kindOf(file),
            mime = SkFileKinds.mimeOf(file),
        )

    fun comparatorOf(order: SkFileOrder): Comparator<SkFileEntry> {
        val byName = compareBy<SkFileEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val by =
            when (order) {
                SkFileOrder.NAME -> byName
                SkFileOrder.NEWEST -> compareByDescending<SkFileEntry> { it.modified }.then(byName)
                SkFileOrder.LARGEST -> compareByDescending<SkFileEntry> { it.size }.then(byName)
                SkFileOrder.KIND -> compareBy<SkFileEntry> { it.kind.ordinal }.then(byName)
            }
        return compareByDescending<SkFileEntry> { it.isDirectory }.then(by)
    }
}

/** A place in the places menu: a storage volume, with the directory that is its top. */
class SkFileVolume(
    val label: String,
    val root: File,
)

object SkFileStorage {
    fun volumes(context: Context): List<SkFileVolume> {
        val out = ArrayList<SkFileVolume>()
        out +=
            SkFileVolume(
                context.getString(R.string.sk_file_internal_storage),
                Environment.getExternalStorageDirectory(),
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = context.getSystemService(StorageManager::class.java)
            for (volume in manager.storageVolumes) {
                val dir = volume.directory ?: continue
                if (volume.isPrimary) continue
                out += SkFileVolume(volume.getDescription(context), dir)
            }
        } else {
            File("/storage")
                .listFiles()
                ?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" }
                ?.forEach { out += SkFileVolume(it.name, it) }
        }
        return out.distinctBy { it.root.absolutePath }
    }

    /** The volume that holds [file]: the one with the longest top that is above it. */
    fun volumeOf(
        context: Context,
        file: File,
    ): SkFileVolume? {
        val path = file.absolutePath
        return volumes(context)
            .filter { path == it.root.absolutePath || path.startsWith(it.root.absolutePath + "/") }
            .maxByOrNull { it.root.absolutePath.length }
    }

    /** Parts of [file] below its volume's top, for the breadcrumbs. */
    fun crumbsOf(
        volume: SkFileVolume,
        file: File,
    ): List<File> {
        val crumbs = ArrayList<File>()
        var current: File? = file
        while (current != null && current.absolutePath != volume.root.absolutePath) {
            crumbs.add(0, current)
            current = current.parentFile
        }
        return crumbs
    }
}

/** What the dialog remembers between uses: one setting for all, and some for each use. */
object SkFilePrefs {
    private const val NAME = "sk_file_dialog"
    const val MAX_USED_LAST = 6

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun order(context: Context): SkFileOrder = SkFileOrder.entries.getOrElse(prefs(context).getInt("order", 0)) { SkFileOrder.NAME }

    fun setOrder(
        context: Context,
        order: SkFileOrder,
    ) = prefs(context).edit().putInt("order", order.ordinal).apply()

    fun hidden(context: Context): Boolean = prefs(context).getBoolean("hidden", false)

    fun setHidden(
        context: Context,
        hidden: Boolean,
    ) = prefs(context).edit().putBoolean("hidden", hidden).apply()

    fun look(
        context: Context,
        use: SkFileUse,
    ): SkFileLook {
        val default = if (use == SkFileUse.OPEN_PICTURES) SkFileLook.TILES else SkFileLook.COLUMNS
        return SkFileLook.entries.getOrElse(
            prefs(context).getInt("look_" + use.key, default.ordinal),
        ) { default }
    }

    fun setLook(
        context: Context,
        use: SkFileUse,
        look: SkFileLook,
    ) = prefs(context).edit().putInt("look_" + use.key, look.ordinal).apply()

    fun lastDirectory(
        context: Context,
        use: SkFileUse,
    ): File? =
        prefs(context)
            .getString("dir_" + use.key, null)
            ?.let(::File)
            ?.takeIf { it.isDirectory }

    fun setLastDirectory(
        context: Context,
        use: SkFileUse,
        dir: File,
    ) {
        prefs(context).edit().putString("dir_" + use.key, dir.absolutePath).apply()
        val list = usedLast(context).filter { it.absolutePath != dir.absolutePath }
        // One more than the menu shows, for the open one is left out of it.
        val next = (listOf(dir) + list).take(MAX_USED_LAST + 1)
        prefs(context)
            .edit()
            .putString("used_last", next.joinToString("\n") { it.absolutePath })
            .apply()
    }

    /** The directories the dialog was finished in, the newest first; those gone are left out. */
    fun usedLast(context: Context): List<File> =
        prefs(context)
            .getString("used_last", "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotEmpty() }
            .map(::File)
            .filter { it.isDirectory }

    fun formatTime(epochMs: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))

    /** The size of a file, as "1.15 MB" — two decimals above bytes. */
    fun formatSize(bytes: Long): String {
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1000 && unit < units.size - 1) {
            value /= 1000
            unit++
        }
        return if (unit == 0) "$bytes B" else String.format(Locale.US, "%.2f %s", value, units[unit])
    }

    /** Whether all files access is declared and granted: the dialog works on any path only then. */
    fun hasAllFilesAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Permissions.canManageExternalStorage(context) &&
            Environment.isExternalStorageManager()
}
