package com.rnote.android.ui.notebooks

import androidx.compose.runtime.Immutable

// Pure helpers for the notebook browser, the same as `web/src/ui/notebooks/notebook-model.ts`,
// `workspace/tree.ts` and `ui/platform.ts`: the faces of a book, the two letters shown on it,
// the split of a name for shortening in the middle, and the file kinds.

/** The luminance threshold of the desktop: rnote-compose/src/color.rs FG_LUMINANCE_THRESHOLD. */
const val FG_LUMINANCE_THRESHOLD = 0.7f

/** A colour parsed from `#rrggbb` (or `#rgb`) as 0..1 channels; anything else is the default workspace blue. */
fun hexToRgb(hex: String): FloatArray {
    val m = HEX_COLOR.find(hex.trim()) ?: return floatArrayOf(0x35 / 255f, 0x84 / 255f, 0xE4 / 255f)
    var s = m.groupValues[1]
    if (s.length == 3) s = "${s[0]}${s[0]}${s[1]}${s[1]}${s[2]}${s[2]}"
    val n = s.toLong(16)
    return floatArrayOf(((n shr 16) and 255L).toFloat() / 255f, ((n shr 8) and 255L).toFloat() / 255f, (n and 255L).toFloat() / 255f)
}

private val HEX_COLOR = Regex("^#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})$")

/** A colour as `#rrggbb`. */
fun rgbToHex(r: Float, g: Float, b: Float): String {
    fun h(v: Float) = (v.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return "#" + h(r) + h(g) + h(b)
}

/** Luma as the desktop computes it: 0.2126 r + 0.7152 g + 0.0722 b. */
fun luma(hex: String): Float {
    val c = hexToRgb(hex)
    return 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]
}

/** True when the notebook colour is light enough for dark text (desktop: luma >= 0.7). */
fun isLightNotebook(hex: String): Boolean = luma(hex) >= FG_LUMINANCE_THRESHOLD

/** True for dark letters on a light book, false for light letters on a dark one (libadwaita light_1 / dark_5). */
fun bookUsesDarkText(hex: String): Boolean = isLightNotebook(hex)

/** The gradient stops and spine of one book face (the desktop's `.workspacerow`). */
@Immutable
class BookColors(hex: String) {
    private val c = hexToRgb(hex)

    /** The lighter top of the face. */
    val top: FloatArray = mix(c, 0.20f)
    val mid: FloatArray = mix(c, 0.10f)
    val low: FloatArray = mix(c, 0.05f)
    val base: FloatArray = c

    /** The darker left spine. */
    val spine: FloatArray = shade(c, 0.8f)

    private fun mix(from: FloatArray, f: Float) = floatArrayOf(
        from[0] + (1f - from[0]) * f,
        from[1] + (1f - from[1]) * f,
        from[2] + (1f - from[2]) * f,
    )

    /** GTK shade(): multiply the HSL lightness by f, keeping hue and saturation. */
    private fun shade(from: FloatArray, f: Float): FloatArray {
        val max = maxOf(from[0], from[1], from[2])
        val min = minOf(from[0], from[1], from[2])
        val l = (max + min) / 2f
        val d = max - min
        if (d == 0f) return floatArrayOf(l * f, l * f, l * f)
        val s = d / (1f - kotlin.math.abs(2f * l - 1f))
        var h = when {
            max == from[0] -> ((from[1] - from[2]) / d) % 6f
            max == from[1] -> (from[2] - from[0]) / d + 2f
            else -> (from[0] - from[1]) / d + 4f
        }
        h = ((h * 60f) + 360f) % 360f
        val nl = (l * f).coerceIn(0f, 1f)
        val cc = (1f - kotlin.math.abs(2f * nl - 1f)) * s
        val x = cc * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
        val m = nl - cc / 2f
        val seg = (h / 60f).toInt() % 6
        val (r1, g1, b1) = when (seg) {
            0 -> Triple(cc, x, 0f)
            1 -> Triple(x, cc, 0f)
            2 -> Triple(0f, cc, x)
            3 -> Triple(0f, x, cc)
            4 -> Triple(x, 0f, cc)
            else -> Triple(cc, 0f, x)
        }
        return floatArrayOf(r1 + m, g1 + m, b1 + m)
    }
}

