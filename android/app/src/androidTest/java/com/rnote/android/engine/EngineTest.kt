package com.rnote.android.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import kotlin.system.measureTimeMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val fixtures = instrumentation.context.assets

    private fun rewrite(file: ByteArray) = Snapshot.read(file).use { it.write() }

    private fun engine(work: Engine.() -> Unit) = Engine().use {
        it.setViewSize(1280.0, 800.0, 2.0)
        it.work()
    }

    /** Settings without their order, because the engine keeps some of them in hash tables. */
    private fun content(json: String): Any = content(Json.parseToJsonElement(json))

    private fun content(value: JsonElement): Any = when (value) {
        is JsonObject -> value.mapValues { content(it.value) }
        is JsonArray -> value.map(::content).groupingBy { it }.eachCount()
        else -> value
    }

    private fun Engine.strokes(): List<Long> {
        val b = documentBounds()
        return strokesIn(b[0], b[1], b[2], b[3]).drop(1)
    }

    private fun Engine.drawLine() {
        assertTrue(penDown(0, doubleArrayOf(300.0, 300.0, 0.5, 0.0)) and Flags.HANDLED != 0)
        penMove(DoubleArray(40) { i -> val n = i / 4 + 1; listOf(300.0 + 10 * n, 300.0 + 5 * n, 0.5, 8.0 * n)[i % 4] })
        assertTrue("live ink", takeNewInk().size + liveTail().size > 0)
        penUp(doubleArrayOf(420.0, 360.0, 0.5, 100.0))
    }

    @Test
    fun fixturesSurviveRewriting() {
        val files = fixtures.list("")!!.filter { it.endsWith(".rnote") }
        assertTrue("$files", files.size >= 5)
        for (file in files) {
            val once = rewrite(fixtures.open(file).readBytes())
            assertArrayEquals(file, once, rewrite(once))
        }
    }

    @Test
    fun largeDocumentIsShownAndSaved() = engine {
        val file = fixtures.open("example.rnote").readBytes()
        lateinit var snapshot: Snapshot
        val read = measureTimeMillis { snapshot = Snapshot.read(file) }
        val load = measureTimeMillis { load(snapshot) }
        assertTrue(strokes().size > 500)
        lateinit var copy: Snapshot
        val take = measureTimeMillis { copy = snapshot() }
        // The document changes meanwhile, but the copy does not
        val written = copy.use { clearDocument(); it.write() }
        Engine().use { again -> again.load(Snapshot.read(written)); assertTrue(again.strokes().size > 500) }
        Log.i("EngineTest", "read $read ms, load $load ms, snapshot $take ms")
    }

    @Test
    fun drawingUndoAndRedo() = engine {
        drawLine()
        assertEquals(1, strokes().size)
        assertTrue(strokeCommands(strokes().single())!!.isNotEmpty())
        undo()
        assertEquals(0, strokes().size)
        redo()
        assertEquals(1, strokes().size)
    }

    @Test
    fun textWithEmojiIsPassedUnchanged() = engine {
        val text = "Grüße 👍 漢字"
        insertText(text)
        selectAll()
        val before = selectionForExport()!!
        assertTrue(before, before.contains(text))
        assertEquals(listOf("NotoSansCJKjp-Regular.ttf"), Engine.cjkFilesFor("かな"))
    }

    @Test
    fun picturesAreDrawnPremultiplied() = engine {
        importBitmap(byteArrayOf(64, 0, 0, 127), 1, 1, 10.0, 20.0, 30.0, 40.0, false)
        importFinish(false)
        val bitmap = strokes().single()
        assertArrayEquals(doubleArrayOf(15.0, 20.0, 1.0, 1.0, 0.0), imagePlacement(bitmap)!!.copyOfRange(6, 11), 1e-9)
        val pixel = ByteBuffer.allocateDirect(4)
        picture(bitmap).use { it.copyPixels(pixel) }
        assertEquals(listOf<Byte>(64, 0, 0, 127), List(4) { pixel[it] })

        val svg = Import.svg("""<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="5" height="10" fill="#00f"/></svg>""")
        importSvg(svg.svg, svg.width, svg.height, 100.0, 100.0, 10.0, 10.0, false)
        importFinish(false)
        val out = ByteBuffer.allocateDirect(20 * 20 * 4)
        picture(strokes().first { it != bitmap }).use { it.draw(doubleArrayOf(2.0, 0.0, 0.0, 2.0, 0.0, 0.0), 20, 20, out) }
        assertEquals(listOf<Byte>(0, 0, -1, -1), List(4) { out[it] })
        assertEquals("right half is empty", 0, out[19 * 4 + 3].toInt())
    }

    @Test
    fun exportsAndReadsPdf() = engine {
        drawLine()
        val file = snapshot().use { it.write(fast = true) }
        val look = """"with_background":true,"with_pattern":true,"optimize_printing":false,"page_order":"row_major""""
        Exporter(file).use { exporter ->
            val pdf = exporter.document("Test", """{$look,"export_format":"pdf"}""")
            assertEquals("%PDF", String(pdf.bytes, 0, 4))
            Pdf(pdf.bytes, null).use {
                assertEquals(1, it.pageCount)
                assertTrue(it.pageSvg(0).svg.contains("<svg"))
                assertTrue(it.pageBitmap(0, 100.0, 1.0).width in 99..101)
            }
            assertEquals(1, exporter.selectPages("row_major"))
            val png = exporter.page(0, """{$look,"export_format":"png","bitmap_scalefactor":1.0,"jpg_quality":85}""")
            assertTrue(Import.image(png.bytes).width > 100)
        }
    }

    @Test
    fun settingsKeepTheirNames() = engine {
        val config = engineConfig()
        assertTrue(config, config.contains("pens_config") && config.contains("stylus_primary_button"))
        setEngineConfig(config)
        assertEquals(content(config), content(engineConfig()))
        val pattern = Regex(""""pattern":"[a-z_]+"""")
        setDocumentConfig(documentConfig().replace(pattern, """"pattern":"lines""""))
        assertEquals(""""pattern":"lines"""", pattern.find(documentConfig())!!.value)
        changePenStyle("eraser")
        assertEquals("eraser", penStyle())
    }

    @Test
    fun mistakesAreExceptions() {
        assertThrows(RuntimeException::class.java) { Snapshot.read(byteArrayOf(1, 2, 3)) }
        engine {
            assertThrows(RuntimeException::class.java) { setEngineConfig("{") }
            assertThrows(RuntimeException::class.java) { changePenStyle("spoon") }
            assertThrows(RuntimeException::class.java) { penDown(0, doubleArrayOf(1.0)) }
            assertNotNull(engineConfig())
        }
        val closed = Engine().apply { close(); close() }
        assertThrows(RuntimeException::class.java) { closed.undo() }
        assertTrue(assertThrows(RuntimeException::class.java) { Pdf(byteArrayOf(1), null) }.message!!.startsWith("not-supported: "))
    }

    @Test
    fun bundledFontsCanBeAdded() {
        val assets = instrumentation.targetContext.assets
        val names = Engine.addFont(assets.open("SourceSerif4-Regular.ttf").readBytes())
        assertTrue("$names", Engine.fontFamilies().any { it.startsWith("Source Serif") })
    }
}
