package com.rnote.android.canvas

import android.text.Editable
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import java.text.BreakIterator

private fun characters(text: String): List<String> {
    val breaks = BreakIterator.getCharacterInstance()
    breaks.setText(text)
    val out = ArrayList<String>()
    var from = 0
    while (true) {
        val to = breaks.next()
        if (to == BreakIterator.DONE) return out
        out += text.substring(from, to)
        from = to
    }
}

/** How many characters were removed at the end of the old text, and what was added to get the new one. */
internal fun difference(before: String, after: String): Pair<Int, String> {
    val a = characters(before)
    val b = characters(after)
    var same = 0
    while (same < a.size && same < b.size && a[same] == b[same]) same++
    return a.size - same to b.drop(same).joinToString("")
}

/**
 * Receives text from keyboards on the screen. They work on a text of their own, which only contains
 * what was typed since the cursor moved. Every change of it is passed on.
 */
class TextConnection(private val view: CanvasView, private val editor: Editor) : BaseInputConnection(view, true) {
    private val content = Editable.Factory.getInstance().newEditable(FILLER)
    private var before = FILLER
    private var batches = 0

    init {
        Selection.setSelection(content, content.length)
    }

    override fun getEditable(): Editable = content

    override fun beginBatchEdit(): Boolean {
        batches++
        return true
    }

    override fun endBatchEdit(): Boolean {
        if (batches > 0) batches--
        read()
        return batches > 0
    }

    override fun commitText(text: CharSequence?, position: Int) = super.commitText(text, position).also { read() }
    override fun setComposingText(text: CharSequence?, position: Int) = super.setComposingText(text, position).also { read() }
    override fun finishComposingText() = super.finishComposingText().also { read() }
    override fun deleteSurroundingText(before: Int, after: Int) = super.deleteSurroundingText(before, after).also { read() }
    override fun deleteSurroundingTextInCodePoints(before: Int, after: Int) =
        super.deleteSurroundingTextInCodePoints(before, after).also { read() }

    private fun read() {
        if (batches > 0) return
        val after = content.toString()
        if (after != before) {
            val (remove, insert) = difference(before, after)
            before = after
            editor.editText(remove, insert)
        }
        val composing = getComposingSpanStart(content) >= 0
        if (!after.startsWith(FILLER) || (after.length > MAX_LENGTH && !composing)) {
            view.post { view.restartInput() }
            return
        }
        view.context.getSystemService(InputMethodManager::class.java).updateSelection(
            view, Selection.getSelectionStart(content), Selection.getSelectionEnd(content),
            getComposingSpanStart(content), getComposingSpanEnd(content),
        )
    }

    private companion object {
        /** Always there, because deleting is only reported if there is something to delete. */
        const val FILLER = "\u200b"
        const val MAX_LENGTH = 400
    }
}
