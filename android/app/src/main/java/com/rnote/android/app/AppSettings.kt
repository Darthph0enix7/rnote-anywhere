package com.rnote.android.app

import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.PagesExportPrefs
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.SelectionExportPrefs
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.NamedColor
import com.rnote.android.ui.settings.PaletteDefaults
import com.rnote.android.ui.settings.PenSlots
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.defaultConfigJson
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The settings of the Android app itself: everything that belongs to the app and not to the
// engine or the document. Names and defaults follow `web/src/ui/preferences.ts` and the web
// settings page where the web app has the setting.

@Serializable
enum class ThemeMode {
    @SerialName("system") SYSTEM,
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

@Serializable
enum class ScreenOrientation {
    @SerialName("system") SYSTEM,
    @SerialName("portrait") PORTRAIT,
    @SerialName("landscape") LANDSCAPE,
}

/**
 * An action the app can run. The names are stored; never rename an existing one.
 * The canvas and app do what each one needs.
 */
@Serializable
enum class AppAction {
    @SerialName("none") NONE,
    @SerialName("undo") UNDO,
    @SerialName("redo") REDO,

    /** Switch between the pen style and the eraser pen, as the two-finger long press does. */
    @SerialName("pen_eraser") PEN_ERASER,
    @SerialName("pen_brush") PEN_BRUSH,
    @SerialName("pen_shaper") PEN_SHAPER,
    @SerialName("pen_typewriter") PEN_TYPEWRITER,

    /** The eraser pen (the tool), not the switch to it. */
    @SerialName("pen_eraser_pen") PEN_ERASER_PEN,
    @SerialName("pen_selector") PEN_SELECTOR,
    @SerialName("pen_tools") PEN_TOOLS,
    @SerialName("focus_mode") FOCUS_MODE,
    @SerialName("overview") OVERVIEW,

    /** `web/src/ui/actions.ts` zoom-fit-width. */
    @SerialName("zoom_fit_width") ZOOM_FIT_WIDTH,
    @SerialName("add_page") ADD_PAGE,
    ;

    /** The pen style (`PenStyles`) this action chooses, or null when it is not a pen action. */
    val penStyle: String?
        get() = when (this) {
            PEN_BRUSH -> "brush"
            PEN_SHAPER -> "shaper"
            PEN_TYPEWRITER -> "typewriter"
            PEN_ERASER_PEN -> "eraser"
            PEN_SELECTOR -> "selector"
            PEN_TOOLS -> "tools"
            else -> null
        }
}

@Serializable
enum class VolumeKeyAction {
    @SerialName("none") NONE,

    /** Volume up undoes, volume down redoes. */
    @SerialName("undo_redo") UNDO_REDO,

    /** Volume down is the previous pen, volume up the next one. */
    @SerialName("pen_previous_next") PEN_PREVIOUS_NEXT,
}

/** [RnoteColor] in the JSON shape the engine uses: `{"r": .., "g": .., "b": .., "a": ..}`, channels 0..1. */
object RnoteColorSerializer : KSerializer<RnoteColor> {
    override val descriptor = buildClassSerialDescriptor("RnoteColor")

    override fun serialize(encoder: Encoder, value: RnoteColor) {
        val out = encoder as? JsonEncoder ?: error("RnoteColor is stored as JSON")
        out.encodeJsonElement(buildJsonObject {
            put("r", JsonPrimitive(value.r.toDouble()))
            put("g", JsonPrimitive(value.g.toDouble()))
            put("b", JsonPrimitive(value.b.toDouble()))
            put("a", JsonPrimitive(value.a.toDouble()))
        })
    }

