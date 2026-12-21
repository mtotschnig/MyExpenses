package org.totschnig.webui

import android.app.Notification
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_ONE_SHOT
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.gson.gson
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.basic
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.Security
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.di.LocalDateAdapter
import org.totschnig.myexpenses.di.LocalTimeAdapter
import org.totschnig.myexpenses.feature.IWebInputService
import org.totschnig.myexpenses.feature.IWebInputService.Companion.log
import org.totschnig.myexpenses.feature.RESTART_ACTION
import org.totschnig.myexpenses.feature.START_ACTION
import org.totschnig.myexpenses.feature.ServerStateObserver
import org.totschnig.myexpenses.feature.WebUiBinder
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isWebUiActive
import org.totschnig.myexpenses.preference.setWebUiActive
import org.totschnig.myexpenses.util.NotificationBuilderWrapper
import org.totschnig.myexpenses.util.NotificationBuilderWrapper.NOTIFICATION_WEB_UI
import org.totschnig.myexpenses.util.io.getActiveIpAddress
import org.totschnig.myexpenses.util.licence.LicenceHandler

private const val STOP_CLICK_ACTION = "STOP_CLICK_ACTION"

private val CONTENT_SECURITY_POLICY = listOf(
    "default-src 'none'",
    "script-src 'self'",
    "style-src 'self'",
    "img-src 'self'",
    "connect-src 'self'",
    "base-uri 'none'",
    "form-action 'self'",
    "frame-ancestors 'none'"
).joinToString("; ")

class WebInputService : LifecycleService(), IWebInputService {

    @Inject
    lateinit var prefHandler: PrefHandler

    @Inject
    lateinit var dataStore: DataStore<Preferences>

    @Inject
    lateinit var licenceHandler: LicenceHandler

    @Inject
    lateinit var webUiRoutes: WebUiRoutes

    private lateinit var wrappedContext: Context

    private var serverStateObserver: ServerStateObserver? = null

    private var port: Int = 0

    class LocalBinder(private val webInputService: WeakReference<WebInputService>) : WebUiBinder() {
        override fun getService() = webInputService.get()
    }

    private val startupMutex = Mutex()

