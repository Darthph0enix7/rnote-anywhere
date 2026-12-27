package com.rnote.android.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.canvas.Editor
import com.rnote.android.engine.Snapshot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val root = File(context.cacheDir, "recovery-test").also { it.deleteRecursively() }

    @After
    fun clean() {
        root.deleteRecursively()
    }

    private fun onEditor(work: suspend (Editor) -> Unit) = runBlocking {
        withContext(Dispatchers.Main) { Editor(context).use { work(it) } }
    }

    private fun example() = Snapshot.read(instrumentation.context.assets.open("example.rnote").readBytes())

    @Test
    fun documentWithImagesSurvives() = onEditor { editor ->
        editor.load(example())
        val before = editor.snapshot().use { it.write() }
        val copy = Recovery(root).Copy()
        val first = editor.recoveryData(copy.known)
        assertEquals(3, first.images.size)
        copy.write(first, "a label")
        val second = editor.recoveryData(copy.known)
        assertEquals("images are written once", 0, second.images.size)
        copy.write(second, "a label")

        // The app starts again
        val recovery = Recovery(root)
        val found = recovery.find().single()
        assertEquals("a label", found.label)
        val content = recovery.read(found.id)
        Editor(context).use { restored ->
            assertEquals(0, restored.load(content.document, content.images))
            assertArrayEquals(before, restored.snapshot().use { it.write() })
            assertEquals(3, restored.load(recovery.read(found.id).document, emptyMap()))
        }
        recovery.discard(found.id)
        assertEquals(0, recovery.find().size)
    }

    @Test
    fun openAndSavedNotesAreNotOffered() = onEditor { editor ->
        val recovery = Recovery(root)
        val copy = recovery.Copy()
        copy.write(editor.recoveryData(copy.known), "")
        assertEquals(0, recovery.find().size)
        assertEquals(1, Recovery(root).find().size)
        copy.remove()
        copy.write(editor.recoveryData(copy.known), "")
        assertEquals(0, Recovery(root).find().size)
    }

    @Test
    fun brokenCopyIsRemoved() = runBlocking {
        val folder = File(root, "broken").also { it.mkdirs() }
        File(folder, "document").writeBytes(byteArrayOf(127, 0))
        assertEquals(0, Recovery(root).find().size)
        assertTrue(!folder.exists())
    }
}
