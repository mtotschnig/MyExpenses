package org.totschnig.webui

import android.app.Notification
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_ONE_SHOT
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.database.getLongOrNull
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.gson.Gson
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLPathPart
import io.ktor.serialization.gson.gson
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.basic
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.commons.text.StringSubstitutor
import org.apache.commons.text.StringSubstitutor.DEFAULT_ESCAPE
import org.apache.commons.text.StringSubstitutor.DEFAULT_PREFIX
import org.apache.commons.text.StringSubstitutor.DEFAULT_SUFFIX
import org.apache.commons.text.lookup.StringLookup
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.db2.createTransaction
import org.totschnig.myexpenses.db2.getCurrencyUnitForAccount
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.db2.observePayeeMap
import org.totschnig.myexpenses.db2.observeTagMap
import org.totschnig.myexpenses.db2.updateTransaction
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
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isWebUiActive
import org.totschnig.myexpenses.preference.setWebUiActive
import org.totschnig.myexpenses.provider.KEY_ACCOUNT_TYPE_LIST
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_IS_NUMBERED
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_LEVEL
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_PAYEE_NAME
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SEALED
import org.totschnig.myexpenses.provider.KEY_TYPE
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.appendBooleanQueryParameter
import org.totschnig.myexpenses.provider.useAndMapToList
import org.totschnig.myexpenses.util.AppDirHelper
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.NotificationBuilderWrapper
import org.totschnig.myexpenses.util.NotificationBuilderWrapper.NOTIFICATION_WEB_UI
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.io.getActiveIpAddress
import org.totschnig.myexpenses.util.licence.LicenceHandler

private const val STOP_CLICK_ACTION = "STOP_CLICK_ACTION"

class WebInputService : LifecycleService(), IWebInputService {

    @Inject
    lateinit var repository: Repository

    @Inject
    lateinit var gson: Gson

    @Inject
    lateinit var prefHandler: PrefHandler

    @Inject
    lateinit var dataStore: DataStore<Preferences>

    @Inject
    lateinit var licenceHandler: LicenceHandler

    @Inject
    lateinit var currencyContext: CurrencyContext

    @Inject
    lateinit var currencyFormatter: ICurrencyFormatter

    private lateinit var wrappedContext: Context

    private var serverStateObserver: ServerStateObserver? = null

    private var port: Int = 0

    class LocalBinder(private val webInputService: WeakReference<WebInputService>) : WebUiBinder() {
        override fun getService() = webInputService.get()
    }

    private lateinit var payeeMapFlow: StateFlow<Map<Long, String>>
    private lateinit var tagMapFlow: StateFlow<Map<Long, String>>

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

        payeeMapFlow = repository.observePayeeMap().stateIn(
            scope = lifecycleScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )
        tagMapFlow = repository.observeTagMap().stateIn(
            scope = lifecycleScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )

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

    private fun readTextFromAssets(fileName: String) = assets.open(fileName).bufferedReader()
        .use {
            it.readText()
        }

