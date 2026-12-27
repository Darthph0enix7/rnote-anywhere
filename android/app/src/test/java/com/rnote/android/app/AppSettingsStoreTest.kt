package com.rnote.android.app

import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.PagesExportPrefs
import com.rnote.android.transfer.PdfImportPrefs
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The store of the app settings: no lost writes, no lost file, and one bad field does not lose the rest. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val directory: File get() = folder.root
    private val file: File get() = File(directory, AppSettingsStore.FILE_NAME)

    private fun TestScope.store() = AppSettingsStore(directory, StandardTestDispatcher(testScheduler), this)

    private fun json(key: String) = Json.parseToJsonElement(file.readText()).jsonObject[key]?.jsonPrimitive?.content

    // 1. An older change must not land last.

    @Test
    fun anOlderChangeWrittenLateDoesNotWin() = runBlocking {
        // Two threads. The first write sleeps before it starts, so the second change is written
        // first; the older writer must still store the state as it is now, not its old value.
        val count = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(2)
        val slowFirst = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                val n = count.incrementAndGet()
                pool.execute {
                    if (n == 1) Thread.sleep(200)
                    block.run()
                }
            }
        }
        try {
            val store = AppSettingsStore(directory, slowFirst)
            store.load()
            store.update { it.copy(autosaveIntervalSecs = 10) }
            store.update { it.copy(autosaveIntervalSecs = 20) }
            store.flush()
            assertEquals("20", json("autosave_interval_secs"))
        } finally {
            pool.shutdownNow()
        }
    }

    // 2. Nothing is written before the file was read, and an early change is kept on top of the file.

    @Test
    fun changeBeforeLoadIsKeptOnTopOfTheStoredFile() = runTest {
        file.writeText("""{"autosave":false,"future_field":"keep","left_handed":false}""")
        val store = store()
        store.update { it.copy(leftHanded = true) }
        runCurrent()
        assertEquals("nothing may be written before the file is read", """{"autosave":false,"future_field":"keep","left_handed":false}""", file.readText())
        val loaded = store.load()
        assertFalse("the stored file wins over the default", loaded.autosave)
        assertTrue("the early change sits on top", loaded.leftHanded)
        advanceUntilIdle()
        val written = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals("keep", written["future_field"]?.jsonPrimitive?.content)
        assertEquals("false", written["autosave"]?.jsonPrimitive?.content)
        assertEquals("true", written["left_handed"]?.jsonPrimitive?.content)
    }

    @Test
    fun flushBeforeLoadReadsFirstAndWritesTheMergedState() = runTest {
        file.writeText("""{"autosave":false,"future_field":"keep"}""")
        val store = store()
        store.update { it.copy(theme = ThemeMode.DARK) }
        runCurrent()
        assertTrue(store.flush())
        val written = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals("keep", written["future_field"]?.jsonPrimitive?.content)
        assertEquals("false", written["autosave"]?.jsonPrimitive?.content)
        assertEquals("dark", written["theme"]?.jsonPrimitive?.content)
    }

    @Test
    fun flushWithoutAFileWritesNothing() = runTest {
        val store = store()
        assertTrue(store.flush())
        assertFalse(file.exists())
    }

    // 3. A file that exists but can not be read is kept aside before anything is written over it.

    @Test
    fun unreadableFileIsKeptAsideBeforeTheFirstWrite() = runTest {
        if (System.getProperty("user.name") == "root") return@runTest
        val original = "ORIGINAL SETTINGS TEXT"
        file.writeText(original)
        file.setWritable(false)
        assertTrue("this test needs a file that can not be written", !file.canWrite())
        val store = store()
        val loaded = store.load()
        assertEquals(AppSettings(), loaded)
        store.update { it.copy(leftHanded = true) }
        advanceUntilIdle()
        val kept = File(directory, AppSettingsStore.FILE_NAME + ".damaged")
        assertTrue("the old file is kept aside", kept.exists())
        assertEquals(original, kept.readText())
    }

    @Test
    fun damagedFileIsKeptAsideOnceOnly() = runTest {
        file.writeText("{ not json")
        val store = store()
        store.load()
        store.update { it.copy(leftHanded = true) }
        advanceUntilIdle()
        val kept = File(directory, AppSettingsStore.FILE_NAME + ".damaged")
        assertEquals("{ not json", kept.readText())
        assertEquals("true", json("left_handed"))
        assertEquals(listOf("settings.json", "settings.json.damaged"), directory.listFiles()!!.map { it.name }.sorted())
    }

    // 4. One bad field does not lose the others.

    @Test
    fun oneUnknownActionKeepsAllOtherSettings() = runTest {
        file.writeText(
            """{"autosave":false,"theme":"dark","volume_keys":"from_a_newer_version","custom_colors":[{"r":1,"g":0,"b":0,"a":1}]}""",
        )
        val loaded = store().load()
        assertFalse("autosave is kept", loaded.autosave)
        assertEquals(ThemeMode.DARK, loaded.theme)
        assertEquals(VolumeKeyAction.NONE, loaded.volumeKeys)
        assertEquals(1, loaded.customColors.size)
        assertFalse("a file with one bad field is not damaged", File(directory, AppSettingsStore.FILE_NAME + ".damaged").exists())
    }

    @Test
    fun badTransferPrefsOnlyFallBackTheBadFields() = runTest {
        file.writeText(
            """{"autosave":false,"doc_export":{"export_format":"not_a_format","with_background":false},"pages_export":"broken","selection_export":{"margin":"wide"},"pdf_import":{"pages_type":"bogus"}}""",
        )
        val loaded = store().load()
        assertFalse(loaded.autosave)
        assertFalse("the good field of the same object is kept", loaded.docExportPrefs.withBackground)
        assertEquals(DocExportPrefs().format, loaded.docExportPrefs.format)
        assertEquals(PagesExportPrefs(), loaded.pagesExportPrefs)
        assertEquals(12.0, loaded.selectionExportPrefs.margin, 0.0)
        assertEquals(PdfImportPrefs().pages, loaded.pdfImportPrefs.pages)
    }

    @Test
    fun aFieldOfTheWrongTypeOnlyFallsBackThatField() = runTest {
        file.writeText("""{"autosave":"yes please","theme":"dark","autosave_interval_secs":30}""")
        val loaded = store().load()
        assertTrue("the default of the bad field", loaded.autosave)
        assertEquals(ThemeMode.DARK, loaded.theme)
        assertEquals(30, loaded.autosaveIntervalSecs)
    }

    @Test
    fun gettersNeverThrowOnBadContent() = runTest {
        file.writeText("""{"doc_export":{"pages":"x"},"pdf_import":[],"pages_export":{"order":42},"selection_export":null}""")
        val loaded = store().load()
        assertEquals(DocExportPrefs().format, loaded.docExportPrefs.format)
        assertEquals(PagesExportPrefs().order, loaded.pagesExportPrefs.order)
        assertEquals(PdfImportPrefs().pages, loaded.pdfImportPrefs.pages)
        assertEquals(com.rnote.android.transfer.SelectionExportPrefs(), loaded.selectionExportPrefs)
    }

    // 5. A replacement that does not go through is a failure, not a write into the old file.

    @Test
    fun newFileThatCanNotBeWrittenIsAFailureAndLeavesTheOldFile() = runTest {
        file.writeText("""{"autosave":false}""")
        // A folder of the name of the temporary file stops the new file from being written at all.
        val blocker = File(directory, AppSettingsStore.FILE_NAME + ".new")
        assertTrue(blocker.mkdirs())
        File(blocker, "x").writeText("x")
        val store = store()
        store.load()
        store.update { it.copy(leftHanded = true) }
        assertFalse("the change is not on disk", store.flush())
        assertEquals("""{"autosave":false}""", file.readText())
    }
}
