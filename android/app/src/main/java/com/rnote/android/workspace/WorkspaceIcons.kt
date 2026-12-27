package com.rnote.android.workspace

/**
 * The 51 icons the desktop app offers for a workspace, in the order of its picker
 * (crates/rnote-ui WORKSPACELISTENTRY_ICONS_LIST), and the conversion of old web icon names.
 */
object WorkspaceIcons {
    val ALL: List<String> = listOf(
        "bandaid", "bank", "bookmark", "book", "bread", "calendar", "camera", "chip", "clock", "code",
        "compose", "crop", "dictionary", "document", "drinks", "flag", "folder", "footprints", "gamepad", "gear",
        "globe", "hammer", "heart", "hourglass", "key", "language", "library", "lightbulb", "math", "meeting",
        "money", "musicnote", "nature", "open-book", "paintbrush", "pencilandpaper", "people", "person", "projector", "science",
        "scratchpad", "shapes", "shopping", "speechbubble", "speedometer", "star", "terminal", "text", "travel", "weather",
        "weight",
    )

    private val ALL_SET = ALL.toSet()

    // Names of notebooks saved by an older web build. Each one has a sensible desktop icon.
    private val OLD_NAMES: Map<String, String> = mapOf(
        "folder" to "folder", "document" to "document", "book" to "book", "bookmark" to "bookmark", "star" to "star",
        "heart" to "heart", "home" to "folder", "work" to "bank", "school" to "open-book", "science" to "science",
        "math" to "math", "language" to "language", "music" to "musicnote", "art" to "paintbrush", "camera" to "camera",
        "video" to "projector", "image" to "camera", "drawing" to "paintbrush", "writing" to "compose",
        "reading" to "open-book", "recipe" to "drinks", "shopping" to "shopping", "travel" to "travel",
        "flight" to "travel", "car" to "speedometer", "bike" to "footprints", "map" to "globe", "compass" to "globe",
        "globe" to "globe", "flag" to "flag", "calendar" to "calendar", "clock" to "clock", "alarm" to "hourglass",
        "task" to "shapes", "check" to "shapes", "note" to "scratchpad", "memo" to "scratchpad", "library" to "library",
        "code" to "code", "terminal" to "terminal", "database" to "chip", "cloud" to "weather", "download" to "bank",
        "upload" to "bank", "lock" to "key", "key" to "key", "settings" to "gear", "tool" to "hammer",
        "lightbulb" to "lightbulb", "ideas" to "lightbulb", "chat" to "speechbubble",
    )

    /** The icon key to store: a desktop key stays, an old web name becomes its closest icon, else `folder`. */
    fun toNotebookIcon(icon: String?): String {
        if (icon != null && icon in ALL_SET) return icon
        if (icon != null) OLD_NAMES[icon]?.let { return it }
        val bare = icon?.removePrefix("workspacelistentryicon-")?.removeSuffix("-symbolic")
        if (bare != null && bare in ALL_SET) return bare
        return "folder"
    }

    /** A colour as `#rrggbb`; anything else becomes the default. */
    fun cleanColor(color: String?): String =
        WorkspaceDefaults.COLOR.let { default ->
            val trimmed = color?.trim()?.lowercase() ?: return default
            if (Regex("^#[0-9a-f]{6}$").matches(trimmed)) return trimmed
            if (Regex("^#[0-9a-f]{3}$").matches(trimmed)) {
                return "#" + trimmed.drop(1).map { "$it$it" }.joinToString("")
            }
            default
        }
}
