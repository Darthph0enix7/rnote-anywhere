package com.rnote.android.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.settings.EngineConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The settings the interface starts with are the ones of the engine, and the engine takes them. */
@RunWith(AndroidJUnit4::class)
class EngineDefaultsTest {
    /** Every value with its path; numbers rounded, so that 2 and 2.0 are the same. */
    private fun flat(e: JsonElement, path: String = ""): Map<String, String> = when (e) {
        is JsonObject -> e.flatMap { (k, v) -> flat(v, "$path/$k").toList() }.toMap()
        // The lists of the settings are sets, their order means nothing
        is JsonArray -> e.sortedBy { it.toString() }.flatMapIndexed { i, v -> flat(v, "$path/$i").toList() }.toMap()
        is JsonPrimitive -> mapOf(path to (if (e.isString) e.content else e.doubleOrNull?.let { "%.3f".format(java.util.Locale.ROOT, it) } ?: e.content))
    }

    /** What the interface has a value for; the engine has a few more fields. */
    private fun differences(a: Map<String, String>, b: Map<String, String>) =
        a.keys.filter { a[it] != b[it] }.sorted().joinToString("\n") { "$it: interface ${a[it]}, engine ${b[it]}" }

    @Test
    fun theEngineTakesTheDefaultsOfTheInterface() = Engine().use { engine ->
        val defaults = EngineConfig.default()
        engine.setEngineConfig(defaults.encode())
        val back = flat(Json.parseToJsonElement(engine.engineConfig()))
        val lost = flat(defaults.json).filter { (k, v) -> back[k] != v }
        assertEquals("values the engine did not keep", emptyMap<String, String>(), lost)
    }

    @Test
    fun theDefaultsAreThoseOfTheEngine() = Engine().use { engine ->
        assertEquals("", differences(flat(EngineConfig.default().json), flat(Json.parseToJsonElement(engine.engineConfig()))))
    }
}
