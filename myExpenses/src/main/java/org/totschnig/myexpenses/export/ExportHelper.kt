package org.totschnig.myexpenses.export

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.util.io.displayName

fun createFileFailure(context: Context, parent: DocumentFile, fileName: String) =
    IOException(
        context.getString(
            R.string.io_error_unable_to_create_file,
            fileName,
            parent.displayName
        )
    )
