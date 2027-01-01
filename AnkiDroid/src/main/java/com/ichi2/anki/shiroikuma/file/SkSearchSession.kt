// SPDX-License-Identifier: GPL-3.0-or-later

// Ported from 白い熊 書類管理 (filelist/SkSearchSession.kt); keep the two alike.
/*
 * 白い熊 fork: one search of a directory tree — walk once, filter many times.
 *
 * The stock search walked the whole tree anew for every query. Here the tree under the
 * directory is walked once per search and its names are kept in memory (a name and the
 * number of its directory — some 130 bytes a file; nothing is written anywhere); every
 * further key and chip filters that list. Results appear while the walk is still running.
 *
 * The query is read by SkTagQuery (a name, " -- " and tags; or one regular expression);
 * the filters narrow what it found: one kind of file, and codes, years, tags, "Untagged".
 */

package com.ichi2.anki.shiroikuma.file

import android.content.Context
import timber.log.Timber
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException

/** What is looked for: the text as typed, how it is read, and the chips that are on. */
data class SkSearchSpec(
    val query: String,
    val isRegex: Boolean,
    val chips: Set<String>,
)

/** The kinds of file a search can be narrowed to. */
enum class SkSearchKind {
    PICTURES,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    ARCHIVES,
    APPS,
    DIRECTORIES,
    OTHER,
    ;

    val chip: String
        get() = SkSearchChip.KIND + name

    companion object {
        private val APPS_ENDINGS = setOf("apk", "apks", "xapk", "apkm")
        private val DOCUMENT_ENDINGS =
            setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "epub", "mobi", "djvu")

        fun of(file: SkFileEntry): SkSearchKind {
            val ending = SkFileKinds.extension(file.name)
            return when (file.kind) {
                SkFileKind.DIRECTORY -> DIRECTORIES
                SkFileKind.PICTURE -> PICTURES
                SkFileKind.VIDEO -> VIDEOS
                SkFileKind.SOUND -> AUDIO
                // A deck package is a ZIP file
                SkFileKind.PACKAGE -> if (ending in APPS_ENDINGS) APPS else ARCHIVES
                SkFileKind.ARCHIVE -> ARCHIVES
                SkFileKind.PDF, SkFileKind.TEXT -> DOCUMENTS
                SkFileKind.FONT, SkFileKind.OTHER -> if (ending in DOCUMENT_ENDINGS) DOCUMENTS else OTHER
            }
        }
    }
}

/** The names of the chips, as they are kept in the search state. */
object SkSearchChip {
    const val KIND = "k:"
    const val TAG = "t:"
    const val UNTAGGED = "u"
}

/**
 * What the filters under the search field show: what was found, counted. The kinds are
 * counted before a kind is chosen (they are the shares of the bar); codes, years and tags
 * of what is left, the most used first.
 */
class SkSearchFacets(
    val found: Int,
    /** The names walked so far. */
    val total: Int,
    val isDone: Boolean,
    /** A query that cannot be read (a broken regular expression). */
    val error: String?,
    val kinds: List<Pair<SkSearchKind, Int>>,
    val codes: List<Pair<String, Int>>,
    val years: List<Pair<String, Int>>,
    val tags: List<Pair<String, Int>>,
    val untagged: Int,
)

/** The tags of all names under a directory, whatever is looked for: the most used first. */
class SkAllTags(
    val codes: List<Pair<String, Int>>,
    val years: List<Pair<String, Int>>,
    val words: List<Pair<String, Int>>,
    val isDone: Boolean,
)

/** Gets what was found so far, and whether that is all. */
typealias SkSearchSink = (files: List<SkFileEntry>, isDone: Boolean) -> Unit

