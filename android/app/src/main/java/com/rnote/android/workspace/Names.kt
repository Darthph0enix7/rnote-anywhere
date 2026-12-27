package com.rnote.android.workspace

/** File name rules, natural order and unique names. The same rules as web/src/workspace/tree.ts. */
object Names {
    const val NOTE_EXTENSION = ".rnote"
    /** The hidden folder a workspace's trash lives in. Never listed, never a notebook name. */
    const val TRASH_SEGMENT = ".trash"
    private const val TEMP_PREFIX = ".rnote-tmp-"
    internal const val ORIGIN_SUFFIX = ".origin.json"

    private val WINDOWS_RESERVED = setOf(
        "con", "prn", "aux", "nul",
        "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
        "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9",
    )

    /** True for the names the app keeps for its own bookkeeping: hidden, never shown. */
    fun isInternal(name: String): Boolean = name.startsWith(".") || name.endsWith(ORIGIN_SUFFIX)

    /** True for names a user entry may not take because the app uses them. */
    fun isReservedName(name: String): Boolean =
        name == TRASH_SEGMENT || name.startsWith(TEMP_PREFIX) || name.startsWith(".rnote-trash-")

    /**
     * Checks a name. The rules are the strictest of the file systems the app writes to: no empty
     * names, no leading or trailing space, no control characters, no path separators or the
     * Windows-only reserved characters, not "." or "..", no trailing dot, not a Windows device
     * name, 160 characters at most and 255 bytes in UTF-8.
     */
    fun checkName(name: String): String {
        if (name.isEmpty()) fail(ErrorCode.INVALID_NAME, "A name is required.")
        if (name.trim() != name) fail(ErrorCode.INVALID_NAME, "A name can not start or end with a space.")
        if (name.any { it.code <= 0x1f || it.code == 0x7f }) fail(ErrorCode.INVALID_NAME, "A name can not contain control characters.")
        if (name.any { it in "/\\:*?\"<>|" }) fail(ErrorCode.INVALID_NAME, "A name can not contain any of / \\ : * ? \" < > |.")
        if (name == "." || name == "..") fail(ErrorCode.INVALID_NAME, "The names \".\" and \"..\" can not be used.")
        if (name.endsWith(".")) fail(ErrorCode.INVALID_NAME, "A name can not end with a dot.")
        if (name.length > 160) fail(ErrorCode.INVALID_NAME, "A name can have at most 160 characters.")
        if (name.toByteArray(Charsets.UTF_8).size > 255) fail(ErrorCode.INVALID_NAME, "A name is too long for the file system.")
        val stem = name.substringBefore('.').lowercase()
        if (stem in WINDOWS_RESERVED) fail(ErrorCode.RESERVED_NAME, "\"$name\" is a name Windows reserves and can not be used.")
        if (isReservedName(name)) fail(ErrorCode.RESERVED_NAME, "\"$name\" is a name the app keeps for its own files.")
        return name
    }

    /** True when two names would be the same entry on a file system ignoring case. */
    fun sameName(a: String, b: String): Boolean = a.lowercase() == b.lowercase()

    /** The kind a file name is listed as. */
    fun noteKind(name: String): EntryKind = if (name.lowercase().endsWith(NOTE_EXTENSION)) EntryKind.NOTE else EntryKind.OTHER

    /** The part of a name before the last dot, and the dot with the rest. */
    fun splitExtension(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return name to ""
        return name.substring(0, dot) to name.substring(dot)
    }

    /** A note name with exactly one `.rnote` at the end. */
    fun withNoteExtension(name: String): String =
        if (name.lowercase().endsWith(NOTE_EXTENSION)) name else name + NOTE_EXTENSION

