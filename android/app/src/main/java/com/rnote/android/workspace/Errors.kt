package com.rnote.android.workspace

import kotlinx.coroutines.CancellationException
import java.io.FileNotFoundException
import java.io.IOException

/** The kinds of problem the workspace storage reports. The codes are the ones of the web store. */
enum class ErrorCode {
    INVALID_NAME,
    RESERVED_NAME,
    NAME_TAKEN,
    UNSUPPORTED,
    PERMISSION_DENIED,
    CANCELLED,
    NEEDS_PERMISSION,
    WORKSPACE_NOT_FOUND,
    FOLDER_NOT_FOUND,
    FILE_NOT_FOUND,
    INVALID_MOVE,
    CONFLICT,
    /** Someone else changed the file after it was read. */
    MODIFIED,
    NO_SPACE,
    TOO_BIG,
    CORRUPT,
    READ_ONLY,
    NOT_EMPTY,
    /** A written file did not read back as the bytes that were written. Keep the recovery copy. */
    VERIFY_FAILED,
    UNKNOWN;

    /** The code string the web store uses. */
    val wire: String get() = name.lowercase().replace('_', '-')
}

/** The one exception type of the workspace storage. [message] is a sentence for the user. */
class WorkspaceException(
    val code: ErrorCode,
    override val message: String,
    val entryName: String? = null,
) : Exception(message)

/**
 * What a file system layer raises before the store turns it into a [WorkspaceException].
 * [copyMade] is true when a move made its complete copy but could not remove the original.
 */
internal class Fail(
    val code: ErrorCode,
    override val message: String,
    val entryName: String? = null,
    val copyMade: Boolean = false,
) : Exception(message)

internal fun fail(code: ErrorCode, message: String, entryName: String? = null): Nothing = throw Fail(code, message, entryName)

internal fun wsError(code: ErrorCode, message: String, entryName: String? = null): Nothing = fail(code, message, entryName)

/** The code for a failure of a file operation. */
internal fun codeOf(error: Throwable): ErrorCode = when {
    error is Fail -> error.code
    error is WorkspaceException -> error.code
    error is FileNotFoundException -> ErrorCode.FILE_NOT_FOUND
    error is IOException && error.message != null && isNoSpace(error.message!!) -> ErrorCode.NO_SPACE
    else -> ErrorCode.UNKNOWN
}

private fun isNoSpace(message: String): Boolean {
    val lower = message.lowercase()
    return "no space" in lower || "enospc" in lower
}

/** Runs an operation and turns any failure into a [WorkspaceException]. */
internal inline fun <T> guarded(whileDoing: String, subject: String? = null, work: () -> T): T =
    try {
        work()
    } catch (error: WorkspaceException) {
        throw error
    } catch (error: Fail) {
        throw WorkspaceException(error.code, error.message, error.entryName)
    } catch (error: SecurityException) {
        val quoted = subject?.let { " \"$it\"" } ?: ""
        throw WorkspaceException(ErrorCode.PERMISSION_DENIED, "Could not $whileDoing$quoted: the app is not allowed to.", subject)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val quoted = subject?.let { " \"$it\"" } ?: ""
        val detail = error.message?.takeIf { it.isNotBlank() } ?: "an unexpected error"
        throw WorkspaceException(codeOf(error), "Could not $whileDoing$quoted: $detail.", subject)
    }