/**
 * The first two letters of a name, as the desktop shows on a book: the first two grapheme
 * clusters. The JVM has no grapheme segmenter, so a cluster is a base code point plus its
 * combining marks, variation selectors, pictograph modifiers and zero-width joiners.
 */
fun firstTwoLetters(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "•"
    val out = StringBuilder()
    var i = 0
    var clusters = 0
    while (i < text.length && clusters < 2) {
        val cp = text.codePointAt(i)
        out.appendCodePoint(cp)
        i += Character.charCount(cp)
        while (i < text.length && isExtend(text.codePointAt(i))) {
            val e = text.codePointAt(i)
            out.appendCodePoint(e)
            i += Character.charCount(e)
        }
        clusters += 1
    }
    return out.toString().ifEmpty { "•" }
}

private fun isExtend(cp: Int): Boolean {
    val type = Character.getType(cp)
    return type == Character.NON_SPACING_MARK.toInt() ||
        type == Character.COMBINING_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt() ||
        cp in 0xFE00..0xFE0F ||
        cp in 0x1F3FB..0x1F3FF ||
        cp == 0x200D
}

/** The two parts of a name shortened in the middle. */
@Immutable
data class SplitName(val head: String, val tail: String)

/**
 * Splits a name so it can be shortened in the middle, as `splitForMiddle` of the web app.
 * The head keeps the start of the name and gives way first; the tail keeps a useful end:
 * for a file, the extension and the tokens before it ("… 30_ST8_Di_1830.pdf"), otherwise
 * the last part after an underscore, dash or space. head + tail is always the exact name.
 */
fun splitForMiddle(name: String): SplitName {
    val length = name.codePointCount(0, name.length)
    if (length <= 8) return SplitName(name, "")
    val dot = name.lastIndexOf('.')
    val hasExt = dot > 0 && dot < name.length - 1
    val stem = if (hasExt) name.substring(0, dot) else name
    val ext = if (hasExt) name.substring(dot) else ""
    val tailMax = maxOf(4, minOf(24, length / 2))
    val tailStemMax = tailMax - ext.length
    var tailStem = ""
    val tokens = splitTokens(stem)
    if (hasExt) {
        for (i in tokens.size - 1 downTo 0) {
            val candidate = tokens[i] + tailStem
            if (candidate.length > tailStemMax || candidate.trim().isEmpty()) break
            tailStem = candidate
        }
        // The head must keep at least half of the stem where possible.
        if (stem.codePointCount(0, stem.length) - tailStem.codePointCount(0, tailStem.length) < 3) {
            val chars = stem.codePoints().toArray()
            val keep = minOf(6, chars.size)
            tailStem = String(chars, chars.size - keep, keep)
        }
    } else {
        for (i in tokens.size - 1 downTo 1) {
            if (tailStem.length >= tailStemMax) break
            val candidate = tokens[i].trim()
            if (tailStem.length + candidate.length + 1 > tailStemMax) break
            tailStem = if (tailStem.isNotEmpty()) tokens[i] + tailStem else candidate
        }
        if (tailStem.isEmpty()) {
            val chars = stem.codePoints().toArray()
            val keep = maxOf(3, minOf(6, chars.size / 3))
            tailStem = String(chars, chars.size - keep, keep)
        }
    }
    val tail = tailStem + ext
    return SplitName(name.substring(0, name.length - tail.length), tail)
}

/** The tokens of `/(?<=[_\-\s.])/`: every token ends right after an underscore, dash, space or dot. */
private fun splitTokens(s: String): List<String> {
    val out = ArrayList<String>()
    var start = 0
    for (i in s.indices) {
        val ch = s[i]
        if (ch == '_' || ch == '-' || ch == '.' || ch.isWhitespace()) {
            out.add(s.substring(start, i + 1))
            start = i + 1
        }
    }
    if (start < s.length) out.add(s.substring(start))
    if (out.isEmpty()) out.add(s)
    return out
}

/** True when `name` in this folder is the note open in the active tab. */
fun isOpenNote(open: NotebooksNoteRef?, workspace: String?, segments: List<String>, name: String): Boolean {
    if (open == null || workspace == null) return false
    if (open.workspace != workspace || open.name != name) return false
    return open.segments == segments
}

/** The directory shown in small text under the notebook name: `./` at the root, `./a/b` inside. */
fun folderPath(segments: List<String>): String =
    if (segments.isEmpty()) "./" else "./" + segments.joinToString("/")

