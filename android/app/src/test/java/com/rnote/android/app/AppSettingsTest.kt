package com.rnote.android.app

import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.DocFormat
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.PdfPages
import com.rnote.android.transfer.prefsJson
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.RnoteColor
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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

@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val directory: File get() = folder.root

    private fun TestScope.store() = AppSettingsStore(directory, StandardTestDispatcher(testScheduler), this)

    @Test
    fun defaultsWithoutAFile() = runTest {
        val settings = store().load()
        assertEquals(AppSettings(), settings)
        assertTrue(settings.autosave)
        assertEquals(120, settings.autosaveIntervalSecs)
        assertEquals(ThemeMode.SYSTEM, settings.theme)
        assertEquals(PenButtonAction.TEMPORARY, settings.penFirstButtonMode)
        assertTrue(settings.secondButtonMovesPage)
        assertEquals(AppAction.UNDO, settings.twoFingerTap)
        assertEquals(AppAction.REDO, settings.threeFingerTap)
        assertEquals(AppAction.PEN_ERASER, settings.twoFingerLongPress)
        assertEquals(VolumeKeyAction.NONE, settings.volumeKeys)
        assertEquals(9, settings.palette.size)
        assertEquals(EngineConfig.default(), settings.engineConfig)
        assertFalse(File(directory, AppSettingsStore.FILE_NAME).exists())
    }

    @Test
    fun writesAndReadsBack() = runTest {
        val store = store()
        store.load()
        store.update { it.copy(autosave = false, leftHanded = true, theme = ThemeMode.DARK, volumeKeys = VolumeKeyAction.UNDO_REDO) }
        store.update { it.copy(autosaveIntervalSecs = 30, penFirstButton = AppAction.PEN_BRUSH, customColors = listOf(RnoteColor(1f, 0f, 0f, 0.5f))) }
        advanceUntilIdle()
        assertTrue(File(directory, AppSettingsStore.FILE_NAME).exists())

        val again = store().load()
        assertFalse(again.autosave)
        assertTrue(again.leftHanded)
        assertEquals(ThemeMode.DARK, again.theme)
        assertEquals(VolumeKeyAction.UNDO_REDO, again.volumeKeys)
        assertEquals(30, again.autosaveIntervalSecs)
        assertEquals(AppAction.PEN_BRUSH, again.penFirstButton)
        assertEquals(listOf(RnoteColor(1f, 0f, 0f, 0.5f)), again.customColors)
    }

    @Test
    fun damagedFileGivesDefaultsAndIsKept() = runTest {
        val file = File(directory, AppSettingsStore.FILE_NAME)
        file.writeText("{ not json")
        val settings = store().load()
        assertEquals(AppSettings(), settings)
        assertFalse(file.exists())
        val kept = File(directory, AppSettingsStore.FILE_NAME + ".damaged")
        assertTrue(kept.exists())
        assertEquals("{ not json", kept.readText())
    }

    @Test
    fun unknownFieldsSurvive() = runTest {
        val file = File(directory, AppSettingsStore.FILE_NAME)
        file.writeText("""{"autosave":false,"future_setting":{"a":[1,2,3]},"another":"x"}""")
        val store = store()
        val loaded = store.load()
        assertFalse(loaded.autosave)
        store.update { it.copy(leftHanded = true) }
        advanceUntilIdle()

        val written = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals("""{"a":[1,2,3]}""", written["future_setting"].toString())
        assertEquals("x", written["another"]?.jsonPrimitive?.content)
        assertEquals("true", written["left_handed"]?.jsonPrimitive?.content)
        assertEquals("false", written["autosave"]?.jsonPrimitive?.content)
    }

    @Test
    fun clampingAndPaletteSize() = runTest {
        val file = File(directory, AppSettingsStore.FILE_NAME)
        file.writeText("""{"autosave_interval_secs":2,"palette":[],"custom_colors":[{},{},{},{},{},{},{},{},{},{}],"hover_cursor":"bogus"}""")
        val loaded = store().load()
        assertEquals(5, loaded.autosaveIntervalSecs)
        assertEquals(9, loaded.palette.size)
        assertEquals(8, loaded.customColors.size)
        assertEquals("none", loaded.hoverCursor)
    }

    @Test
    fun engineConfigAndTransferPrefsRoundTrip() = runTest {
        val store = store()
        store.load()
        val engine = EngineConfig.default().withPenSounds(true).withSnapPositions(true)
        store.update {
            it.copy(
                engine = engine.encode(),
                docExport = prefsJson.encodeToJsonElement(DocExportPrefs.serializer(), DocExportPrefs(format = DocFormat.XOPP)).jsonObject,
                pdfImport = prefsJson.encodeToJsonElement(PdfImportPrefs.serializer(), PdfImportPrefs(pages = PdfPages.BITMAP)).jsonObject,
            )
        }
        advanceUntilIdle()
        val again = store().load()
        assertTrue(again.engineConfig.penSounds)
        assertTrue(again.engineConfig.snapPositions)
        assertEquals(DocFormat.XOPP, again.docExportPrefs.format)
        assertEquals(PdfPages.BITMAP, again.pdfImportPrefs.pages)
    }

    @Test
    fun engineCanvasPrefsAreTheDefaultsOfTheEngine() {
        val settings = AppSettings()
        // Defaults of the two side buttons of a pen: eraser temporary, selector temporary
        assertEquals(AppAction.PEN_ERASER_PEN, settings.penFirstButton)
        assertEquals(PenButtonAction.TEMPORARY, settings.penFirstButtonMode)
        assertEquals(AppAction.PEN_SELECTOR, settings.penSecondButton)
        assertTrue(AppAction.PEN_ERASER_PEN.penStyle == "eraser")
        assertEquals(null, AppAction.PEN_ERASER.penStyle)
        assertEquals("brush", AppAction.PEN_BRUSH.penStyle)
    }

    @Test
    fun storedNamesAreStable() {
        val names = AppAction.entries.map { Json.encodeToString(AppAction.serializer(), it).trim('"') }
        assertEquals(
            listOf(
                "none", "undo", "redo", "pen_eraser", "pen_brush", "pen_shaper", "pen_typewriter", "pen_eraser_pen",
                "pen_selector", "pen_tools", "focus_mode", "overview", "zoom_fit_width", "add_page",
            ),
            names,
        )
        assertEquals(
            listOf("system", "light", "dark"),
            ThemeMode.entries.map { Json.encodeToString(ThemeMode.serializer(), it).trim('"') },
        )
        assertEquals(
            listOf("system", "portrait", "landscape"),
            ScreenOrientation.entries.map { Json.encodeToString(ScreenOrientation.serializer(), it).trim('"') },
        )
        assertEquals(
            listOf("none", "temporary", "permanent", "toggle"),
            PenButtonAction.entries.map { Json.encodeToString(PenButtonAction.serializer(), it).trim('"') },
        )
        assertEquals(
            listOf("none", "undo_redo", "pen_previous_next"),
            VolumeKeyAction.entries.map { Json.encodeToString(VolumeKeyAction.serializer(), it).trim('"') },
        )
    }

    @Test
    fun reportHasTheFields() {
        val text = penReport(
            PenTestStats(
                device = "Huawei MatePad", android = "Android 12", tool = "Stylus", action = "Action move",
                pressure = "0.61", tilt = "31°, orientation 4°", buttons = "Stylus first (0x2)", perSecond = "120",
            ),
        )
        assertTrue(text.contains("Device: Huawei MatePad"))
        assertTrue(text.contains("Tool: Stylus"))
        assertTrue(text.contains("Action: Action move"))
        assertTrue(text.contains("Pressure: 0.61"))
        assertTrue(text.contains("Tilt: 31°, orientation 4°"))
        assertTrue(text.contains("Buttons: Stylus first (0x2)"))
        assertTrue(text.contains("Samples per second: 120"))
    }

}
