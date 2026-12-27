package com.rnote.android.workspace

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The saved list of workspaces, in a JSON file. The file holds `{"id":"list","version":1,
 * "workspaces":[...]}` with the field names of the web store, plus the tree Uri of a picked folder.
 * Unknown fields of the file and of every workspace survive a round trip: the document is edited as
 * a JSON tree, so only known fields are read and written. An entry the app does not show (an
 * unknown kind, a missing field) is kept as it was.
 *
 * A damaged file is never replaced: it is kept under a backup name next to it, and [damaged] says
 * so, so the caller can find the private workspaces again from their folders.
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

    /** The `workspaces` entries as read, in order: unknown or damaged entries included. */
    private var entries: List<JsonElement> = emptyList()

    /** The ids that parsed as a workspace, so a removed one is dropped and an unknown one is kept. */
    private var knownIds: Set<String> = emptySet()

    /** True when the last read found a damaged file, which was kept under a backup name. */
    var damaged: Boolean = false
        private set

    /** True when the list file is there. */
    val exists: Boolean get() = file.exists()

    /**
     * Reads the list. A missing file is an empty list. A file that can not be read fails with an
     * error: it is not known what it held. A damaged file is kept under a backup name next to it
     * and the list is empty; [damaged] says so.
     */
    fun read(): List<Stored> {
        damaged = false
        lastRoot = null
        entries = emptyList()
        knownIds = emptySet()
        if (!file.exists()) return emptyList()
        val text = try {
            file.readText()
        } catch (error: IOException) {
            throw Fail(ErrorCode.UNKNOWN, "Could not read the list of workspaces: ${error.message ?: "the file can not be read"}.")
        }
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            quarantine()
            return emptyList()
        }
        val list = (root["workspaces"] as? JsonArray) ?: run {
            quarantine()
            return emptyList()
        }
        lastRoot = root
        entries = list
        val out = ArrayList<Stored>()
        val known = HashSet<String>()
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
            known.add(id)
        }
        knownIds = known
        return out
    }

    /**
     * Keeps a damaged list under a backup name and reports it, so nothing it held is lost. When
     * the backup can not be made (the bytes can not be copied and the file can not be moved aside),
     * the damage is not reported as recovered: the read fails, so the damaged list is never
     * replaced by an empty one.
     */
    private fun quarantine() {
        damaged = true
        val backup = File(file.parentFile, "${file.name}.damaged-${System.currentTimeMillis()}")
        try {
            if (!file.renameTo(backup)) {
                // Could not move it aside: keep the bytes next to it under another name.
                backup.writeText(file.readText())
            }
        } catch (error: Exception) {
            damaged = false
            throw Fail(ErrorCode.UNKNOWN, "Could not read the list of workspaces: the damaged file could not be kept as a backup.")
        }
        entries = emptyList()
        knownIds = emptySet()
    }

    /**
     * Writes the list atomically: a temporary file next to it, synced, then renamed over it. The
     * original order is kept; entries that were in the file but are not shown are written back as
     * they were; a workspace that was removed is dropped. A rename that fails never deletes the
     * old file.
     */
    fun write(records: List<Stored>) {
        val byId = records.associateBy { it.id }
        val written = ArrayList<JsonElement>()
        val seen = HashSet<String>()
        for (element in entries) {
            val obj = element as? JsonObject
            val id = obj?.let { jsonString(it, "id") }
            val updated = id?.let { byId[it] }
            when {
                updated != null -> {
                    written.add(updated.toJson())
                    seen.add(updated.id)
                }
                obj != null && id != null && id in knownIds -> {
                    // A workspace that was removed.
                }
                else -> written.add(element)
            }
        }
        for (record in records) if (record.id !in seen) written.add(record.toJson())
        val out = LinkedHashMap<String, JsonElement>(lastRoot ?: emptyMap())
        out["id"] = JsonPrimitive("list")
        out["version"] = JsonPrimitive(1)
        out["workspaces"] = JsonArray(written)
        val text = JsonObject(out).toString()
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, Names.tempName())
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            if (!temp.renameTo(file)) fail(ErrorCode.UNKNOWN, "Could not save the list of workspaces.")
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

/** The names of the backup files a damaged list left behind; never listed as notes. */
internal fun isMetaBackup(name: String): Boolean = name.startsWith("workspaces.json.damaged-")
