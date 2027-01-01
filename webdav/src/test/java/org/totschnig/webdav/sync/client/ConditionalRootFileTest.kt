package org.totschnig.webdav.sync.client

import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.net.HttpURLConnection.HTTP_CREATED
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_NO_CONTENT
import java.net.HttpURLConnection.HTTP_OK
import java.net.HttpURLConnection.HTTP_PRECON_FAILED
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import okio.Buffer
import org.junit.Assert.assertThrows
import org.junit.Test
import org.totschnig.myexpenses.sync.partydebt.PartyDebtStore

class ConditionalRootFileTest {
    private val url = "https://example.invalid/sync/parties-debts-v1.json".toHttpUrl()
    private val original = "synthetic payload".encodeToByteArray()
    private val updated = "changed payload".encodeToByteArray()
    private val server = Server()
    private val logs = mutableListOf<String>()
    private val logger = HttpLoggingInterceptor { logs.add(it) }.apply {
        level = HttpLoggingInterceptor.Level.BODY
    }
    private val client = OkHttpClient.Builder()
        .addInterceptor(logger)
        .addInterceptor(server)
        .build()

    private val pauses = mutableListOf<Long>()

    private fun store() = ConditionalRootFile(client, url, "application/json") { pauses.add(it) }

    @Test
    fun createsAndReplacesTheRootResourceWithoutLoggingOrUsingAccountLocks() {
        val file = store()
        assertThat(server.requests).isEmpty()
        assertThat(file.read()).isNull()
        assertThat(file.write(null, original)).isTrue()
        val saved = requireNotNull(file.read())
        assertThat(saved.bytes).isEqualTo(original)
        assertThat(file.write(null, updated)).isFalse()
        assertThat(file.write(saved.etag, updated)).isTrue()
        assertThat(file.write(saved.etag, original)).isFalse()
        assertThat(file.read()?.bytes).isEqualTo(updated)
        assertThat(server.files.keys).containsExactly(url.encodedPath)
        val writes = server.requests.filter { it.url == url && it.method == "PUT" }
        assertThat(writes.first().header("If-None-Match")).isEqualTo("*")
        assertThat(writes.last().header("If-Match")).isEqualTo(saved.etag)
        assertThat(writes.last().header("If")).isNull()
        assertThat(logs).isEmpty()
    }

    @Test
    fun unsafeServersAreDisabledBeforeAnyFinancialWrite() {
        for (ignored in listOf("If-Match", "If-None-Match", "missing", "stale")) {
            server.ignored = ignored
            val file = store()
            assertThrows(PartyDebtStore.Unsupported::class.java) { file.write(null, original) }
            val count = server.requests.size
            assertThrows(PartyDebtStore.Unsupported::class.java) { file.write(null, original) }
            assertThat(server.requests).hasSize(count)
            assertThat(server.requests.none { it.url == url }).isTrue()
            assertThat(server.files).isEmpty()
        }
    }

    @Test
    fun absentWeakAndMalformedTagsCannotAuthorizeReplacement() {
        val file = store()
        file.write(null, original)
        val multiple = """"one","two""""
        for (value in listOf(null, "W/\"weak\"", "bare", "*", multiple)) {
            server.tag = value
            assertThrows(PartyDebtStore.Unsupported::class.java) { store().read() }
        }
        assertThat(server.files.getValue(url.encodedPath).bytes).isEqualTo(original)
    }

    @Test
    fun tagThatIsWeakRightAfterAWriteIsReadAgainUntilStrong() {
        server.weakReadsAfterWrite = 1
        val file = store()
        assertThat(file.write(null, original)).isTrue()
        val saved = requireNotNull(file.read())
        assertThat(saved.etag).doesNotContain("W/")
        assertThat(saved.bytes).isEqualTo(original)
        assertThat(file.write(saved.etag, updated)).isTrue()
        assertThat(file.write(saved.etag, original)).isFalse()
        assertThat(file.read()?.bytes).isEqualTo(updated)
        assertThat(pauses).hasSize(4)
    }

