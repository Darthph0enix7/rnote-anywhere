package com.rnote.android.canvas

/** What the pen and the system sent lately, for finding problems with a tablet. Only for the main thread. */
object PenLog {
    private const val SIZE = 600
    private val lines = ArrayDeque<String>()

    val text get() = lines.joinToString("\n")

    fun add(line: String) {
        lines.addLast(line)
        if (lines.size > SIZE) lines.removeFirst()
    }
}
