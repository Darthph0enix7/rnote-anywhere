package com.rnote.android.transfer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.MainActivity
import com.rnote.android.canvas.Editor
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipboardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clipboard = Clipboard(context)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var editor: Editor

    /** Only the app in front may read the clipboard. */
    @Before
    fun start() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { editor = it.canvas.editor!! }
        val end = SystemClock.uptimeMillis() + 5000
        var focused = false
        while (!focused && SystemClock.uptimeMillis() < end) {
            scenario.onActivity { focused = it.hasWindowFocus() }
            SystemClock.sleep(20)
        }
    }

    @After
    fun stop() = scenario.close()

    private fun onMain(work: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { work() } }

    private fun strokes() = editor.engine.documentBounds().let { editor.engine.strokesIn(it[0], it[1], it[2], it[3]).size - 1 }

    private fun picture() = ByteArrayOutputStream().also {
        Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test
    fun strokesAreCopiedCutAndPasted() = onMain {
        assertFalse(clipboard.copy(editor))
        Transfer(editor).insertImage(picture())
        assertTrue(clipboard.copy(editor))
        assertTrue(clipboard.paste(editor))
        assertEquals(2, strokes())
        assertTrue(clipboard.copy(editor, cut = true))
        assertEquals(1, strokes())
        assertTrue(clipboard.paste(editor, 100.0, 100.0))
        assertEquals(2, strokes())
    }

    @Test
    fun textAndPicturesOfOtherApps() = onMain {
        val manager = context.getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(ClipData.newPlainText("", "Hello"))
        assertTrue(clipboard.paste(editor))
        assertEquals(1, strokes())
        editor.setTool("brush")
        val uri = SharedFiles(context, "test").add(listOf("picture.png" to picture())).single()
        manager.setPrimaryClip(ClipData.newUri(context.contentResolver, "", uri))
        assertTrue(clipboard.paste(editor))
        assertEquals(2, strokes())
    }

    @Test
    fun sharedFilesCanBeRead() = onMain {
        fun file(text: String) = ExportedFile(text.toByteArray(), "image/png", "png")
        @Suppress("DEPRECATION")
        val send = shareIntent(context, "My/note", listOf(file("a"), file("b"))).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        @Suppress("DEPRECATION")
        val uris = send.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals(listOf("My_note - page 1.png", "My_note - page 2.png"), uris.map { it.lastPathSegment!!.substringAfterLast('/') })
        assertEquals("b", context.contentResolver.openInputStream(uris[1])!!.use { it.readBytes().decodeToString() })
        assertEquals(2, send.clipData!!.itemCount)
    }
}
