package org.totschnig.webdav.sync.client

import java.io.IOException
import java.net.HttpURLConnection.HTTP_BAD_METHOD
import java.net.HttpURLConnection.HTTP_CREATED
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_NOT_IMPLEMENTED
import java.net.HttpURLConnection.HTTP_NO_CONTENT
import java.net.HttpURLConnection.HTTP_OK
import java.net.HttpURLConnection.HTTP_PRECON_FAILED
import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import org.totschnig.myexpenses.sync.partydebt.PartyDebtStore

/** Root-file updates are independent of per-account WebDAV locks and sequence numbers. */
internal class ConditionalRootFile(
    client: OkHttpClient,
    private val url: HttpUrl,
    mimeType: String,
    private val pause: (Long) -> Unit = Thread::sleep
) : PartyDebtStore {
    private val mediaType = mimeType.toMediaType()
    private val http = client.newBuilder().apply {
        interceptors().removeAll { it is HttpLoggingInterceptor }
        networkInterceptors().removeAll { it is HttpLoggingInterceptor }
        cache(null)
        followRedirects(false)
        retryOnConnectionFailure(false)
    }.build()

    private var verified = false

    @Volatile
    private var disabled = false

    override fun read(): PartyDebtStore.Resource? {
        if (disabled) unsupported()
        return get(url)
    }

    override fun write(expectedTag: String?, bytes: ByteArray): Boolean {
        require(bytes.size <= PartyDebtStore.MAX_STORED_BYTES)
        if (expectedTag != null) checkedTag(expectedTag)
        verifyConditions()
        return put(url, expectedTag, bytes, mediaType)
    }

    private fun request(target: HttpUrl) = Request.Builder()
        .url(target)
        .header("Cache-Control", "no-cache, no-store")
        .header("Accept-Encoding", "identity")

    // Apache marks the ETag of a file as weak during the first second after it was modified.
    private fun get(target: HttpUrl): PartyDebtStore.Resource? {
        repeat(WEAK_TAG_RETRIES) {
            http.newCall(request(target).build()).execute().use { response ->
                if (!response.hasWeakTag()) return resourceOrNull(response)
            }
            pause(WEAK_TAG_WAIT_MILLIS)
        }
        return http.newCall(request(target).build()).execute().use(::resourceOrNull)
    }

    private fun Response.hasWeakTag() = header("ETag")?.startsWith("W/") == true

    private fun resourceOrNull(response: Response): PartyDebtStore.Resource? =
        when (response.code) {
            HTTP_NOT_FOUND -> null
            HTTP_OK -> readResource(response)
            else -> failed(response.code)
        }

    private fun readResource(response: Response): PartyDebtStore.Resource {
        val tag = checkedTag(response.headers("ETag").singleOrNull())
        val limit = PartyDebtStore.MAX_STORED_BYTES.toLong()
        val body = response.body
        if (body.contentLength() > limit || body.source().request(limit + 1)) {
            throw IOException("Shared file too large")
        }
        return PartyDebtStore.Resource(tag, body.bytes())
    }

    private fun checkedTag(value: String?): String {
        if (value == null || !strongTag.matches(value)) unsupported()
        return value
    }

    private fun put(
        target: HttpUrl,
        tag: String?,
        contents: ByteArray,
        type: MediaType
    ): Boolean {
        val builder = request(target).put(contents.toRequestBody(type))
        if (tag == null) builder.header("If-None-Match", "*") else builder.header("If-Match", tag)
        return http.newCall(builder.build()).execute().use { response ->
            when (response.code) {
                HTTP_OK, HTTP_CREATED, HTTP_NO_CONTENT -> true
                HTTP_PRECON_FAILED -> false
                else -> failed(response.code)
            }
        }
    }

    // Some servers accept but ignore condition headers. Test both negative cases on a random,
    // disposable sibling before the first live PUT. No financial data is used in this check.
    @Synchronized
    private fun verifyConditions() {
        if (disabled) unsupported()
        if (verified) return
        val id = UUID.randomUUID().toString()
        val probe = requireNotNull(url.resolve(".myexpenses-$id"))
        val first = id.encodeToByteArray()
        val next = "$id-2".encodeToByteArray()
        val type = "application/octet-stream".toMediaType()
        // A server can reject stale replacements yet incorrectly create a missing resource.
        val createdByReplace = put(probe, "\"missing\"", first, type)
        if (!createdByReplace && !put(probe, null, first, type)) unsupported()
        try {
            if (createdByReplace) unsupported()
            val original = verifyProbe(probe, first)
            if (put(probe, null, next, type)) unsupported()
            if (!put(probe, original, next, type)) unsupported()
            val updated = verifyProbe(probe, next)
            if (original == updated || put(probe, original, first, type)) unsupported()
            verifyProbe(probe, next)
        } finally {
            // This random URL was created by this invocation and is never the shared file.
            val cleanup = request(probe).delete().header("If-Match", "*").build()
            http.newCall(cleanup).execute().use {
                if (!it.isSuccessful && it.code != HTTP_NOT_FOUND) failed(it.code)
            }
        }
        verified = true
    }

    private fun verifyProbe(probe: HttpUrl, expected: ByteArray): String {
        val resource = get(probe) ?: unsupported()
        if (!resource.bytes.contentEquals(expected)) unsupported()
        return resource.etag
    }

    private fun failed(code: Int): Nothing = when (code) {
        HTTP_BAD_METHOD, HTTP_NOT_IMPLEMENTED -> unsupported()
        else -> throw IOException("Shared file request failed (HTTP $code)")
    }

    private fun unsupported(): Nothing {
        disabled = true
        throw PartyDebtStore.Unsupported()
    }

    private companion object {
        const val WEAK_TAG_RETRIES = 2
        const val WEAK_TAG_WAIT_MILLIS = 1100L
        val strongTag = Regex("\"[!#-~]*\"")
    }
}