/** The kind of icon a file gets, after `mimeFor` of the web app. */
enum class MimeKind { Folder, Note, Pdf, Image, Text, Other }

fun mimeFor(entry: NotebooksEntry): MimeKind {
    if (entry.kind == NotebooksEntryKind.Folder) return MimeKind.Folder
    val n = entry.name.lowercase()
    return when {
        n.endsWith(".rnote") -> MimeKind.Note
        n.endsWith(".pdf") -> MimeKind.Pdf
        n.endsWith(".svg") || n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") -> MimeKind.Image
        n.endsWith(".txt") -> MimeKind.Text
        else -> MimeKind.Other
    }
}

/** Whether a file that is not a note can be opened (the same list as desktop). */
fun isImportable(name: String): Boolean = IMPORTABLE.containsMatchIn(name)
private val IMPORTABLE = Regex("\\.(pdf|xopp|svg|png|jpe?g|txt)$", RegexOption.IGNORE_CASE)

/** Whether an entry is shown: folders and notes always, other files only when they can be opened. */
fun isListed(entry: NotebooksEntry): Boolean = entry.kind != NotebooksEntryKind.Other || isImportable(entry.name)

/** The part of a name before the last dot, and the dot with the rest. */
fun splitExtension(name: String): Pair<String, String> {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return name to ""
    return name.substring(0, dot) to name.substring(dot)
}

/** A note name with exactly one `.rnote` at the end. */
fun withNoteExtension(name: String): String =
    if (name.lowercase().endsWith(".rnote")) name else "$name.rnote"

/**
 * The name an entry gets when the user renames it. A forgotten extension is added again,
 * because a note without it would vanish from the notebook.
 */
fun renamedTo(entry: NotebooksEntry, typed: String): String {
    if (entry.kind == NotebooksEntryKind.Folder) return typed
    if (entry.kind == NotebooksEntryKind.Note) return withNoteExtension(typed)
    val known = isImportable(typed)
    val (_, extension) = splitExtension(entry.name)
    return if (known || typed.lowercase().endsWith(extension.lowercase())) typed else typed + extension
}

/** Plain words for a size in bytes, as `formatBytes` of the web app. */
fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("kB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.size - 1) {
        value /= 1024
        unit += 1
    }
    val text = if (value < 10) String.format(java.util.Locale.US, "%.1f", value) else Math.round(value).toString()
    return "$text ${units[unit]}"
}

/** The 51 desktop icons in the order of the desktop picker (crates/rnote-ui WORKSPACELISTENTRY_ICONS_LIST). */
val NOTEBOOK_ICON_KEYS: List<String> = listOf(
    "bandaid", "bank", "bookmark", "book", "bread", "calendar", "camera", "chip", "clock", "code",
    "compose", "crop", "dictionary", "document", "drinks", "flag", "folder", "footprints", "gamepad", "gear",
    "globe", "hammer", "heart", "hourglass", "key", "language", "library", "lightbulb", "math", "meeting",
    "money", "musicnote", "nature", "open-book", "paintbrush", "pencilandpaper", "people", "person", "projector",
    "science", "scratchpad", "shapes", "shopping", "speechbubble", "speedometer", "star", "terminal", "text",
    "travel", "weather", "weight",
)

/** Display names as on the desktop picker. */
val NOTEBOOK_ICON_NAMES: Map<String, String> = mapOf(
    "bandaid" to "Band-Aid", "bank" to "Bank", "bookmark" to "Bookmark", "book" to "Book", "bread" to "Bread",
    "calendar" to "Calendar", "camera" to "Camera", "chip" to "Chip", "clock" to "Clock", "code" to "Code",
    "compose" to "Compose", "crop" to "Crop", "dictionary" to "Dictionary", "document" to "Document",
    "drinks" to "Drinks", "flag" to "Flag", "folder" to "Folder", "footprints" to "Footprints",
    "gamepad" to "Gamepad", "gear" to "Gear", "globe" to "Globe", "hammer" to "Hammer", "heart" to "Heart",
    "hourglass" to "Hourglass", "key" to "Key", "language" to "Language", "library" to "Library",
    "lightbulb" to "Lightbulb", "math" to "Mathematics", "meeting" to "Meeting", "money" to "Money",
    "musicnote" to "Musical Note", "nature" to "Nature", "open-book" to "Open Book", "paintbrush" to "Paintbrush",
    "pencilandpaper" to "Pencil and Paper", "people" to "People", "person" to "Person", "projector" to "Projector",
    "science" to "Science", "scratchpad" to "Scratchpad", "shapes" to "Shapes", "shopping" to "Shopping",
    "speechbubble" to "Speech Bubble", "speedometer" to "Speedometer", "star" to "Star", "terminal" to "Terminal",
    "text" to "Text", "travel" to "Travel", "weather" to "Weather", "weight" to "Weight",
)

