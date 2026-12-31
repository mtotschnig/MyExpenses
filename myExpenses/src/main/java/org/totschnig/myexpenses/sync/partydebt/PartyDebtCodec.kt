package org.totschnig.myexpenses.sync.partydebt

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import kotlinx.serialization.json.Json

internal class UnsupportedSnapshotVersion : IllegalArgumentException("Unsupported snapshot version")

internal object PartyDebtCodec {
    const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_DEPTH = 5

    fun encode(snapshot: PartyDebtSnapshot): ByteArray {
        snapshot.validate()
        val bytes = Json.encodeToString(snapshot.canonical()).encodeToByteArray()
        require(bytes.size <= MAX_BYTES) { "Snapshot too large" }
        return bytes
    }

    fun decode(bytes: ByteArray): PartyDebtSnapshot {
        require(bytes.size <= MAX_BYTES) { "Snapshot too large" }
        // Parser exceptions may contain a name, note or a fragment of the input.
        val snapshot = try {
            val text = bytes.decodeToString(throwOnInvalidSequence = true)
            JsonReader(text.reader()).use {
                it.strictness = Strictness.STRICT
                it.checkTokens(0)
                require(it.peek() == JsonToken.END_DOCUMENT)
            }
            Json.decodeFromString<PartyDebtSnapshot>(text)
        } catch (e: UnsupportedSnapshotVersion) {
            throw e
        } catch (_: IOException) {
            malformed()
        } catch (_: IllegalArgumentException) {
            malformed()
        } catch (_: IllegalStateException) {
            malformed()
        }
        snapshot.validate()
        return snapshot.canonical()
    }

    private fun malformed(): Nothing = throw IllegalArgumentException("Malformed snapshot")

    // The Kotlin decoder accepts duplicate keys and quoted numbers. Never silently pick a
    // second version, UUID or amount, or round an exponent into an integer minor unit.
    private fun JsonReader.checkTokens(depth: Int) {
        require(depth <= MAX_DEPTH)
        when (peek()) {
            JsonToken.BEGIN_ARRAY -> {
                beginArray()
                while (hasNext()) checkTokens(depth + 1)
                endArray()
            }

            JsonToken.BEGIN_OBJECT -> {
                beginObject()
                val keys = mutableSetOf<String>()
                while (hasNext()) {
                    val key = nextName()
                    require(keys.add(key))
                    checkField(key, depth)
                }
                endObject()
            }

            else -> skipValue()
        }
    }

    private fun JsonReader.checkField(key: String, depth: Int) {
        when (key) {
            "version", "revision", "date", "amount", "fractionDigits" -> {
                require(peek() == JsonToken.NUMBER)
                val value = nextString().toLong()
                if (key == "version" && depth == 0 && value != 1L) {
                    throw UnsupportedSnapshotVersion()
                }
            }

            "sealed" -> {
                require(peek() == JsonToken.BOOLEAN)
                skipValue()
            }

            else -> checkTokens(depth + 1)
        }
    }
}
