/*   This file is part of My Expenses.
 *   My Expenses is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   My Expenses is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *   GNU General Public License for more details.
 *
 *   You should have received a copy of the GNU General Public License
 *   along with My Expenses.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.totschnig.myexpenses

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.UriPermission
import android.content.res.Configuration
import android.os.Build
import android.os.Process
import android.os.StrictMode
import androidx.appcompat.app.AppCompatDelegate
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import java.io.IOException
import java.util.Locale
import java.util.function.Consumer
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.acra.util.StreamReader
import org.totschnig.myexpenses.activity.OnboardingActivity
import org.totschnig.myexpenses.compose.transactions.TL_TAG
import org.totschnig.myexpenses.di.AppComponent
import org.totschnig.myexpenses.di.DaggerAppComponent
import org.totschnig.myexpenses.feature.BankingFeature
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.feature.IWebInputService
import org.totschnig.myexpenses.feature.IWebInputService.Companion.log
import org.totschnig.myexpenses.feature.OcrFeature
import org.totschnig.myexpenses.feature.RESTART_ACTION
import org.totschnig.myexpenses.feature.START_ACTION
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.preference.isWebUiActive
import org.totschnig.myexpenses.preference.setWebUiActive
import org.totschnig.myexpenses.provider.BaseTransactionProvider
import org.totschnig.myexpenses.provider.DataBaseAccount
import org.totschnig.myexpenses.provider.DatabaseConstants.buildLocalized
import org.totschnig.myexpenses.provider.INVALID_CALENDAR_ID
import org.totschnig.myexpenses.provider.PlannerUtils
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.service.AutoBackupWorker.Companion.enqueueOrCancel
import org.totschnig.myexpenses.service.BudgetWidgetUpdateWorker
import org.totschnig.myexpenses.service.PlanExecutor
import org.totschnig.myexpenses.sync.SyncAdapter
import org.totschnig.myexpenses.ui.ContextHelper
import org.totschnig.myexpenses.util.ContribUtils
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.NotificationBuilderWrapper
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.crashreporting.CrashHandler.Companion.report
import org.totschnig.myexpenses.util.licence.LicenceHandler
import org.totschnig.myexpenses.util.log.TagFilterFileLoggingTree
import org.totschnig.myexpenses.util.ui.setNightMode
import org.totschnig.myexpenses.viewmodel.WebUiViewModel.Companion.getServiceIntent
import org.totschnig.myexpenses.widget.EXTRA_START_FROM_WIDGET_DATA_ENTRY
import org.totschnig.myexpenses.widget.WidgetObserver.Companion.register
import org.totschnig.myexpenses.widget.onConfigurationChanged
import timber.log.Timber

inline val supportsSqlCryptRecovery: Boolean
    get() = BuildConfig.DEBUG || BuildConfig.DISTRIBUTION == "PLAY"

@Suppress("TooManyFunctions")
open class MyApplication :
    Application(),
    SharedPreferences.OnSharedPreferenceChangeListener,
    DefaultLifecycleObserver,
    WorkConfiguration.Provider {
    lateinit var appComponent: AppComponent

    @Inject
    lateinit var licenceHandler: LicenceHandler

    @Inject
    lateinit var crashHandler: CrashHandler

    @Inject
    lateinit var featureManager: FeatureManager

    @Inject
    lateinit var prefHandler: PrefHandler

    @get:Deprecated("")
    @Inject
    lateinit var settings: SharedPreferences

    @Inject
    lateinit var currencyContext: CurrencyContext

    @Inject
    lateinit var currencyFormatter: ICurrencyFormatter

    @Inject
    lateinit var plannerUtils: PlannerUtils

    @Inject
    lateinit var dataStore: DataStore<Preferences>

    private var lastPause: Long = 0

    var isLocked = false
        private set

    fun lock() {
        isLocked = true
    }

    fun unlock() {
        isLocked = false
        setLastPause()
    }

    private var _userPreferredLocale: Locale? = null
    val userPreferredLocale: Locale
        get() = _userPreferredLocale ?: Locale.getDefault()

    /**
     * We would not need this, if [243457462](https://issuetracker.google.com/issues/243457462) were fixed
     */
    fun setUserPreferredLocale(locale: Locale?) {
        _userPreferredLocale = locale
    }

    val wrappedContext: Context
        get() = wrapContext(this)

    fun wrapContext(context: Context): Context =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context
        } else {
            _userPreferredLocale?.let { ContextHelper.wrap(context, it) } ?: context
        }

    var initialLaunchWasForSystemPreferences: Boolean = false
        private set

    fun signalInitialLaunchForSystemPreferences() {
        this.initialLaunchWasForSystemPreferences = true
        Timber.i("Signal: Initial launch was for system preferences.")
    }

    override fun onCreate() {
        if (BuildConfig.DEBUG) {
            enableStrictMode()
        }
        super<Application>.onCreate()
        checkAppReplacingState()
        AppCompatDelegate.setCompatVectorFromResourcesEnabled(true)
        setNightMode(prefHandler, this)
        val syncService = isSyncService
        crashHandler.initProcess(this, syncService)
        setupLogging()
        if (!syncService) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(this)
            settings.registerOnSharedPreferenceChangeListener(this)
            appComponent.securePreferenceDataStore().registerOnSharedPreferenceChangeListener(this)
            register(this)
            initWorkManager()
        }
        licenceHandler.init()
        appComponent.ocrFeature()?.init(this)
        val hasIncompleteOnboarding =
            prefHandler.getBoolean(PrefKey.ONBOARDING_COMPLETED, false) &&
                prefHandler.getInt(PrefKey.CURRENT_VERSION, -1) == -1
        if (hasIncompleteOnboarding && isMissingSqlCrypt) {
            prefHandler.isOnboardingCompleted = false
        }
        NotificationBuilderWrapper.createChannels(this)
        if (BuildConfig.DEBUG) {
            contentResolver.persistedUriPermissions.forEach(
                Consumer { uriPermission: UriPermission? ->
                    Timber.d(
                        "persisted permissions: %s",
                        uriPermission
                    )
                }
            )
        }
    }

    val isMissingSqlCrypt: Boolean
        get() = prefHandler.encryptDatabase &&
            !featureManager.isFeatureInstalled(Feature.SQLCRYPT, this)

    private var currenciesPreloaded = false

    fun preloadCurrenciesIfReady() {
        if (!currenciesPreloaded && prefHandler.isOnboardingCompleted && !isMissingSqlCrypt) {
            currenciesPreloaded = true
            currencyContext.preload()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        preloadCurrenciesIfReady()
    }

    override fun onCreate(owner: LifecycleOwner) {
        MainScope().launch {
            dataStore.isWebUiActive.distinctUntilChanged().collectLatest { isDesired ->
                if (isDesired) {
                    // WAIT until the app is in the foreground before starting.
                    // This satisfies the Android 12+ background start restriction.
                    owner.lifecycle.currentStateFlow
                        .map { it.isAtLeast(Lifecycle.State.STARTED) }
                        .distinctUntilChanged()
                        .first { it }

                    if (initialLaunchWasForSystemPreferences) {
                        log("Suppressing WebUI start")
                    } else {
                        if (licenceHandler.hasTrialAccessTo(ContribFeature.WEB_UI)) {
                            controlWebUi(START_ACTION)
                        } else {
                            disableWebUi()
                            ContribUtils.showContribNotification(
                                this@MyApplication,
                                ContribFeature.WEB_UI
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkAppReplacingState() {
        if (resources == null) {
            Timber.w("app is replacing...kill")
            Process.killProcess(Process.myPid())
        }
    }

    private val isSyncService: Boolean
        get() {
            val processName = currentProcessName
            return processName != null && processName.endsWith(":sync")
        }

    override fun attachBaseContext(base: Context) {
        instance = this
        super.attachBaseContext(base)
        appComponent = buildAppComponent()
        appComponent.inject(this)
        featureManager.initApplication(this)
        crashHandler.onAttachBaseContext(this)
    }

    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder().build()

    protected open fun initWorkManager() {
        MainScope().launch(Dispatchers.IO) {
            try {
                WorkManager.getInstance(this@MyApplication)
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    protected open fun buildAppComponent(): AppComponent = DaggerAppComponent.builder()
        .applicationContext(this)
        .build()

    private fun plantTree(tag: String) {
        Timber.plant(TagFilterFileLoggingTree(this, tag))
    }

    private val loggingSetupMutex = Mutex()

    private fun setupLogging() {
        MainScope().launch(Dispatchers.IO) {
            val debugLoggingEnabled =
                prefHandler.getBoolean(PrefKey.DEBUG_LOGGING, BuildConfig.DEBUG)
            val crashReportEnabled = prefHandler.getBoolean(PrefKey.CRASHREPORT_ENABLED, true)

            loggingSetupMutex.withLock {
                // Critical section protected by the Mutex
                Timber.uprootAll()
                if (debugLoggingEnabled) {
                    Timber.plant(Timber.DebugTree())
                    try {
                        plantTree(PlanExecutor.TAG)
                        plantTree(SyncAdapter.TAG)
                        plantTree(LicenceHandler.TAG)
                        plantTree(BaseTransactionProvider.TAG)
                        plantTree(OcrFeature.TAG)
                        plantTree(BankingFeature.TAG)
                        plantTree(TL_TAG)
                    } catch (e: Exception) {
                        report(e)
                    }
                }
            }

            if (crashReportEnabled) {
                crashHandler.setupLogging(this@MyApplication)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        onConfigurationChanged(this)
        buildLocalized(userPreferredLocale, wrappedContext, prefHandler)
        currencyFormatter.invalidate(contentResolver)
    }

    fun setLastPause(ctx: Activity) {
        if (ctx is OnboardingActivity) return
        if (!isLocked) {
            // if we are dealing with an activity called from widget that allows to
            // bypass password protection, we do not reset last pause
            // otherwise user could gain unprotected access to the app
            val isDataEntryEnabled =
                prefHandler.getBoolean(PrefKey.PROTECTION_ENABLE_DATA_ENTRY_FROM_WIDGET, false)
            val isStartFromWidget = ctx.intent.getBooleanExtra(
                EXTRA_START_FROM_WIDGET_DATA_ENTRY,
                false
            )
            if (!isDataEntryEnabled || !isStartFromWidget) {
                setLastPause()
            }
        }
    }

    fun resetLastPause() {
        lastPause = 0
    }

    fun setLastPause() {
        lastPause = System.nanoTime()
        Timber.i("setting last pause : %d", lastPause / 1000000)
    }

    /**
     * @param ctx Activity that should be password protected, can be null if called
     * from widget provider
     * @return true if password protection is set, and we have paused for at least
     * [PrefKey.PROTECTION_DELAY_SECONDS] seconds unless we are called
     * from widget or from an activity called from widget and passwordless
     * data entry from widget is allowed sets isLocked as a side effect
     */
    fun shouldLock(ctx: Activity?): Boolean {
        if (ctx is OnboardingActivity) return false
        if (!isProtected) return false
        val isStartFromWidget = ctx == null ||
            ctx.intent.getBooleanExtra(
                EXTRA_START_FROM_WIDGET_DATA_ENTRY,
                false
            )
        Timber.i("reading last pause : %d", lastPause / 1000000)
        val isPostDelay = System.nanoTime() - lastPause > prefHandler.getInt(
            PrefKey.PROTECTION_DELAY_SECONDS,
            15
        ) * 1000000000L
        val isDataEntryEnabled =
            prefHandler.getBoolean(PrefKey.PROTECTION_ENABLE_DATA_ENTRY_FROM_WIDGET, false)
        return isPostDelay && !(isDataEntryEnabled && isStartFromWidget)
    }

    val isProtected: Boolean
        get() = prefHandler.isProtected

    private fun controlWebUi(action: String) {
        getServiceIntent(action != RESTART_ACTION).onSuccess { intent ->
            log("controlWebUi $action")
            intent.setAction(action)
            val componentName =
                if (action == START_ACTION) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            if (componentName == null) {
                IWebInputService.report(Exception("$action for Web User Interface failed"))
                // Since trying to start the WebUI failed, it is likely that the STOP_ACTION triggered by
                // onSharedPreferenceChanged listener might also fail
                try {
                    disableWebUi()
                } catch (e: Exception) {
                    IWebInputService.report(e)
                }
            }
        }.onFailure {
            disableWebUi()
        }
    }

    fun disableWebUi() {
        MainScope().launch {
            dataStore.setWebUiActive(false)
        }
    }

    override fun onSharedPreferenceChanged(
        sharedPreferences: SharedPreferences,
        key: String?
    ) {
        if (key == null) return
        if (key != prefHandler.getKey(PrefKey.AUTO_BACKUP_DIRTY)) {
            markDataDirty()
        }
        when {
            prefHandler.matches(key, PrefKey.DEBUG_LOGGING) -> {
                setupLogging()
            }

            prefHandler.matches(key, PrefKey.WEBUI_PASSWORD, PrefKey.WEBUI_HTTPS) -> {
                // WebInputService only "restarts" if it is actually started
                controlWebUi(RESTART_ACTION)
            }

            prefHandler.matches(key, PrefKey.PLANNER_CALENDAR_ID) -> {
                plannerUtils.onPlannerCalendarIdChanged(
                    sharedPreferences.getString(key, INVALID_CALENDAR_ID)!!
                )
            }

            prefHandler.matches(key, PrefKey.GROUP_WEEK_STARTS) -> {
                onGroupingStartChanged(Grouping.WEEK)
            }

            prefHandler.matches(key, PrefKey.GROUP_MONTH_STARTS) -> {
                onGroupingStartChanged(Grouping.MONTH)
            }

            prefHandler.matches(key, PrefKey.GROUP_YEAR_STARTS) -> {
                onGroupingStartChanged(Grouping.YEAR)
            }
        }
    }

    private fun onGroupingStartChanged(grouping: Grouping) {
        buildLocalized(userPreferredLocale, wrappedContext, prefHandler)
        BudgetWidgetUpdateWorker.enqueueSelf(this, grouping, true)
        contentResolver.notifyChange(TransactionProvider.TRANSACTIONS_URI, null, false)
        contentResolver.notifyChange(TransactionProvider.ACCOUNTS_URI, null, false)
        contentResolver.notifyChange(TransactionProvider.DUAL_URI, null, false)
    }

    val memoryClass: Int
        get() {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            return am.memoryClass
        }

    fun markDataDirty() {
        try {
            prefHandler.putBoolean(PrefKey.AUTO_BACKUP_DIRTY, true)
            enqueueOrCancel(this, prefHandler)
        } catch (e: Exception) {
            report(e)
        }
    }

    protected open fun enableStrictMode() {
        val threadPolicyBuilder = StrictMode.ThreadPolicy.Builder()
            .detectAll()
            .penaltyLog()
            .penaltyFlashScreen()
        StrictMode.setThreadPolicy(threadPolicyBuilder.build())
        val vmPolicyBuilder = StrictMode.VmPolicy.Builder()
            .detectAll()
            .penaltyLog()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            vmPolicyBuilder.detectNonSdkApiUsage()
        }
        StrictMode.setVmPolicy(vmPolicyBuilder.build())
    }

    fun invalidateHomeCurrency() {
        currencyContext.invalidateHomeCurrency()
        currencyFormatter.invalidate(
            contentResolver,
            DataBaseAccount.AGGREGATE_HOME_CURRENCY_CODE
        )
        contentResolver.notifyChange(TransactionProvider.TRANSACTIONS_URI, null, false)
    }

    companion object {
        const val DEFAULT_LANGUAGE = "default"

        @get:Deprecated("")
        lateinit var instance: MyApplication
            private set
        const val KEY_NOTIFICATION_ID = "notification_id"
        const val INVOICES_EMAIL = "billing@myexpenses.mobi"
        private val currentProcessName: String?
            // from ACRA
            get() = try {
                StreamReader("/proc/self/cmdline").read().trim()
            } catch (_: IOException) {
                null
            }
    }
}
