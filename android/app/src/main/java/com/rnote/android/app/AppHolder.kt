package com.rnote.android.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the open notes when the system makes the activity anew, and saves them when it is gone. */
class AppHolder(app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started: Job? = null
    private var answer: CompletableDeferred<Uri?>? = null

    /** Shows a window of the system. Set by the activity. */
    var launch: ((Intent) -> Unit)? = null

    val model = AppModel(app, scope, object : Pickers {
        override suspend fun folder() = ask(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))

        override suspend fun open(types: List<String>) = ask(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(types.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray()),
        )

        override suspend fun create(name: String, type: String) = ask(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(type).putExtra(Intent.EXTRA_TITLE, name),
        )
    })

    private suspend fun ask(intent: Intent): Uri? {
        val launch = launch ?: return null
        answer?.complete(null)
        val own = CompletableDeferred<Uri?>().also { answer = it }
        launch(
            intent.addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            ),
        )
        return own.await()
    }

    fun answered(uri: Uri?) {
        answer?.complete(uri)
        answer = null
    }

    /** Only the first call does something. */
    fun start(file: Uri?) {
        if (started != null) return
        val before = closing
        started = scope.launch {
            // The notes of the window before have to be written before they are read
            before?.join()
            model.start(file)
        }
    }

    fun use(file: Uri) {
        scope.launch {
            started?.join()
            model.use(file)
        }
    }

    fun hidden() {
        if (model.ready) scope.launch { model.hidden() }
    }

    override fun onCleared() {
        launch = null
        closing = scope.launch {
            try {
                if (model.ready) model.hidden()
            } finally {
                model.close()
            }
        }.also { it.invokeOnCompletion { scope.cancel() } }
    }

    companion object {
        internal var closing: Job? = null
            private set
    }
}