    override fun deserialize(decoder: Decoder): RnoteColor {
        val input = decoder as? JsonDecoder ?: error("RnoteColor is stored as JSON")
        val o = input.decodeJsonElement().jsonObject
        fun at(key: String, default: Double) = (o[key] as? JsonPrimitive)?.double ?: default
        return RnoteColor(at("r", 0.0).toFloat(), at("g", 0.0).toFloat(), at("b", 0.0).toFloat(), at("a", 1.0).toFloat())
    }
}

/** A named colour of the palette, as the colour bar stores it. */
@Serializable
data class StoredColor(val name: String, @Serializable(with = RnoteColorSerializer::class) val color: RnoteColor)

/** The quick widths of the brush, the shaper and the eraser. */
@Serializable
data class StoredSlots(
    val brush: List<Double> = PenSlots().brush,
    val shaper: List<Double> = PenSlots().shaper,
    val eraser: List<Double> = PenSlots().eraser,
) {
    fun toSlots() = PenSlots(brush, shaper, eraser)

    companion object {
        fun of(slots: PenSlots) = StoredSlots(slots.brush, slots.shaper, slots.eraser)
    }
}

/** The place of a note in a workspace. */
@Serializable
data class StoredNote(val workspace: String, val segments: List<String>, val name: String)

@Serializable
data class AppSettings(
    // General
    val autosave: Boolean = true,
    /** Seconds between two autosave writes. */
    @SerialName("autosave_interval_secs") val autosaveIntervalSecs: Int = 120,

    // Appearance and screen
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Sidebar and tool bars on the other side. */
    @SerialName("left_handed") val leftHanded: Boolean = false,
    @SerialName("keep_screen_on") val keepScreenOn: Boolean = false,
    val orientation: ScreenOrientation = ScreenOrientation.SYSTEM,
    val fullscreen: Boolean = false,

    // Page format and document look saved as presets, as in web
    @SerialName("page_format") val pageFormat: PageFormat? = null,
    @SerialName("document_look") val documentLook: DocumentLook? = null,

    // Touch
    @SerialName("touch_drawing") val touchDrawing: Boolean = false,
    @SerialName("block_pinch_zoom") val blockPinchZoom: Boolean = false,
    /** Pasted strokes stay inside the page borders (`respectBorders` in web). */
    @SerialName("respect_borders") val respectBorders: Boolean = false,
    /** The page glides on after a finger pushed it (`inertialScrolling` in web). */
    @SerialName("inertial_scrolling") val inertialScrolling: Boolean = true,
    @SerialName("two_finger_tap") val twoFingerTap: AppAction = AppAction.UNDO,
    @SerialName("three_finger_tap") val threeFingerTap: AppAction = AppAction.REDO,

    // Pen: the engine shortcuts `stylus_primary_button` and `stylus_secondary_button` hold the
    // actions of the side buttons (see `pens.shortcuts`); they are not stored again here.
    /** The second side button moves the page instead of its action (`secondButtonMovesPage` in web). */
    @SerialName("second_button_moves_page") val secondButtonMovesPage: Boolean = true,
    /** The eraser end of the pen erases. */
    @SerialName("eraser_end") val eraserEnd: Boolean = true,
    /** The double tap on the side of a Huawei pen. */
    @SerialName("pen_double_tap") val penDoubleTap: AppAction = AppAction.PEN_ERASER,
    /** Live ink goes straight to the screen. Turned off on tablets where it flickers. */
    // Removed: its serialized name "low_latency_ink" is kept as an unknown field of older files.
    /** The cursor the pointer shows (`regularCursor` of the web app, default `dot-medium`). */
    @SerialName("regular_cursor") val regularCursor: String = "dot-medium",
    /** The cursor of the drawing cursor of the web app, and whether it is shown. */
    @SerialName("show_drawing_cursor") val showDrawingCursor: Boolean = true,
    @SerialName("drawing_cursor") val drawingCursor: String = "dot-small",

    // Volume keys
    @SerialName("volume_keys") val volumeKeys: VolumeKeyAction = VolumeKeyAction.NONE,

    // Engine settings, palette and last used import and export settings
    /** The engine configuration, JSON from [EngineConfig.encode]. */
    val engine: String = EngineConfig(defaultConfigJson()).encode(),
    val palette: List<StoredColor> = PaletteDefaults.map { StoredColor(it.name, it.color) },
    @SerialName("stroke_color") @Serializable(with = RnoteColorSerializer::class) val strokeColor: RnoteColor = PaletteDefaults[0].color,
    @SerialName("fill_color") @Serializable(with = RnoteColorSerializer::class) val fillColor: RnoteColor = PaletteDefaults[4].color,
    /** The custom colours of the colour dialog, newest first, at most eight. */
    @SerialName("custom_colors") val customColors: List<@Serializable(with = RnoteColorSerializer::class) RnoteColor> = emptyList(),
    // Last used import and export settings, as the engine reads them
    @SerialName("doc_export") val docExport: JsonObject = DocExportPrefs().asJsonObject(DocExportPrefs.serializer()),
    @SerialName("pages_export") val pagesExport: JsonObject = PagesExportPrefs().asJsonObject(PagesExportPrefs.serializer()),
    @SerialName("selection_export") val selectionExport: JsonObject = SelectionExportPrefs().asJsonObject(SelectionExportPrefs.serializer()),
    @SerialName("pdf_import") val pdfImport: JsonObject = PdfImportPrefs().asJsonObject(PdfImportPrefs.serializer()),

    // The window as it was left
    /** Null until the user opened or closed it: then the width of the window decides. */
    val sidebar: Boolean? = null,
    /** `workspace` or `settings`. */
    @SerialName("sidebar_page") val sidebarPage: String = "workspace",
    @SerialName("focus_mode") val focusMode: Boolean = false,
    /** The colour pad in use: `stroke` or `fill`. */
    @SerialName("palette_active") val paletteActive: String = "stroke",
    @SerialName("pen_slots") val penSlots: StoredSlots = StoredSlots(),
    @SerialName("open_notes") val openNotes: List<StoredNote> = emptyList(),
    @SerialName("active_note") val activeNote: StoredNote? = null,
    /** The first workspace was made. It is not made again if the user removes it. */
    @SerialName("first_workspace") val firstWorkspace: Boolean = false,
) {
    val engineConfig: EngineConfig
        get() = runCatching { EngineConfig.parse(engine) }.getOrNull() ?: EngineConfig(defaultConfigJson())

    val paletteNamed: List<NamedColor> get() = palette.map { NamedColor(it.name, it.color) }

    val docExportPrefs: DocExportPrefs get() = docExport.asTransferOr(DocExportPrefs.serializer(), DocExportPrefs())
    val pagesExportPrefs: PagesExportPrefs get() = pagesExport.asTransferOr(PagesExportPrefs.serializer(), PagesExportPrefs())
    val selectionExportPrefs: SelectionExportPrefs get() = selectionExport.asTransferOr(SelectionExportPrefs.serializer(), SelectionExportPrefs())
    val pdfImportPrefs: PdfImportPrefs get() = pdfImport.asTransferOr(PdfImportPrefs.serializer(), PdfImportPrefs())
}

@Serializable
data class PageFormat(val width: Double, val height: Double, val dpi: Double)

/** The look a document preset keeps: what the Document group of the settings page sets. */
@Serializable
data class DocumentLook(
    val layout: String,
    @SerialName("background_color") @Serializable(with = RnoteColorSerializer::class) val backgroundColor: RnoteColor,
    val pattern: String,
    @SerialName("pattern_size") val patternSize: List<Double>,
    @SerialName("pattern_color") @Serializable(with = RnoteColorSerializer::class) val patternColor: RnoteColor,
    @SerialName("pattern_width") val patternWidth: Double = 1.0,
    @SerialName("border_color") @Serializable(with = RnoteColorSerializer::class) val borderColor: RnoteColor,
    @SerialName("show_borders") val showBorders: Boolean = true,
    @SerialName("show_origin_indicator") val showOriginIndicator: Boolean = true,
)

/** The numbers and names the pen test field shows. */
data class PenTestStats(
    val device: String = "",
    val android: String = "",
    val tool: String = "None",
    val action: String = "-",
    val pressure: String = "-",
    val tilt: String = "-",
    val buttons: String = "-",
    val perSecond: String = "-",
)

/** The report the copy button of the pen test puts on the clipboard. */
fun penReport(stats: PenTestStats): String = listOf(
    "Rnote pen test",
    "Device: ${stats.device}",
    "Android: ${stats.android}",
    "Tool: ${stats.tool}",
    "Action: ${stats.action}",
    "Pressure: ${stats.pressure}",
    "Tilt: ${stats.tilt}",
    "Buttons: ${stats.buttons}",
    "Samples per second: ${stats.perSecond}",
).joinToString("\n")

// ---- Import and export settings -----------------------------------------------------
// The types of `transfer/Prefs.kt` have their own serializers with the names of the engine.
// They are kept as JSON objects here, with the same text the engine reads.

private val transferJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }
private val lenientTransferJson = Json { encodeDefaults = true; ignoreUnknownKeys = true; coerceInputValues = true }

