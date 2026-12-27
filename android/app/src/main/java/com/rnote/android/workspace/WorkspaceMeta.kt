package com.rnote.android.workspace

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileOutputStream

/**
 * The saved list of workspaces, in a JSON file. The file holds `{"id":"list","version":1,
 * "workspaces":[...]}` with the field names of the web store, plus the tree Uri of a picked folder.
 * Unknown fields of the file and of every workspace survive a round trip: the document is edited as
 * a JSON tree, so only known fields are read and written.
 */
internal class WorkspaceMeta(private val file: File) {
    private val json = Json

    /** One stored workspace: its fields and the JSON object it came from, unknown fields included. */
    data class Stored(
        val id: String,
        val name: String,
        val color: String,
        val icon: String,
        val kind: WorkspaceKind,
        val folderUri: String?,
        val folderName: String?,
        val raw: JsonObject,
    ) {
        /** The object to save: the original with the known fields set to their current values. */
        fun toJson(): JsonObject {
            val out = LinkedHashMap<String, JsonElement>(raw)
            out["id"] = JsonPrimitive(id)
            out["name"] = JsonPrimitive(name)
            out["color"] = JsonPrimitive(color)
            out["icon"] = JsonPrimitive(icon)
            out["kind"] = JsonPrimitive(if (kind == WorkspaceKind.PRIVATE) "private" else "folder")
            if (folderUri != null) out["folderUri"] = JsonPrimitive(folderUri) else out.remove("folderUri")
            if (folderName != null) out["folderName"] = JsonPrimitive(folderName) else out.remove("folderName")
            return JsonObject(out)
        }
    }

    /** The document as read, so unknown fields of the list itself survive the next write. */
    private var lastRoot: JsonObject? = null

    /** Reads the list; a missing or damaged file is an empty list. Unknown fields are kept. */
    fun read(): List<Stored> {
        if (!file.exists()) return emptyList()
        val root = try {
            json.parseToJsonElement(file.readText()).jsonObject
        } catch (_: Exception) {
            return emptyList()
        }
        lastRoot = root
        val list = (root["workspaces"] as? JsonArray) ?: return emptyList()
        val out = ArrayList<Stored>()
        for (element in list) {
            val obj = element as? JsonObject ?: continue
            val id = obj.string("id") ?: continue
            val name = obj.string("name") ?: continue
            val kind = when (obj.string("kind")) {
                "private" -> WorkspaceKind.PRIVATE
                "folder" -> WorkspaceKind.FOLDER
                else -> continue
            }
            out.add(
                Stored(
                    id = id,
                    name = name,
                    color = WorkspaceIcons.cleanColor(obj.string("color")),
                    icon = WorkspaceIcons.toNotebookIcon(obj.string("icon")),
                    kind = kind,
                    folderUri = obj.string("folderUri"),
                    folderName = obj.string("folderName"),
                    raw = obj,
                ),
            )
        }
        return out
    }

    /** Writes the list atomically: a temporary file next to it, synced, then renamed over it. */
    fun write(records: List<Stored>) {
        val out = LinkedHashMap<String, JsonElement>(lastRoot ?: emptyMap())
        out["id"] = JsonPrimitive("list")
        out["version"] = JsonPrimitive(1)
        out["workspaces"] = JsonArray(records.map { it.toJson() })
        val root = JsonObject(out)
        val text = root.toString()
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, Names.tempName())
        try {
            FileOutputStream(temp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) fail(ErrorCode.UNKNOWN, "Could not save the list of workspaces.")
            }
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    private fun JsonObject.string(key: String): String? = jsonString(this, key)
}

/** The string value of a JSON field; null when it is missing or not a string. */
internal fun jsonString(obj: JsonObject, key: String): String? {
    val value = obj[key] as? JsonPrimitive ?: return null
    return if (value.isString) value.content else null
}