    /** Whether a file that is not a note can be imported. */
    fun isImportable(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot < 0) return false
        return name.substring(dot + 1).lowercase() in setOf("pdf", "xopp", "svg", "png", "jpg", "jpeg", "txt")
    }

    /**
     * The name an entry gets when the user renames it. A forgotten extension is added again,
     * because a note without it would vanish from the notebook.
     */
    fun renamedTo(entry: EntryInfo, typed: String): String = when (entry.kind) {
        EntryKind.FOLDER -> typed
        EntryKind.NOTE -> withNoteExtension(typed)
        EntryKind.OTHER -> {
            val (_, extension) = splitExtension(entry.name)
            if (isImportable(typed) || typed.lowercase().endsWith(extension.lowercase())) typed else typed + extension
        }
    }

    /** The name a removed entry gets in the trash: its own when free there, else the next duplicate name. */
    fun trashName(name: String, taken: (String) -> Boolean): String = if (taken(name)) duplicateName(name, taken) else name

    /**
     * The name a duplicate gets: `note.rnote` becomes `note - 1.rnote`, then `note - 2.rnote`.
     * A duplicate suffix the source already has is replaced.
     */
    fun duplicateName(name: String, taken: (String) -> Boolean): String {
        val (stem, extension) = splitExtension(name)
        val base = Regex("\\s-\\s\\d+$").replace(stem, "")
        val match = Regex("^(.*)\\s-\\s(\\d+)$").find(stem)
        var start = 1
        if (match != null && match.groupValues[1] == base) start = match.groupValues[2].toIntOrNull()?.plus(1) ?: 1
        for (i in start until 1_000_000) {
            val candidate = "$base - $i$extension"
            if (!taken(candidate)) return candidate
        }
        fail(ErrorCode.NAME_TAKEN, "Could not find a free name for \"$name\".")
    }

    /** A free note name for a new note: `note.rnote`, then `note - 1.rnote`, `note - 2.rnote`. */
    fun uniqueNoteName(taken: (String) -> Boolean, preferred: String = "note"): String {
        val base = checkName(withNoteExtension(preferred))
        if (!taken(base)) return base
        val (stem, extension) = splitExtension(base)
        for (i in 1 until 1_000_000) {
            val candidate = "$stem - $i$extension"
            if (!taken(candidate)) return candidate
        }
        fail(ErrorCode.NAME_TAKEN, "Could not find a free name for a new note.")
    }

    /** A name no new temporary file has: `.rnote-tmp-` and a random UUID like the web store. */
    fun tempName(): String = TEMP_PREFIX + java.util.UUID.randomUUID()

    /**
     * A temporary name for a rename that only changes the case, on a file system that keeps names
     * ignoring case: the same name with a small tail no case-insensitive file system equates with
     * it. Its caller looks for it again by its original name when the second step fails.
     */
    fun caseTempName(name: String): String = "$name~rn-tmp"

    /** The name of the hidden file that records where a trashed entry came from. */
    fun originName(entryName: String): String = "$entryName$ORIGIN_SUFFIX"

    /**
     * The visible name an existing file gets while a new one takes its place ([Tree.replaceFile]).
     * Not hidden: a provider or a crash that leaves it behind leaves it where the user can see it.
     */
    fun backupName(name: String): String = "$name~rn-backup"

    /** The suffix of the file that records where a trashed entry came from. */
    fun originSuffix(): String = ORIGIN_SUFFIX

    /**
     * Natural order: runs of digits compare by their value, so "note 2" comes before "note 10".
     * Text compares ignoring case first, then by code points, so the order is the same on every
     * machine.
     */
    fun naturalCompare(a: String, b: String): Int {
        val left = tokenize(a)
        val right = tokenize(b)
        val common = minOf(left.size, right.size)
        for (i in 0 until common) {
            val x = left[i]
            val y = right[i]
            if (x is Long && y is Long) {
                if (x != y) return if (x < y) -1 else 1
                continue
            }
            if (x is Long) return -1
            if (y is Long) return 1
            val order = compareText(x as String, y as String)
            if (order != 0) return order
        }
        if (left.size != right.size) return if (left.size < right.size) -1 else 1
        return when {
            a == b -> 0
            a < b -> -1
            else -> 1
        }
    }

    private fun tokenize(value: String): List<Any> {
        val parts = ArrayList<Any>()
        var last = 0
        var i = 0
        while (i < value.length) {
            if (value[i] in '0'..'9') {
                val start = i
                while (i < value.length && value[i] in '0'..'9') i++
                if (start > last) parts.add(value.substring(last, start))
                val digits = value.substring(start, i)
                // Very long digit runs compare as text so they never lose precision.
                parts.add(if (digits.length > 15) digits else digits.toLong())
                last = i
            } else {
                i++
            }
        }
        if (last < value.length) parts.add(value.substring(last))
        return parts
    }

    private fun compareText(a: String, b: String): Int {
        if (a == b) return 0
        val lower = a.lowercase()
        val other = b.lowercase()
        if (lower != other) {
            if (lower < other) return -1
            if (lower > other) return 1
        }
        return when {
            a < b -> -1
            a > b -> 1
            else -> 0
        }
    }

    /** Sorts entries: folders first, then notes, then other files, natural order within a group. */
    fun sortEntries(entries: List<EntryInfo>): List<EntryInfo> = entries.sortedWith { a, b ->
        if (a.kind != b.kind) return@sortedWith a.kind.ordinal - b.kind.ordinal
        val order = naturalCompare(a.name, b.name)
        if (order != 0) return@sortedWith order
        when {
            a.name < b.name -> -1
            a.name > b.name -> 1
            else -> 0
        }
    }
}
