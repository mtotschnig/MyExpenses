package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject
import kotlin.Result.Companion.failure
import kotlin.Result.Companion.success
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.internal.closeQuietly
import okio.BufferedSink
import okio.source
import org.totschnig.myexpenses.BuildConfig
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.dialog.getDisplayName
import org.totschnig.myexpenses.preference.DecryptionException
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.SecurePreferenceDataStore
import org.totschnig.myexpenses.preference.setWebUiActive
import org.totschnig.myexpenses.util.AppDirHelper
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.enumValueOrNull
import org.totschnig.myexpenses.util.io.calculateSize
import org.totschnig.myexpenses.util.io.getMimeType
import timber.log.Timber

class BaseFunctionalityViewModel(application: Application) :
    ContentResolvingAndroidViewModel(application) {
    enum class Scheme { MAILTO, HTTP, HTTPS; }

    @Inject
    lateinit var okHttpBuilder: OkHttpClient.Builder

    @Inject
    lateinit var securePreferenceDataStore: SecurePreferenceDataStore

    private val _shareResult: MutableStateFlow<Result<Scheme?>?> = MutableStateFlow(null)
    val shareResult: StateFlow<Result<Scheme?>?> = _shareResult
    fun messageShown() {
        _shareResult.update {
            null
        }
    }

    fun share(ctx: Context, uriList: List<Uri>, target: String, mimeType: String) {
        viewModelScope.launch(coroutineDispatcher) {
            _shareResult.update {
                if ("" == target) {
                    handleGeneric(ctx, uriList, mimeType)
                } else {
                    val uri = parseUri(target)
                    if (uri == null) {
                        complain(ctx.getString(R.string.ftp_uri_malformed, target))
                    } else {
                        when (val scheme = enumValueOrNull<Scheme>(uri.scheme.uppercase())) {
                            Scheme.MAILTO -> handleMailto(ctx, uriList, mimeType, uri)

                            Scheme.HTTP, Scheme.HTTPS -> handleHttp(
                                uriList,
                                target
                            ).also { result ->
                                result.onFailure {
                                    if (BuildConfig.DEBUG || it !is IOException) {
                                        CrashHandler.report(it)
                                    }
                                }
                            }.map { scheme }

                            null -> complain(
                                ctx.getString(
                                    R.string.share_scheme_not_supported,
                                    uri.scheme
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun handleHttp(fileUris: List<Uri>, target: String): Result<Unit> =
        runCatching {
            for (uri in fileUris) {
                val resourceName = contentResolver.getDisplayName(uri)
                val requestBody: RequestBody = object : RequestBody() {
                    override fun contentLength(): Long = calculateSize(contentResolver, uri)

                    override fun contentType() = getMimeType(resourceName).toMediaTypeOrNull()

                    @Throws(IOException::class)
                    override fun writeTo(sink: BufferedSink) {
                        //noinspection Recycle
                        val source = (
                            contentResolver.openInputStream(uri)
                                ?: throw IOException("Could not read $uri")
                            ).source()
                        try {
                            sink.writeAll(source)
                        } finally {
                            source.closeQuietly()
                        }
                    }
                }

                val builder: Request.Builder = Request.Builder()

                val credentials = target.toUri().userInfo
                    ?.split(":", limit = 2)
                    ?.takeIf { it.size == 2 }
                    ?: run {
                        val userName = try {
                            securePreferenceDataStore.getString(
                                prefHandler.getKey(PrefKey.SHARE_TARGET_USERNAME),
                                null
                            )
                        } catch (_: DecryptionException) {
                            null
                        }
                        val passWord = try {
                            securePreferenceDataStore.getString(
                                prefHandler.getKey(PrefKey.SHARE_TARGET_PASSWORD),
                                null
                            )
                        } catch (_: DecryptionException) {
                            null
                        }
                        if (!userName.isNullOrBlank()) {
                            listOf(userName, passWord.orEmpty())
                        } else {
                            null
                        }
                    }

                credentials?.let { (username, password) ->
                    builder.header("Authorization", Credentials.basic(username, password))
                }

                builder
                    .put(requestBody)
                    .url(
                        target.toHttpUrl().newBuilder().username("").password("")
                            .addPathSegment(resourceName).build()
                    )

                val response: Response = okHttpBuilder.build().newCall(builder.build()).execute()

                if (response.isSuccessful) {
                    response.body.let {
                        Timber.i(it.string())
                    }
                } else {
                    throw IOException("FAILURE: ${response.code}")
                }
            }
        }

    private fun handleGeneric(
        ctx: Context,
        fileUris: List<Uri>,
        mimeType: String
    ): Result<Scheme?> {
        val intent = buildIntent(ctx, fileUris, mimeType, null)
        if (Utils.isIntentAvailable(ctx, intent)) {
            // we launch the chooser in order to make action more explicit
            ctx.startActivity(Intent.createChooser(intent, ctx.getString(R.string.share_sending)))
        } else {
            return complain("No app for sharing found")
        }
        return success(null)
    }

    private fun handleMailto(
        ctx: Context,
        fileUris: List<Uri>,
        mimeType: String,
        uri: URI
    ): Result<Scheme> {
        val intent = buildIntent(ctx, fileUris, mimeType, uri.schemeSpecificPart)
        if (Utils.isIntentAvailable(ctx, intent)) {
            ctx.startActivity(intent)
        } else {
            return complain(ctx.getString(R.string.no_app_handling_email_available))
        }
        return success(Scheme.MAILTO)
    }

    private fun complain(string: String): Result<Scheme> = failure(Throwable(string))

    companion object {
        fun parseUri(target: String): URI? {
            if ("" != target) {
                try {
                    val uri = URI(target)
                    val scheme = uri.scheme
                    // strangely for mailto URIs getHost returns null,
                    // so we make sure that mailto URIs handled as valid
                    if (scheme != null && ("mailto" == scheme || uri.host != null)) {
                        return uri
                    }
                } catch (_: URISyntaxException) {
                }
            }
            return null
        }

        @VisibleForTesting
        fun buildIntent(
            ctx: Context,
            fileUris: List<Uri>,
            mimeType: String?,
            emailAddress: String?
        ) = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                ArrayList(fileUris.map { uri: Uri -> AppDirHelper.ensureContentUri(uri, ctx) })
            )
            type = mimeType
            if (emailAddress != null) {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(emailAddress))
            }
            putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.app_name))
        }
    }

    fun cleanupOrigFile(originalUri: Uri) {
        if (originalUri.authority == AppDirHelper.getFileProviderAuthority(getApplication())) {
            viewModelScope.launch(coroutineContext()) {
                contentResolver.delete(originalUri, null, null)
            }
        }
    }

    fun toggleWebUi(enabled: Boolean) {
        viewModelScope.launch {
            dataStore.setWebUiActive(enabled)
        }
    }
}