private fun <T> T.asJsonObject(serializer: KSerializer<T>): JsonObject = transferJson.encodeToJsonElement(serializer, this) as JsonObject

/**
 * Reads stored import or export settings. A field whose value can not be read falls back to its
 * default alone, so a name from a newer version never loses the other fields.
 */
private fun <T> JsonObject.asTransferOr(serializer: KSerializer<T>, empty: T): T =
    runCatching { lenientTransferJson.decodeFromJsonElement(serializer, this) }.getOrDefault(empty).let { it }

// ---- Store -------------------------------------------------------------------------

/** The parts of the file this version knows; everything else is kept as unknown. */
private val knownNames: Set<String> =
    AppSettings.serializer().descriptor.let { d -> (0 until d.elementsCount).map { d.getElementName(it) }.toSet() }

private val settingsJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

/** The stored JSON text of a whole file, with the unknown fields of the file it was read from. */
internal fun AppSettings.encodeToString(unknown: JsonObject): String {
    val element = settingsJson.encodeToJsonElement(AppSettings.serializer(), this) as JsonObject
    return JsonObject(element + unknown).toString()
}

/** The [extra] of a stored file: the fields this version does not know. */
internal fun decodeUnknownFields(text: String): JsonObject {
    val all = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return JsonObject(emptyMap())
    return JsonObject(all.filterKeys { it !in knownNames })
}