/** The colour a new workspace gets: GNOME blue 4, the desktop's default. */
const val DEFAULT_WORKSPACE_COLOR = "#3584e4"

/** The icon a new workspace gets: the folder. */
const val DEFAULT_WORKSPACE_ICON = "folder"

/** The icon name in the icon set: `workspacelistentryicon-<key>`. */
fun desktopIconName(key: String): String = "workspacelistentryicon-$key"

/** A stored icon name to a desktop key; an unknown one becomes `folder`. */
fun toNotebookIcon(icon: String?): String {
    if (icon != null && icon in NOTEBOOK_ICON_KEYS) return icon
    if (icon != null) OLD_ICON_NAMES[icon]?.let { return it }
    val bare = icon?.removePrefix("workspacelistentryicon-")?.removeSuffix("-symbolic")
    if (bare != null && bare in NOTEBOOK_ICON_KEYS) return bare
    return "folder"
}

/** Names of notebooks saved by an older web build, each mapped to its closest desktop icon. */
private val OLD_ICON_NAMES: Map<String, String> = mapOf(
    "home" to "folder", "work" to "bank", "school" to "open-book", "music" to "musicnote", "art" to "paintbrush",
    "video" to "projector", "image" to "camera", "drawing" to "paintbrush", "writing" to "compose",
    "reading" to "open-book", "recipe" to "drinks", "flight" to "travel", "car" to "speedometer",
    "bike" to "footprints", "map" to "globe", "compass" to "globe", "alarm" to "hourglass", "task" to "shapes",
    "check" to "shapes", "note" to "scratchpad", "memo" to "scratchpad", "database" to "chip", "cloud" to "weather",
    "download" to "bank", "upload" to "bank", "lock" to "key", "settings" to "gear", "tool" to "hammer",
    "ideas" to "lightbulb", "chat" to "speechbubble",
)

/** The icon name of a workspace, robust to old names. */
fun workspaceIconName(icon: String?): String = desktopIconName(toNotebookIcon(icon))

/** The text of the removal preview: a private workspace lists what goes with it. */
fun removalText(workspace: NotebooksWorkspace, preview: NotebooksDeletionPreview): String =
    if (workspace.kind == NotebooksKind.Private) {
        "This removes \"${workspace.name}\" and its ${plural(preview.notes, "note")}, ${plural(preview.folders, "folder")} and ${plural(preview.others, "other file")}. This cannot be undone."
    } else {
        removalTextWithoutPreview(workspace)
    }

/** The removal text of a folder workspace, or of a private one whose count could not be read. */
fun removalTextWithoutPreview(workspace: NotebooksWorkspace): String =
    if (workspace.kind == NotebooksKind.Private) {
        "This removes \"${workspace.name}\" and its notes and folders. This cannot be undone."
    } else {
        "This removes \"${workspace.name}\" from the list. The folder on the device stays as it is."
    }

private fun plural(count: Int, word: String): String = if (count == 1) "1 $word" else "$count ${word}s"

/**
 * The count of a workspace's content when it could not be read. It is not 0: a workspace
 * whose content is unknown is treated as not empty, so its folder can never be changed by
 * accident.
 */
const val ContentCountUnknown = -1

/** Why a private workspace can not switch to a folder, or empty when it may. */
fun directoryReason(kind: NotebooksKind, empty: Boolean, count: Int, chooseError: String): String {
    if (chooseError.isNotEmpty()) return chooseError
    if (kind == NotebooksKind.Private && !empty) {
        if (count < 0) return "A workspace can only be moved to a folder while it is empty."
        val items = if (count == 1) "1 item" else "$count items"
        return "This workspace has $items in it. A workspace can only be moved to a folder while it is empty."
    }
    return ""
}
