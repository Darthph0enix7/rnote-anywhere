package com.rnote.android.transfer

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import com.rnote.android.canvas.Editor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Copy and paste of strokes, text and pictures. Called on the main thread. */
class Clipboard(private val context: Context) {
    private val manager = context.getSystemService(ClipboardManager::class.java)

    /** Returns false if nothing is selected. */
    suspend fun copy(editor: Editor, cut: Boolean = false): Boolean {
        val text = editor.copyText()
        val strokes = if (text == null) editor.copyStrokes() else null
        val clip = when {
            text != null -> ClipData.newPlainText("Text", text)
            strokes != null -> {
                // As a file, because the clipboard itself only holds small texts
                val uri = SharedFiles(context, "clipboard").add(listOf("strokes.json" to strokes.toByteArray())).single()
                ClipData(ClipDescription("Strokes", arrayOf(STROKES)), ClipData.Item(uri))
            }
            else -> return false
        }
        manager.setPrimaryClip(clip)
        // The selection may have changed while the file was written
        if (cut && editor.copyText() == text && (text != null || editor.copyStrokes() == strokes)) editor.cutSelection()
        return true
    }

    /** [x] and [y] are in dp of the drawing area. Returns false if there is nothing that can be used. */
    suspend fun paste(editor: Editor, x: Double? = null, y: Double? = null): Boolean {
        val clip = manager.primaryClip?.takeIf { it.itemCount > 0 } ?: return false
        val item = clip.getItemAt(0)
        val uri = item.uri
        if (uri != null) {
            val type = context.contentResolver.getType(uri).orEmpty()
            val isStrokes = clip.description.hasMimeType(STROKES)
            if (isStrokes || type.startsWith("image/")) {
                val bytes = withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openInputStream(uri)) { "The clipboard can not be read." }.use { it.readBytes() }
                }
                if (!isStrokes) Transfer(editor).insertImage(bytes, x, y)
                else if (x != null && y != null) editor.pasteStrokes(bytes.decodeToString(), x, y)
                else editor.pasteStrokes(bytes.decodeToString())
                return true
            }
        }
        val text = withContext(Dispatchers.IO) { item.coerceToText(context) }
        if (text.isNullOrEmpty()) return false
        editor.insertText(text.toString())
        return true
    }

    private companion object {
        /** The name desktop Rnote uses. */
        const val STROKES = "application/rnote-stroke-content"
    }
}