private val lenientJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/**
 * Reads [AppSettings] from JSON text with the defaults of [AppSettings]. A known field whose
 * value can not be read (a name from a newer version, a value of the wrong type) falls back to
 * its default alone; the other fields keep their values. Null when the text is not a JSON object.
 */
internal fun decodeLenient(text: String): AppSettings? {
    val all = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    val defaults = settingsJson.encodeToJsonElement(AppSettings.serializer(), AppSettings()) as JsonObject
    fun withDefaults(fields: Map<String, kotlinx.serialization.json.JsonElement>) =
        JsonObject(LinkedHashMap<String, kotlinx.serialization.json.JsonElement>().apply {
            putAll(defaults)
            putAll(fields)
        })
    val known = all.filterKeys { it in knownNames }
    runCatching { lenientJson.decodeFromJsonElement(AppSettings.serializer(), withDefaults(known)) }.getOrNull()?.let { return it }
    // One field of the wrong type: read each field on its own and keep the ones that can be read
    val good = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
    for ((name, value) in known) {
        if (runCatching { lenientJson.decodeFromJsonElement(AppSettings.serializer(), withDefaults(mapOf(name to value))) }.isSuccess) {
            good[name] = value
        }
    }
    return runCatching { lenientJson.decodeFromJsonElement(AppSettings.serializer(), withDefaults(good)) }.getOrNull()
}

