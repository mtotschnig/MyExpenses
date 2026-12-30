package org.totschnig.myexpenses.exception

import android.net.Uri
import java.io.IOException

class ExternalStorageNotAvailableException : IllegalStateException()

class AppRestartRequiredException(cause: Throwable? = null) : IllegalStateException(cause)

class UnknownPictureSaveException(var pictureUri: Uri, var homeUri: Uri, e: IOException) :
    java.lang.IllegalStateException(e)

sealed class AttachmentSaveException(
    val stage: String,
    val sourceScheme: String?,
    val sourceAuthority: String?,
    val mimeType: String?,
    val destAuthority: String?,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause) {
    fun toCustomData(): Map<String, String> = mapOf(
        "attachmentStage" to stage,
        "attachmentSourceScheme" to (sourceScheme ?: "null"),
        "attachmentSourceAuthority" to (sourceAuthority ?: "null"),
        "attachmentMimeType" to (mimeType ?: "null"),
        "attachmentDestAuthority" to (destAuthority ?: "null")
    )

    companion object {
        internal fun formatMessage(
            prefix: String,
            target: String?,
            detail: String?
        ): String = "$prefix ${target ?: "unknown"}: $detail"
    }
}

class AttachmentSourceReadException(
    sourceScheme: String?,
    sourceAuthority: String?,
    mimeType: String?,
    destAuthority: String?,
    cause: Throwable? = null
) : AttachmentSaveException(
    stage = "open_input",
    sourceScheme = sourceScheme,
    sourceAuthority = sourceAuthority,
    mimeType = mimeType,
    destAuthority = destAuthority,
    message = formatMessage(
        "Could not open attachment from",
        sourceAuthority ?: sourceScheme,
        cause?.message ?: "null stream"
    ),
    cause = cause
)

class AttachmentDestinationWriteException(
    sourceScheme: String?,
    sourceAuthority: String?,
    mimeType: String?,
    destAuthority: String?,
    cause: Throwable? = null
) : AttachmentSaveException(
    stage = "open_output",
    sourceScheme = sourceScheme,
    sourceAuthority = sourceAuthority,
    mimeType = mimeType,
    destAuthority = destAuthority,
    message = formatMessage(
        "Could not open destination in",
        destAuthority,
        cause?.message ?: "null stream"
    ),
    cause = cause
)

class AttachmentCopyStreamException(
    sourceScheme: String?,
    sourceAuthority: String?,
    mimeType: String?,
    destAuthority: String?,
    cause: IOException
) : AttachmentSaveException(
    stage = "copy_stream",
    sourceScheme = sourceScheme,
    sourceAuthority = sourceAuthority,
    mimeType = mimeType,
    destAuthority = destAuthority,
    message = formatMessage(
        "Failed copying attachment from",
        sourceAuthority ?: sourceScheme,
        cause.message
    ),
    cause = cause
)