class SkSearchSession(
    private val context: Context,
    val root: File,
    /** Names that begin with a dot, and what lies in such directories, are looked at too. */
    private val isHiddenShown: Boolean,
    // For the tag help of the file dialog; nothing is counted without it.
    private val onAllTags: ((SkAllTags) -> Unit)? = null,
    private val onFacets: (SkSearchFacets) -> Unit,
) : Closeable {
    private val lock = Any()

    // The walked tree, appended to by the walk under the lock.
    private val directories = ArrayList<File>()
    private val names = ArrayList<String>()
    private var parents = IntArray(1024)
    private var isWalkDone = false
    private var walkId = 0
    private val walker = Executors.newSingleThreadExecutor()
    private var walkFuture: Future<*>? = null

    // Everything below belongs to the filter thread.
    private val filter = Executors.newSingleThreadExecutor()

    @Volatile
    private var wanted = 0

    @Volatile
    private var isClosed = false
    private var running = -1
    private var seenWalk = 0
    private var spec: SkSearchSpec? = null
    private var sink: SkSearchSink? = null
    private var query: SkTagQuery? = null
    private var tagChips = emptyList<String>()
    private var kindChips = emptySet<String>()
    private var untaggedChip = false
    private var scanned = 0
    private val found = ArrayList<SkFileEntry>()
    private var counts = SkTagCounts()
    private var countedWalk = -1
    private var counted = 0
    private var isCountDone = false
    private var allCounts = SkTagCounts()
    private val kindCounts = IntArray(SkSearchKind.entries.size)
    private val items = HashMap<File, SkFileEntry>()

    init {
        startWalk()
    }

    /** Look for [spec] from now on; results go to [sink], on the filter thread. */
    fun setSpec(
        spec: SkSearchSpec,
        sink: SkSearchSink,
    ) {
        val id = ++wanted
        filter.execute {
            this.spec = spec
            this.sink = sink
            query = SkTagQuery.parse(spec.query, spec.isRegex, SkTagStore.tags(context))
            tagChips =
                spec.chips
                    .filter { it.startsWith(SkSearchChip.TAG) }
                    .map { SkTags.fold(it.substring(SkSearchChip.TAG.length)) }
            kindChips = spec.chips.filter { it.startsWith(SkSearchChip.KIND) }.toSet()
            untaggedChip = SkSearchChip.UNTAGGED in spec.chips
            restartFilter(id)
            advance()
        }
    }

    /** Stop sending results to [sink] (a newer one may have taken its place already). */
    fun detach(sink: SkSearchSink) {
        filter.execute {
            if (this.sink === sink) {
                this.sink = null
            }
        }
    }

    /** Walk the tree again: the files may have changed. */
    fun restart() {
        startWalk()
        val id = ++wanted
        filter.execute {
            items.clear()
            restartFilter(id)
            advance()
        }
    }

    override fun close() {
        isClosed = true
        synchronized(lock) {
            ++walkId
            walkFuture?.cancel(true)
        }
        walker.shutdownNow()
        filter.shutdownNow()
    }

    private fun startWalk() {
        val id: Int
        synchronized(lock) {
            walkFuture?.cancel(true)
            id = ++walkId
            directories.clear()
            names.clear()
            isWalkDone = false
        }
        walkFuture =
            walker.submit {
                try {
                    walk(id)
                } catch (e: Exception) {
                    Timber.w(e, "the search could not walk the whole tree")
                }
                synchronized(lock) {
                    if (id == walkId) {
                        isWalkDone = true
                    }
                }
                wake()
            }
    }

    /** Reads the tree one directory after another; links are not followed, for one may lead back up. */
    private fun walk(id: Int) {
        val pending = ArrayDeque<File>()
        pending += root
        var wokenAt = System.nanoTime()
        while (pending.isNotEmpty()) {
            val directory = pending.removeFirst()
            val children = directory.listFiles() ?: continue
            val shown = children.filter { isHiddenShown || !it.name.startsWith(".") }
            // Asked for outside the lock: the filter must not wait for the storage.
            pending += shown.filter { it.isDirectory && !Files.isSymbolicLink(it.toPath()) }
            synchronized(lock) {
                if (id != walkId || isClosed) {
                    return
                }
                val number = directories.size
                directories.add(directory)
                for (child in shown) {
                    if (names.size == parents.size) {
                        parents = parents.copyOf(parents.size * 2)
                    }
                    parents[names.size] = number
                    names.add(child.name)
                }
            }
            if (System.nanoTime() - wokenAt > WALK_INTERVAL_MILLIS * 1_000_000) {
                wokenAt = System.nanoTime()
                wake()
            }
        }
    }

    private fun wake() {
        if (!isClosed) {
            try {
                filter.execute { advance() }
            } catch (_: RejectedExecutionException) {
                // Closed in between.
            }
        }
    }

    private fun restartFilter(id: Int) {
        running = id
        scanned = 0
        found.clear()
        counts = SkTagCounts()
        kindCounts.fill(0)
    }

    // Filter the names that came since the last time, and hand over what there is.
    private fun advance() {
        val query = query ?: return
        // A newer search is waiting: it starts over anyway.
        if (running != wanted) {
            return
        }
        val newNames: List<String>
        val newParents: IntArray
        val allDirectories: List<File>
        val isDone: Boolean
        synchronized(lock) {
            if (seenWalk != walkId) {
                // The tree is being walked again: what was found belongs to the old walk.
                seenWalk = walkId
                scanned = 0
                found.clear()
                counts = SkTagCounts()
                kindCounts.fill(0)
            }
            newNames = names.subList(scanned, names.size).toList()
            newParents = parents.copyOfRange(scanned, names.size)
            allDirectories = directories.toList()
            isDone = isWalkDone
        }
        for (index in newNames.indices) {
            if (index and 0x3FF == 0 && (running != wanted || isClosed)) {
                return
            }
            val name = newNames[index]
            if (!query.matchesName(name)) {
                continue
            }
            val facts = SkNameFacts(name)
            if (untaggedChip && facts.parts.tags.isNotEmpty()) {
                continue
            }
            if (!tagChips.all { facts.hasTag(it) }) {
                continue
            }
            val path = File(allDirectories[newParents[index]], name)
            val file =
                items[path] ?: try {
                    SkFileListing.entryOf(path).also { items[path] = it }
                } catch (_: SecurityException) {
                    continue
                }
            val kind = SkSearchKind.of(file)
            // Counted before the kind narrows: the shares of the kinds.
            ++kindCounts[kind.ordinal]
            if (kindChips.isNotEmpty() && kind.chip !in kindChips) {
                continue
            }
            found += file
            counts.add(facts.parts, true)
        }
        scanned += newNames.size
        if (isClosed || running != wanted) {
            return
        }
        val files = found.toList()
        sink?.invoke(files, isDone)
        onFacets(
            SkSearchFacets(
                files.size,
                scanned,
                isDone,
                query.error,
                SkSearchKind.entries.map { it to kindCounts[it.ordinal] }.filter { it.second > 0 },
                SkTagCounts.sorted(counts.codes),
                SkTagCounts.sorted(counts.years),
                SkTagCounts.sorted(counts.words),
                counts.untagged,
            ),
        )
        countAllTags()
    }

    private fun countAllTags() {
        val onAllTags = onAllTags ?: return
        val newNames: List<String>
        synchronized(lock) {
            if (countedWalk != walkId) {
                countedWalk = walkId
                counted = 0
                isCountDone = false
                allCounts = SkTagCounts()
            }
            if (isCountDone) {
                return
            }
            newNames = names.subList(counted, names.size).toList()
            isCountDone = isWalkDone
        }
        counted += newNames.size
        for (name in newNames) {
            if (name.contains(SkTags.SEPARATOR)) {
                allCounts.add(SkTagName.split(name), true)
            }
        }
        onAllTags(
            SkAllTags(
                SkTagCounts.sorted(allCounts.codes),
                SkTagCounts.sorted(allCounts.years),
                SkTagCounts.sorted(allCounts.words),
                isCountDone,
            ),
        )
    }

    companion object {
        private const val WALK_INTERVAL_MILLIS = 400L
    }
}