/**
 * Reads and writes [AppSettings] as JSON in [folder], never on the main thread unless that is
 * the dispatcher given. The file is replaced atomically: either the old or the new one is there.
 * A file that can not be read, or is damaged, gives the defaults and is kept as
 * `settings.json.damaged` before anything is written over it. Unknown fields of the file survive
 * a round trip.
 *
 * Every write stores the state as it is at that moment, under the lock, so an older change never
 * lands after a newer one. Nothing is written before the file was read, and changes made before
 * the read are applied on top of the stored settings.
 */
class AppSettingsStore(
    private val folder: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
) {
    private val file = File(folder, FILE_NAME)
    /** Guards the state, the pending changes and the flags; never held across a suspension. */
    private val guard = Any()
    /** Keeps the reads, the writes and the flushes in order. */
    private val io = Mutex()
    private val _state = MutableStateFlow(AppSettings())
    /** Whether the file was read (or found missing): nothing is written before that. */
    private var loaded = false
    /** The changes made before the file was read, applied on top of the stored settings. */
    private var pending: List<(AppSettings) -> AppSettings> = emptyList()
    /** The text of the file as it is on disk, or null when there is nothing to compare with. */
    private var saved: String? = null
    /** The fields of the file this version does not know. */
    private var unknown = JsonObject(emptyMap())
    /** A file that exists but could not be read must be kept aside before it is replaced. */
    private var keepAside = false
    /** The state changed after the last write. */
    private var dirty = false

    val state: StateFlow<AppSettings> = _state.asStateFlow()

    /** The settings as they were stored, with the changes made before the read applied. */
    suspend fun load(): AppSettings {
        memory?.let { _state.value = it; return it }
        return io.withLock {
            ensureLoaded()
            _state.value
        }
    }

    /**
     * Change the settings, and write them in the background. The state changes at once, in the
     * order [update] is called, so two changes never build on the same old value and an older
     * value never lands after a newer one. Before the file was read the change waits and is
     * applied on top of the stored settings.
     */
    fun update(change: (AppSettings) -> AppSettings) {
        val writeNeeded = synchronized(guard) {
            if (!loaded) {
                pending = pending + change
                _state.value = change(_state.value)
                false
            } else {
                val next = change(_state.value)
                if (next == _state.value) return
                _state.value = next
                dirty = true
                true
            }
        }
        if (writeNeeded) scope.launch { writeNow() }
    }

    /** Write the settings now. Returns whether they are on disk. */
    suspend fun flush(): Boolean {
        if (memory != null) return true
        return io.withLock {
            ensureLoaded()
            withContext(NonCancellable + dispatcher) { writeLocked() }
        }
    }

    /** Reads the file when that did not happen yet. Must be called under [io]. */
    private suspend fun ensureLoaded() {
        if (synchronized(guard) { loaded }) return
        withContext(dispatcher) {
            val stored = read()
            synchronized(guard) {
                if (loaded) return@withContext
                loaded = true
                var value = stored ?: AppSettings()
                val hadPending = pending.isNotEmpty()
                for (change in pending) value = change(value)
                pending = emptyList()
                _state.value = value
                if (hadPending) dirty = true
            }
            if (synchronized(guard) { dirty }) writeLocked()
        }
    }

    /** Writes the current state. */
    private suspend fun writeNow() {
        io.withLock {
            ensureLoaded()
            withContext(NonCancellable + dispatcher) { writeLocked() }
        }
    }

    /** Writes the state as it is now. Must be called under [io]. */
    private fun writeLocked(): Boolean {
        val text: String
        synchronized(guard) {
            if (!dirty && saved == null) return true
            text = _state.value.encodeToString(unknown)
        }
        return try {
            if (text != saved) {
                if (keepAside && !keepFileAside()) return false
                keepAside = false
                replace(text)
                saved = text
            }
            synchronized(guard) { dirty = false }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Renames the file that can not be read or is damaged to `.damaged`. Returns whether it is gone. */
    private fun keepFileAside(): Boolean {
        if (!file.exists()) return true
        val aside = File(folder, "$FILE_NAME.damaged")
        if (aside.exists()) aside.delete()
        return file.renameTo(aside)
    }

    private fun read(): AppSettings? {
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        if (text == null) {
            // The file exists but can not be read: keep it aside before anything replaces it
            keepAside = true
            return null
        }
        val parsed = decodeLenient(text)
        if (parsed == null) {
            // Keep the damaged file for finding out what went wrong, and start from the defaults
            keepAside = !keepFileAside()
            return null
        }
        saved = text
        unknown = decodeUnknownFields(text)
        return parsed.normalized()
    }

    /** Write through a new file, synced, so a crash or a power loss leaves the old one whole. */
    private fun replace(text: String) {
        if (!folder.isDirectory && !folder.mkdirs()) error("The settings folder can not be created.")
        val new = File(folder, "$FILE_NAME.new")
        FileOutputStream(new).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (!new.renameTo(file)) {
            new.delete()
            error("The settings file can not be replaced.")
        }
    }

    companion object {
        const val FILE_NAME = "settings.json"

        /**
         * A store over [value] that writes nothing, for tests of code that uses the state only.
         * [load] returns [value].
         */
        internal fun inMemory(value: AppSettings): AppSettingsStore =
            AppSettingsStore(File("/dev/null/settings"), Dispatchers.Unconfined, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)).also {
                it.memory = value
            }
    }

    /** The settings [load] gives instead of the file; only set by [inMemory]. */
    private var memory: AppSettings? = null
}

/** Stored values outside of what the page allows come back as the nearest value that is allowed. */
internal fun AppSettings.normalized(): AppSettings = copy(
    autosaveIntervalSecs = autosaveIntervalSecs.coerceIn(5, 9999),
    palette = if (palette.size == PaletteDefaults.size) palette else PaletteDefaults.map { StoredColor(it.name, it.color) },
    customColors = customColors.take(8),
    sidebarPage = if (sidebarPage == "settings") "settings" else "workspace",
    paletteActive = if (paletteActive == "fill") "fill" else "stroke",
    penSlots = StoredSlots().let { d ->
        fun usable(widths: List<Double>, default: List<Double>) = if (widths.size == 3 && widths.all { it.isFinite() && it > 0 }) widths else default
        StoredSlots(usable(penSlots.brush, d.brush), usable(penSlots.shaper, d.shaper), usable(penSlots.eraser, d.eraser))
    },
    regularCursor = regularCursor.takeIf { it in CursorChoices.map { c -> c.first } } ?: "dot-medium",
    drawingCursor = drawingCursor.takeIf { it in CursorChoices.map { c -> c.first } } ?: "dot-small",
)

/** The 18 cursor choices of desktop Rnote: `CURSOR_CHOICES` of the web app. */
val CursorChoices: List<Pair<String, String>> = listOf(
    "crosshair-small" to "Crosshair (Small)",
    "crosshair-medium" to "Crosshair (Medium)",
    "crosshair-large" to "Crosshair (Large)",
    "dot-small" to "Dot (Small)",
    "dot-medium" to "Dot (Medium)",
    "dot-large" to "Dot (Large)",
    "teardrop-nw-small" to "Teardrop NW (Small)",
    "teardrop-nw-medium" to "Teardrop NW (Medium)",
    "teardrop-nw-large" to "Teardrop NW (Large)",
    "teardrop-ne-small" to "Teardrop NE (Small)",
    "teardrop-ne-medium" to "Teardrop NE (Medium)",
    "teardrop-ne-large" to "Teardrop NE (Large)",
    "teardrop-n-small" to "Teardrop N (Small)",
    "teardrop-n-medium" to "Teardrop N (Medium)",
    "teardrop-n-large" to "Teardrop N (Large)",
    "beam-small" to "Beam (Small)",
    "beam-medium" to "Beam (Medium)",
    "beam-large" to "Beam (Large)",
)