    private fun readBytesFromAssets(fileName: String) = assets.open(fileName).use {
        it.readBytes()
    }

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
                                                    "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'"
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
                                get("/styles.css") {
                                    call.respondText(
                                        readTextFromAssets("styles.css"),
                                        ContentType.Text.CSS
                                    )
                                }
                                get("/download.css") {
                                    call.respondText(
                                        readTextFromAssets("download.css"),
                                        ContentType.Text.CSS
                                    )
                                }
                                get("/alpine.min.js") {
                                    call.respondText(
                                        readTextFromAssets("alpine.min.js"),
                                        ContentType.Text.JavaScript
                                    )
                                }
                                get("/favicon.ico") {
                                    call.respondBytes(
                                        readBytesFromAssets("favicon.ico"),
                                        ContentType.Image.XIcon
                                    )
                                }
                                get("messages.js") {
                                    call.respondText(
                                        "let messages = ${gson.toJson(getMessagesMap())};",
                                        ContentType.Text.JavaScript
                                    )
                                }
                                if (passWord == null) {
                                    serve()
                                } else {
                                    authenticate("auth-basic") {
                                        serve()
                                    }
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

    private fun Route.serve() {
        get("data.js") {
            //noinspection Recycle
            val categories = contentResolver.query(
                TransactionProvider.CATEGORIES_URI.buildUpon()
                    .appendBooleanQueryParameter(
                        TransactionProvider.QUERY_PARAMETER_HIERARCHICAL
                    ).build(),
                arrayOf(KEY_ROWID, KEY_PARENTID, KEY_LABEL, KEY_LEVEL),
                null,
                null,
                null
            )?.useAndMapToList {
                mapOf(
                    "id" to it.getLong(0),
                    "parent" to it.getLongOrNull(1),
                    "label" to it.getString(2),
                    "level" to it.getInt(3)
                )
            }
            val data = mapOf(
                //noinspection Recycle
                "accounts" to contentResolver.query(
                    TransactionProvider.ACCOUNTS_BASE_URI,
                    arrayOf(KEY_ROWID, KEY_LABEL, KEY_TYPE, KEY_CURRENCY),
                    "$KEY_SEALED = 0",
                    null,
                    null
                )?.useAndMapToList {
                    mapOf(
                        "id" to it.getLong(0),
                        "label" to it.getString(1),
                        "type" to it.getString(2),
                        "currency" to currencyContext[it.getString(3)].symbol
                    )
                },
                //noinspection Recycle
                "payees" to contentResolver.query(
                    TransactionProvider.PAYEES_URI,
                    arrayOf(KEY_ROWID, KEY_PAYEE_NAME),
                    "$KEY_PARENTID IS  NULL",
                    null,
                    null
                )?.useAndMapToList {
                    mapOf(
                        "id" to it.getLong(0),
                        "name" to it.getString(1)
                    )
                },
                "categories" to categories,
                //noinspection Recycle
                "tags" to contentResolver.query(
                    TransactionProvider.TAGS_URI,
                    arrayOf(KEY_ROWID, KEY_LABEL),
                    null,
                    null,
                    null
                )?.useAndMapToList {
                    mapOf(
                        "id" to it.getLong(0),
                        "label" to it.getString(1)
                    )
                },
                //noinspection Recycle
                "methods" to contentResolver.query(
                    TransactionProvider.METHODS_URI,
                    arrayOf(
                        KEY_ROWID,
                        KEY_LABEL,
                        KEY_IS_NUMBERED,
                        KEY_TYPE,
                        KEY_ACCOUNT_TYPE_LIST
                    ),
                    null,
                    null,
                    null
                )?.useAndMapToList {
                    mapOf(
                        "id" to it.getLong(0),
                        "label" to it.getString(1),
                        "isNumbered" to (it.getInt(2) > 0),
                        "type" to it.getInt(3),
                        "accountTypes" to it.getString(4)?.split(',')
                    )
                }
            )
            val categoryTreeDepth = categories?.maxOfOrNull { it["level"] as Int } ?: 0
            val categoryWatchers = if (categoryTreeDepth > 1) {
                (0..categoryTreeDepth - 2).joinToString(separator = "\n") {
                    "this.\$watch('categoryPath[$it].id', value => { this.categoryPath[${it + 1}].id=0 } );"
                }
            } else {
                ""
            }
            val lookup = StringLookup { key ->
                when (key) {
                    "category_tree_depth" -> categoryTreeDepth.toString()

                    "data" -> gson.toJson(data)

                    "categoryWatchers" -> categoryWatchers

                    "withValueDate" -> prefHandler.getBoolean(
                        PrefKey.TRANSACTION_WITH_VALUE_DATE,
                        false
                    ).toString()

                    "withTime" -> prefHandler.getBoolean(
                        PrefKey.TRANSACTION_WITH_TIME,
                        false
                    ).toString()

                    else -> throw IllegalStateException("Unknown substitution key $key")
                }
            }
            val stringSubstitutor = StringSubstitutor(
                lookup,
                DEFAULT_PREFIX,
                DEFAULT_SUFFIX,
                DEFAULT_ESCAPE
            )
            val text = stringSubstitutor.replace(readTextFromAssets("data.js"))
            call.respondText(text, ContentType.Text.JavaScript)
        }

        delete("/transactions/{id}") {
            if (repository.deleteTransaction(call.parameters["id"]!!.toLong())) {
                call.respond(
                    HttpStatusCode.OK,
                    getString(R.string.transaction_deleted)
                )
            } else {
                call.respond(
                    HttpStatusCode.Conflict,
                    "Error while deleting transaction."
                )
            }
        }

        put("/transactions/{id}") {
            val transaction = call.receive<TransactionDTO>()
            val id = call.parameters["id"]!!.toLong()
            require(transaction.id == id)
            repository.updateTransaction(
                transaction.toEntity(repository.getCurrencyUnitForAccount(transaction.account)!!)
            )
            call.respond(
                HttpStatusCode.OK,
                getString(R.string.save_transaction_and_new_success)
            )
        }

        post("/transactions") {
            val transaction = call.receive<TransactionDTO>()
            val id = repository.createTransaction(
                transaction.toEntity(
                    repository.getCurrencyUnitForAccount(transaction.account)!!
                ).copy(
                    uuid = generateUuid()
                )
            ).id
            call.response.headers.append(HttpHeaders.Location, "/transactions/$id")
            call.respond(
                HttpStatusCode.Created,
                getString(R.string.save_transaction_and_new_success)
            )
        }

        get("/") {
            call.respondText(readTextFromAssets("form.html"), ContentType.Text.Html)
        }

        get("/transactions") {
            val accountId = call.request.queryParameters["account_id"]!!.toLong()
            val currencyUnit = repository.getCurrencyUnitForAccount(accountId)!!
            val dateFormat = Utils.ensureDateFormatWithShortYear(this@WebInputService)
            call.respond(
                repository.loadTransactions(accountId)
                    .map { entity ->
                        TransactionDTO.fromEntity(
                            entity,
                            currencyUnit,
                            currencyFormatter,
                            dateFormat,
                            payeeMapFlow.value,
                            tagMapFlow.value
                        )
                    }
            )
        }

        get("/download") {
            val lookup = StringLookup { key ->
                when (key) {
                    "no_results" -> getString(R.string.webui_download_no_data)
                    else -> throw IllegalStateException("Unknown substitution key $key")
                }
            }
            val stringSubstitutor = StringSubstitutor(
                lookup,
                DEFAULT_PREFIX,
                DEFAULT_SUFFIX,
                DEFAULT_ESCAPE
            )
            val text = stringSubstitutor.replace(readTextFromAssets("download.html"))
            call.respondText(text, ContentType.Text.Html)
        }

        get("/download.js") {
            val lookup = StringLookup { key ->
                when (key) {
                    "data" -> {
                        gson.toJson(
                            AppDirHelper
                                .getAppDirFiles(this@WebInputService)
                                .getOrThrow()
                                .map {
                                    mapOf(
                                        "name" to it.format(this@WebInputService),
                                        "link" to "/download/${it.name.encodeURLPathPart()}"
                                    )
                                }
                        )
                    }

                    else -> throw IllegalStateException("Unknown substitution key $key")
                }
            }
            val stringSubstitutor = StringSubstitutor(
                lookup,
                DEFAULT_PREFIX,
                DEFAULT_SUFFIX,
                DEFAULT_ESCAPE
            )
            val text = stringSubstitutor.replace(readTextFromAssets("download.js"))
            call.respondText(text, ContentType.Text.JavaScript)
        }

        get("/download/{file}") {
            val fileName = call.parameters["file"]!!
            val appDir = AppDirHelper.getAppDir(this@WebInputService).getOrThrow()
            val file = appDir.findFile(fileName)?.uri?.let {
                AppDirHelper.ensureContentUri(it, this@WebInputService)
            }
            if (file == null) {
                call.respond(HttpStatusCode.NotFound, "File not found")
            } else {
                val safeFileName = fileName.replace(Regex("[\\r\\n\"\\\\]"), "_")
                call.response.headers.append(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment.withParameter(
                        ContentDisposition.Parameters.FileName,
                        safeFileName
                    ).toString()
                )
                call.response.headers.append("Content-Security-Policy", "sandbox")
                call.respondOutputStream(ContentType.Application.OctetStream) {
                    contentResolver.openInputStream(file)!!.use { input ->
                        input.copyTo(this)
                    }
                }
            }
        }
    }

    private fun isAvailable(portNr: Int) = try {
        ServerSocket(portNr).close()
        true
    } catch (_: IOException) {
        false
    }

    private fun getMessagesMap(): Map<String, String> {
        val stringResources = mapOf(
            "app_name" to R.string.app_name,
            "title_webui" to R.string.title_webui,
            "account" to R.string.account,
            "amount" to R.string.amount,
            "date" to R.string.date,
            "time" to R.string.time,
            "booking_date" to R.string.booking_date,
            "value_date" to R.string.value_date,
            "payer_or_payee" to R.string.payer_or_payee,
            "category" to R.string.category,
            "tags" to R.string.tags,
            "comment" to R.string.notes,
            "method" to R.string.method,
            "menu_save" to R.string.menu_save,
            "menu_create_transaction" to R.string.menu_create_transaction,
            "menu_edit_transaction" to R.string.menu_edit_transaction,
            "reference_number" to R.string.reference_number,
            "menu_edit" to R.string.menu_edit,
            "dialog_confirm_discard_changes" to R.string.dialog_confirm_discard_changes,
            "menu_clone_transaction" to R.string.menu_clone_transaction,
            "menu_delete" to R.string.menu_delete,
            "no_expenses" to R.string.no_expenses,
            "webui_warning_move_transaction" to R.string.webui_warning_move_transaction,
            "validate_error_not_empty" to R.string.validate_error_not_empty,
            "action_download" to R.string.action_download,
            "split_transaction" to R.string.split_transaction
        )
        return buildMap {
            stringResources.forEach { (key, resId) ->
                put(key, wrappedContext.getString(resId))
            }
            put(
                "warning_delete_transaction",
                wrappedContext.resources.getQuantityString(
                    R.plurals.warning_delete_transaction,
                    1,
                    1
                )
            )
        }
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
