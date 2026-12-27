package com.rnote.android.app

import com.rnote.android.canvas.RecoveryData
import com.rnote.android.engine.Snapshot
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Copies of unsaved work, for the case that the app ends before it is saved.
 *
 * Every open note has a folder with the document and one file for each of its images. Images make up
 * most of a document and never change, so each is written once.
 */
class Recovery(private val root: File) {
    /** [label] is what the app stored with it. */
    class Unsaved(val id: String, val time: Long, val label: String)

    class Content(val document: Snapshot, val images: Map<Long, ByteArray>)

    private val lock = Mutex()

    /** Folders of notes that are open now. */
    private val used = HashSet<String>()

    private suspend fun <T> work(block: () -> T): T =
        withContext(NonCancellable + Dispatchers.IO) { lock.withLock { block() } }

    /** The copy of one open note. */
    inner class Copy {
        private val id = UUID.randomUUID().toString()
        private val images = HashSet<Long>()
        private var removed = false

        /** The images that are stored already. */
        val known: Set<Long> get() = images.toSet()

        suspend fun write(data: RecoveryData, label: String) = work {
            data.document.use { document ->
                if (removed) return@work
                used += id
                val folder = File(root, id)
                check(folder.isDirectory || folder.mkdirs()) { "The folder for recovery can not be created." }
                // Images first, so that a document never refers to a missing one
                for ((key, pixels) in data.images) replace(File(folder, IMAGE + key)) { it.write(pixels) }
                replace(File(folder, DOCUMENT)) {
                    val text = label.toByteArray()
                    it.writeInt(text.size)
                    it.write(text)
                    it.write(document.write())
                }
                images += data.images.keys
            }
        }

        /** The note is saved, or the user does not want it. Later writes do nothing. */
        suspend fun remove() = work {
            removed = true
            File(root, id).deleteRecursively()
            used -= id
        }
    }

    /** Copies of notes that are not open, newest first. */
    suspend fun find(): List<Unsaved> = work {
        root.listFiles().orEmpty().filter { it.isDirectory && it.name !in used }.mapNotNull { folder ->
            val file = File(folder, DOCUMENT)
            val label = runCatching { open(file).use(::readLabel) }.getOrNull()
            // Without a document there is nothing to restore
            if (label == null) folder.deleteRecursively()
            label?.let { Unsaved(folder.name, file.lastModified(), it) }
        }.sortedByDescending { it.time }
    }

    suspend fun read(id: String): Content = work {
        val folder = File(root, id)
        val document = open(File(folder, DOCUMENT)).use {
            readLabel(it)
            it.readBytes()
        }
        val images = folder.listFiles().orEmpty().filter { it.name.startsWith(IMAGE) }.mapNotNull { file ->
            file.name.removePrefix(IMAGE).toLongOrNull()?.let { it to file.readBytes() }
        }
        Content(Snapshot.read(document), images.toMap())
    }

    suspend fun discard(id: String) = work<Unit> {
        if (id !in used) File(root, id).deleteRecursively()
    }

    private fun open(file: File) = DataInputStream(file.inputStream().buffered())

    private fun readLabel(input: DataInputStream): String {
        val length = input.readInt()
        check(length in 0..MAX_LABEL) { "The recovery copy is damaged." }
        return String(ByteArray(length).also(input::readFully))
    }

    /** Either the old or the new content is there, whatever happens meanwhile. */
    private fun replace(file: File, write: (DataOutputStream) -> Unit) {
        val new = File(file.path + ".new")
        FileOutputStream(new).use { stream ->
            DataOutputStream(stream.buffered()).apply(write).flush()
            stream.fd.sync()
        }
        check(new.renameTo(file)) { "The recovery copy can not be replaced." }
    }

    private companion object {
        const val DOCUMENT = "document"
        const val IMAGE = "image-"
        const val MAX_LABEL = 1 shl 20
    }
}