    override fun onCreate() {
        super.onCreate()
        DaggerWebUiComponent.builder().appComponent((application as MyApplication).appComponent)
            .build().inject(this)
        wrappedContext = (application as MyApplication).wrapContext(this)
        // This shows the notification also if we bind to the service from WebUiViewModel.
        // unfortunately I am not aware of any means to distinguish between being created in the context
        // bindService or startService
        /*        val notification: Notification =
                    NotificationBuilderWrapper.defaultBigTextStyleBuilder(
                        this,
                        getString(R.string.title_webui),
                        "Starting ..."
                    ).build()
                startForeground(NOTIFICATION_WEB_UI, notification)*/

        webUiRoutes.startObserving(lifecycleScope)

        lifecycleScope.launch {
            dataStore.isWebUiActive.collect { active ->
                if (!active) {
                    log("DataStore signaled stop. Shutting down.")
                    startupMutex.withLock {
                        stopServer()
                        stopSelf()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return LocalBinder(WeakReference(this))
    }

    private var server: EmbeddedServer<*, *>? = null

    private var serverAddress: String? = null

    override fun registerObserver(serverStateObserver: ServerStateObserver) {
        this.serverStateObserver = serverStateObserver
        serverAddress?.let { serverStateObserver.postAddress(it) }
    }

    override fun unregisterObserver() {
        this.serverStateObserver = null
    }

    private fun getProtocol(useHttps: Boolean): String = if (useHttps) "https" else "http"

    private fun getAddress(useHttps: Boolean) = getActiveIpAddress(this)?.let {
        "${getProtocol(useHttps)}://$it:$port"
    } ?: "Listening on port $port"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        log("onStartCommand ${intent?.action}")

        val action = intent?.action ?: START_ACTION

        if (action == RESTART_ACTION && server == null) {
            return START_NOT_STICKY
        }

        if (action == START_ACTION || action == RESTART_ACTION) {
            licenceHandler.recordUsage(ContribFeature.WEB_UI)
            if (action == START_ACTION) {
                updateNotification()
            }

            lifecycleScope.launch(Dispatchers.Default + ktorServerExceptionHandler) {
                if (intent == null) {
                    if (!dataStore.isWebUiActive.first()) {
                        // Setting is actually false! Stop everything safely.
                        handleException(IllegalStateException("Web UI not active in settings"))
                        return@launch
                    }
                }
                startupMutex.withLock {
                    val useHttps = prefHandler.getBoolean(PrefKey.WEBUI_HTTPS, false)
                    if (server != null) {
                        if (action == START_ACTION) {
                            log("Web UI already running")
                            return@withLock
                        }
                        stopServer()
                    }
                    port = (9000..9050).firstOrNull { isAvailable(it) }
                        ?: throw IOException("No available port found in range 9000..9050")
                    if (useHttps) {
                        setupBouncyCastle()
                    }
                    server = embeddedServer(
                        if (useHttps) Netty else CIO,
                        configure = {
                            if (useHttps) {
                                log("use https generate certificate")
                                val keystore = generateCertificate(keyAlias = "myKey")
                                sslConnector(
                                    keyStore = keystore,
                                    keyAlias = "myKey",
                                    keyStorePassword = { charArrayOf() },
                                    privateKeyPassword = { charArrayOf() }
                                ) {
                                    port = this@WebInputService.port
                                }
                            } else {
                                connector {
                                    port = this@WebInputService.port
                                }
                            }
                        },
                        module = {
                            install(ContentNegotiation) {
                                gson {
                                    registerTypeAdapter(
                                        LocalDate::class.java,
                                        LocalDateAdapter
                                    )
                                    registerTypeAdapter(
                                        LocalTime::class.java,
                                        LocalTimeAdapter
                                    )
                                }
                            }
                            val passWord = applicationContext.injector.securePreferenceDataStore()
                                .getString(
                                    prefHandler.getKey(PrefKey.WEBUI_PASSWORD),
                                    prefHandler.getString(PrefKey.WEBUI_PASSWORD, "")
                                )
                                .takeIf { !it.isNullOrBlank() }
                            passWord?.let {
                                install(Authentication) {
                                    basic("auth-basic") {
                                        realm = getString(R.string.app_name)
                                        validate { credentials ->
                                            if (MessageDigest.isEqual(
                                                    credentials.password.toByteArray(),
                                                    it.toByteArray()
                                                )
                                            ) {
                                                UserIdPrincipal(credentials.name)
                                            } else {
                                                null
                                            }
                                        }
                                    }
                                }
                            }

                            install(
                                createApplicationPlugin("SecurityHeaders") {
                                    onCallRespond { call, _ ->
                                        call.response.headers.apply {
                                            if (this["X-Content-Type-Options"] == null) {
                                                append("X-Content-Type-Options", "nosniff")
                                            }
                                            if (this["X-Frame-Options"] == null) {
                                                append("X-Frame-Options", "DENY")
                                            }
                                            if (this["Referrer-Policy"] == null) {
                                                append("Referrer-Policy", "no-referrer")
                                            }
                                            if (this["Content-Security-Policy"] == null) {
                                                append(
                                                    "Content-Security-Policy",
                                                    CONTENT_SECURITY_POLICY
                                                )
                                            }
                                        }
                                    }
                                }
                            )

                            install(StatusPages) {
                                exception<Throwable> { call, cause ->
                                    call.respond(
                                        HttpStatusCode.InternalServerError,
                                        "Internal Server Error"
                                    )
                                    IWebInputService.report(cause)
                                    throw cause
                                }
                            }

                            routing {
                                with(webUiRoutes) {
                                    registerRoutes(this@WebInputService, wrappedContext, passWord)
                                }
                            }
                        }
                    ).also { server ->
                        log("starting server")
                        server.start(wait = false)

                        serverAddress = getAddress(useHttps)
                        updateNotification()
                    }
                }
            }
            return START_STICKY
        }
        if (action == STOP_CLICK_ACTION) {
            switchOff()
        }
        return START_NOT_STICKY
    }

    private val ktorServerExceptionHandler = CoroutineExceptionHandler { _, exception ->
        handleException(exception)
    }

    private fun handleException(e: Throwable) {
        IWebInputService.report(e)
        serverStateObserver?.postException(e)
        switchOff()
    }

    private fun switchOff() {
        lifecycleScope.launch {
            dataStore.setWebUiActive(false)
        }
    }

    private fun isAvailable(portNr: Int) = try {
        ServerSocket(portNr).close()
        true
    } catch (_: IOException) {
        false
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun stopServer() = if (server != null) {
        server?.stop(0, 0)
        server = null
        serverAddress = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        serverStateObserver?.onStopped()
        true
    } else {
        false
    }

    private fun updateNotification() {
        val content = serverAddress ?: getString(R.string.service_starting)
        val notification: Notification =
            NotificationBuilderWrapper.defaultBigTextStyleBuilder(
                this@WebInputService,
                getString(R.string.title_webui),
                content
            ).apply {
                if (serverAddress != null) {
                    addAction(
                        0,
                        getString(R.string.stop),
                        //noinspection InlinedApi
                        PendingIntent.getService(
                            this@WebInputService,
                            0,
                            Intent(
                                this@WebInputService,
                                WebInputService::class.java
                            ).apply {
                                action = STOP_CLICK_ACTION
                            },
                            FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
            }
                .build()
        startForeground(NOTIFICATION_WEB_UI, notification)
        serverStateObserver?.postAddress(content)
        log("startForeground called")
    }

    companion object {

        private var bcInitialized = false

        fun setupBouncyCastle() {
            if (!bcInitialized) {
                log("init BouncyCastle start")
                Security.removeProvider("BC")
                Security.addProvider(BouncyCastleProvider())
                log("init BouncyCastle end")
                bcInitialized = true
            }
        }
    }
}
