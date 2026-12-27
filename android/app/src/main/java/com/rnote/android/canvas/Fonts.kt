package com.rnote.android.canvas

import android.content.Context
import com.rnote.android.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The fonts of the app. They belong to all documents. */
object Fonts {
    /** Large files for Chinese, Japanese and Korean, only loaded when a text needs them. */
    private const val CJK = "NotoSansCJK"
    private val lock = Mutex()
    private val loaded = HashSet<String>()

    suspend fun load(context: Context) {
        val files = withContext(Dispatchers.IO) {
            context.assets.list("")!!.filter { it.endsWith(".ttf") && !it.startsWith(CJK) }
        }
        load(context, files)
    }

    /** Returns whether there is a new one. Every engine needs `fontsChanged` then. */
    suspend fun load(context: Context, files: List<String>): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val new = files.filter { it !in loaded }
            for (file in new) {
                Engine.addFont(context.assets.open(file).use { it.readBytes() })
                loaded += file
            }
            new.isNotEmpty()
        }
    }
}
