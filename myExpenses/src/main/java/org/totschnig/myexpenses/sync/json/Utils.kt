package org.totschnig.myexpenses.sync.json

import java.io.InputStream
import kotlinx.serialization.json.Json

object Utils {
    fun getChanges(inputStream: InputStream) =
        getChanges(inputStream.bufferedReader().use { it.readText() })

    fun getChanges(jsonString: String) = Json.decodeFromString<List<TransactionChange>>(jsonString)
}
