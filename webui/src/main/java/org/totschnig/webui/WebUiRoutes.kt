package org.totschnig.webui

import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.google.gson.Gson
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLPathPart
import io.ktor.server.auth.authenticate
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
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.apache.commons.text.StringSubstitutor
import org.apache.commons.text.StringSubstitutor.DEFAULT_ESCAPE
import org.apache.commons.text.StringSubstitutor.DEFAULT_PREFIX
import org.apache.commons.text.StringSubstitutor.DEFAULT_SUFFIX
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.db2.createTransaction
import org.totschnig.myexpenses.db2.getCurrencyUnitForAccount
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.db2.observePayeeMap
import org.totschnig.myexpenses.db2.observeTagMap
import org.totschnig.myexpenses.db2.updateTransaction
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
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
import org.totschnig.myexpenses.provider.getInt
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.provider.getLongOrNull
import org.totschnig.myexpenses.provider.getString
import org.totschnig.myexpenses.provider.getStringOrNull
import org.totschnig.myexpenses.provider.useAndMapToList
import org.totschnig.myexpenses.util.AppDirHelper
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.Utils

private val UNSAFE_FILENAME_CHARS = Regex("""[\r\n"\\]""")

private val MESSAGE_RESOURCES = mapOf(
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

class WebUiRoutes @Inject constructor(
    private val repository: Repository,
    private val gson: Gson,
    private val prefHandler: PrefHandler,
    private val currencyContext: CurrencyContext,
    private val currencyFormatter: ICurrencyFormatter
) {
    private lateinit var payeeMapFlow: StateFlow<Map<Long, String>>
    private lateinit var tagMapFlow: StateFlow<Map<Long, String>>

    fun startObserving(scope: CoroutineScope) {
        payeeMapFlow = repository.observePayeeMap().stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )
        tagMapFlow = repository.observeTagMap().stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )
    }

    fun Route.registerRoutes(
        context: Context,
        wrappedContext: Context,
        password: String?
    ) {
        get("/styles.css") {
            call.respondText(context.readTextFromAssets("styles.css"), ContentType.Text.CSS)
        }
        get("/download.css") {
            call.respondText(context.readTextFromAssets("download.css"), ContentType.Text.CSS)
        }
        get("/alpine.min.js") {
            call.respondText(
                context.readTextFromAssets("alpine.min.js"),
                ContentType.Text.JavaScript
            )
        }
        get("/favicon.ico") {
            val bytes = context.assets.open("favicon.ico").use { it.readBytes() }
            call.respondBytes(bytes, ContentType.Image.XIcon)
        }
        get("messages.js") {
            val messages = buildMap {
                MESSAGE_RESOURCES.forEach { (key, resId) ->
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
            call.respondText(
                "let messages = ${gson.toJson(messages)};",
                ContentType.Text.JavaScript
            )
        }
        if (password == null) {
            registerProtectedRoutes(context)
        } else {
            authenticate("auth-basic") {
                registerProtectedRoutes(context)
            }
        }
    }

    private fun Route.registerProtectedRoutes(context: Context) {
        registerDataRoute(context)
        registerTransactionRoutes(context)
        registerDownloadRoutes(context)
        get("/") {
            call.respondText(context.readTextFromAssets("form.html"), ContentType.Text.Html)
        }
    }

    private fun Route.registerDataRoute(context: Context) {
        get("data.js") {
            val categories = queryList(
                context,
                TransactionProvider.CATEGORIES_URI.buildUpon()
                    .appendBooleanQueryParameter(
                        TransactionProvider.QUERY_PARAMETER_HIERARCHICAL
                    ).build(),
                arrayOf(KEY_ROWID, KEY_PARENTID, KEY_LABEL, KEY_LEVEL)
            ) {
                mapOf(
                    "id" to it.getLong(KEY_ROWID),
                    "parent" to it.getLongOrNull(KEY_PARENTID),
                    "label" to it.getString(KEY_LABEL),
                    "level" to it.getInt(KEY_LEVEL)
                )
            }
            val data = loadFormData(context, categories)
            val categoryTreeDepth = categories?.maxOfOrNull { it["level"] as Int } ?: 0
            val categoryWatchers = if (categoryTreeDepth > 1) {
                (0..categoryTreeDepth - 2).joinToString(separator = "\n") {
                    "this.\$watch('categoryPath[$it].id', " +
                        "value => { this.categoryPath[${it + 1}].id=0 } );"
                }
            } else {
                ""
            }
            val text = renderAssetTemplate(context, "data.js") { key ->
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

                    else -> null
                }
            }
            call.respondText(text, ContentType.Text.JavaScript)
        }
    }

    private fun loadFormData(
        context: Context,
        categories: List<Map<String, Any?>>?
    ) = mapOf(
        "accounts" to queryList(
            context,
            TransactionProvider.ACCOUNTS_BASE_URI,
            arrayOf(KEY_ROWID, KEY_LABEL, KEY_TYPE, KEY_CURRENCY),
            "$KEY_SEALED = 0"
        ) {
            mapOf(
                "id" to it.getLong(KEY_ROWID),
                "label" to it.getString(KEY_LABEL),
                "type" to it.getString(KEY_TYPE),
                "currency" to currencyContext[it.getString(KEY_CURRENCY)].symbol
            )
        },
        "payees" to queryList(
            context,
            TransactionProvider.PAYEES_URI,
            arrayOf(KEY_ROWID, KEY_PAYEE_NAME),
            "$KEY_PARENTID IS  NULL"
        ) {
            mapOf(
                "id" to it.getLong(KEY_ROWID),
                "name" to it.getString(KEY_PAYEE_NAME)
            )
        },
        "categories" to categories,
        "tags" to queryList(
            context,
            TransactionProvider.TAGS_URI,
            arrayOf(KEY_ROWID, KEY_LABEL)
        ) {
            mapOf(
                "id" to it.getLong(KEY_ROWID),
                "label" to it.getString(KEY_LABEL)
            )
        },
        "methods" to queryList(
            context,
            TransactionProvider.METHODS_URI,
            arrayOf(KEY_ROWID, KEY_LABEL, KEY_IS_NUMBERED, KEY_TYPE, KEY_ACCOUNT_TYPE_LIST)
        ) {
            mapOf(
                "id" to it.getLong(KEY_ROWID),
                "label" to it.getString(KEY_LABEL),
                "isNumbered" to (it.getInt(KEY_IS_NUMBERED) > 0),
                "type" to it.getInt(KEY_TYPE),
                "accountTypes" to it.getStringOrNull(
                    KEY_ACCOUNT_TYPE_LIST,
                    allowEmpty = true
                )?.split(',')
            )
        }
    )

    //noinspection Recycle
    private fun queryList(
        context: Context,
        uri: Uri,
        projection: Array<String>,
        selection: String? = null,
        mapper: (Cursor) -> Map<String, Any?>
    ) = context.contentResolver.query(uri, projection, selection, null, null)
        ?.useAndMapToList(mapper)

    private fun Route.registerTransactionRoutes(context: Context) {
        delete("/transactions/{id}") {
            if (repository.deleteTransaction(call.parameters["id"]!!.toLong())) {
                call.respond(
                    HttpStatusCode.OK,
                    context.getString(R.string.transaction_deleted)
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
                context.getString(R.string.save_transaction_and_new_success)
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
                context.getString(R.string.save_transaction_and_new_success)
            )
        }

        get("/transactions") {
            val accountId = call.request.queryParameters["account_id"]!!.toLong()
            val currencyUnit = repository.getCurrencyUnitForAccount(accountId)!!
            val dateFormat = Utils.ensureDateFormatWithShortYear(context)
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
    }

    private fun Route.registerDownloadRoutes(context: Context) {
        get("/download") {
            val text = renderAssetTemplate(context, "download.html") { key ->
                when (key) {
                    "no_results" -> context.getString(R.string.webui_download_no_data)
                    else -> null
                }
            }
            call.respondText(text, ContentType.Text.Html)
        }

        get("/download.js") {
            val text = renderAssetTemplate(context, "download.js") { key ->
                when (key) {
                    "data" -> gson.toJson(
                        AppDirHelper
                            .getAppDirFiles(context)
                            .getOrThrow()
                            .map {
                                mapOf(
                                    "name" to it.format(context),
                                    "link" to "/download/${it.name.encodeURLPathPart()}"
                                )
                            }
                    )

                    else -> null
                }
            }
            call.respondText(text, ContentType.Text.JavaScript)
        }

        get("/download/{file}") {
            val fileName = call.parameters["file"]!!
            val appDir = AppDirHelper.getAppDir(context).getOrThrow()
            val file = appDir.findFile(fileName)?.uri?.let {
                AppDirHelper.ensureContentUri(it, context)
            }
            if (file == null) {
                call.respond(HttpStatusCode.NotFound, "File not found")
            } else {
                val safeFileName = fileName.replace(UNSAFE_FILENAME_CHARS, "_")
                call.response.headers.append(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment.withParameter(
                        ContentDisposition.Parameters.FileName,
                        safeFileName
                    ).toString()
                )
                call.response.headers.append("Content-Security-Policy", "sandbox")
                call.respondOutputStream(ContentType.Application.OctetStream) {
                    context.contentResolver.openInputStream(file)!!.use { input ->
                        input.copyTo(this)
                    }
                }
            }
        }
    }

    private fun renderAssetTemplate(
        context: Context,
        fileName: String,
        resolve: (String) -> String?
    ): String = StringSubstitutor(
        { key -> resolve(key) ?: error("Unknown substitution key $key") },
        DEFAULT_PREFIX,
        DEFAULT_SUFFIX,
        DEFAULT_ESCAPE
    ).replace(context.readTextFromAssets(fileName))

    private fun Context.readTextFromAssets(fileName: String) =
        assets.open(fileName).bufferedReader().use { it.readText() }
}
