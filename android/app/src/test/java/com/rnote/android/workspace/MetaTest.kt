package com.rnote.android.workspace

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MetaTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file get() = File(temp.root, "workspaces.json")

    @Test
    fun readsAndWritesTheList() {
        val meta = WorkspaceMeta(file)
        val records = listOf(
            stored("a", "Math", "private"),
            stored("b", "Disk", "folder", folderUri = "content://x/tree/1"),
        )
        meta.write(records)
        val read = meta.read()
        assertEquals(listOf("Math", "Disk"), read.map { it.name })
        assertEquals(listOf(WorkspaceKind.PRIVATE, WorkspaceKind.FOLDER), read.map { it.kind })
        assertEquals("content://x/tree/1", read[1].folderUri)
        val root = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals("list", root["id"]!!.jsonPrimitive.content)
        assertEquals("1", root["version"]!!.jsonPrimitive.content)
        assertEquals(2, root["workspaces"]!!.jsonArray.size)
    }

    @Test
    fun keepsUnknownFieldsOfTheListAndOfEachWorkspace() {
        val text = """
            {"id":"list","version":1,"extra":{"a":1},"workspaces":[
              {"id":"a","name":"Math","color":"#FF00AA","icon":"book","kind":"private","future":true,"nested":{"x":[1,2]}},
              {"id":"b","name":"Disk","color":"#000000","icon":"folder","kind":"folder","folderUri":"content://x/tree/1","note":"keep"}
            ]}
        """.trimIndent()
        file.writeText(text)
        val meta = WorkspaceMeta(file)
        val read = meta.read()
        assertEquals("book", read[0].icon)
        assertEquals("#ff00aa", read[0].color)
        meta.write(read)
        val root = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals("1", root["extra"]!!.jsonObject["a"]!!.jsonPrimitive.content)
        val first = root["workspaces"]!!.jsonArray[0].jsonObject
        assertEquals("true", first["future"]!!.jsonPrimitive.content)
        assertEquals("[1,2]", first["nested"]!!.jsonObject["x"].toString())
        assertEquals("keep", root["workspaces"]!!.jsonArray[1].jsonObject["note"]!!.jsonPrimitive.content)
    }

    @Test
    fun dropsEntriesWithUnknownKindOrNoName() {
        file.writeText(
            """
            {"id":"list","version":1,"workspaces":[
              {"id":"a","name":"Fine","kind":"private"},
              {"id":"b","name":"Odd","kind":"webdav"},
              {"id":"c","kind":"private"}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("a"), WorkspaceMeta(file).read().map { it.id })
    }

    @Test
    fun aMissingOrDamagedFileIsAnEmptyList() {
        assertTrue(WorkspaceMeta(file).read().isEmpty())
        file.writeText("{not json")
        assertTrue(WorkspaceMeta(file).read().isEmpty())
    }

    @Test
    fun aWriteLeavesNoTemporaryFileBehind() {
        val meta = WorkspaceMeta(file)
        meta.write(listOf(stored("a", "Math", "private")))
        meta.write(listOf(stored("a", "Math", "private")))
        assertEquals(listOf("workspaces.json"), temp.root.list()!!.toList())
    }
}

internal fun stored(
    id: String,
    name: String,
    kind: String,
    folderUri: String? = null,
    folderName: String? = null,
): WorkspaceMeta.Stored = WorkspaceMeta.Stored(
    id = id,
    name = name,
    color = "#3584e4",
    icon = "folder",
    kind = if (kind == "private") WorkspaceKind.PRIVATE else WorkspaceKind.FOLDER,
    folderUri = folderUri,
    folderName = folderName,
    raw = kotlinx.serialization.json.JsonObject(emptyMap()),
)