    @Test
    fun contentReplacedWhileWaitingIsReturnedWithItsOwnTag() {
        val file = store()
        file.write(null, original)
        val first = requireNotNull(file.read()).etag
        server.weakReadsAfterWrite = 1
        file.write(first, original)
        val waiting = ConditionalRootFile(client, url, "application/json") {
            server.weakReadsAfterWrite = 0
            server.replace(url, updated)
        }
        val current = requireNotNull(waiting.read())
        assertThat(current.bytes).isEqualTo(updated)
        assertThat(file.write(current.etag, original)).isTrue()
    }

    @Test
    fun authorizationErrorIsNotReportedAsAnAbsentDocument() {
        server.denied = true
        assertThrows(IOException::class.java) { store().read() }
        assertThat(server.requests.single().method).isEqualTo("GET")
    }

    @Test
    fun twoClientsRacingTheSameTagHaveExactlyOneWinner() {
        val first = store()
        val second = store()
        first.write(null, original)
        val version = requireNotNull(first.read()).etag
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writes = listOf(first, second).mapIndexed { index, file ->
                pool.submit<Boolean> {
                    start.await()
                    file.write(version, byteArrayOf(index.toByte()))
                }
            }
            start.countDown()
            val results = writes.map { it.get(10, TimeUnit.SECONDS) }
            assertThat(results).containsExactly(true, false)
            assertThat(first.read()?.bytes).isEqualTo(byteArrayOf(results.indexOf(true).toByte()))
        } finally {
            pool.shutdownNow()
        }
    }

    // In-process WebDAV endpoint. Evaluate the precondition and commit the body atomically.
    private class Server : Interceptor {
        val requests = mutableListOf<Request>()
        val files = mutableMapOf<String, PartyDebtStore.Resource>()
        var ignored: String? = null
        var denied = false
        var tag: String? = "normal"
        var weakReadsAfterWrite = 0
        private var weakReads = 0
        private var revision = 0

        fun replace(url: HttpUrl, bytes: ByteArray) = store(url.encodedPath, bytes)

        @Synchronized
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests.add(request)
            val path = request.url.encodedPath
            val stored = files[path]
            val response = Response.Builder().request(request)
                .protocol(Protocol.HTTP_1_1).message("test").body(byteArrayOf().toResponseBody())
            val code = when {
                denied -> HTTP_UNAUTHORIZED

                request.method == "PUT" -> put(request, stored)

                stored == null -> HTTP_NOT_FOUND

                request.method == "DELETE" -> {
                    files.remove(path)
                    HTTP_NO_CONTENT
                }

                else -> {
                    val sent = if (tag == "normal") currentTag(stored) else tag
                    sent?.let { response.header("ETag", it) }
                    response.body(stored.bytes.toResponseBody())
                    HTTP_OK
                }
            }
            return response.code(code).build()
        }

        private fun put(request: Request, stored: PartyDebtStore.Resource?): Int {
            val create = request.header("If-None-Match") == "*"
            val expected = request.header("If-Match")
            val exists = create && stored != null && ignored != "If-None-Match"
            val skipMatch = ignored == "If-Match" ||
                ignored == (if (stored == null) "missing" else "stale")
            val stale = expected != null && expected != stored?.etag && !skipMatch
            if (exists || stale) return HTTP_PRECON_FAILED
            val body = Buffer()
            requireNotNull(request.body).writeTo(body)
            val bytes = body.readByteArray()
            store(request.url.encodedPath, bytes)
            return if (stored == null) HTTP_CREATED else HTTP_NO_CONTENT
        }

        private fun store(path: String, bytes: ByteArray) {
            files[path] = PartyDebtStore.Resource("\"${++revision}\"", bytes)
            weakReads = weakReadsAfterWrite
        }

        private fun currentTag(stored: PartyDebtStore.Resource) =
            if (weakReads-- > 0) "W/${stored.etag}" else stored.etag
    }
}
