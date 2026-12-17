package org.totschnig.myexpenses.activity

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.AppTheme
import org.totschnig.myexpenses.compose.onboarding.OnboardingScreen
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment
import org.totschnig.myexpenses.dialog.RestoreFromCloudDialogFragment
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.provider.KEY_PATH
import org.totschnig.myexpenses.provider.KEY_SYNC_ACCOUNT_NAME
import org.totschnig.myexpenses.sync.BackendService
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getAccountNames
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.ui.SnackbarAction
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.distrib.DistributionHelper.versionNumber
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.viewmodel.CurrencyViewModel
import org.totschnig.myexpenses.viewmodel.OnboardingPath
import org.totschnig.myexpenses.viewmodel.OnboardingStep
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_BACKUP_FROM_SYNC
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_ENCRYPT
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_PASSWORD
import org.totschnig.myexpenses.viewmodel.SqlCryptContinuation
import org.totschnig.myexpenses.viewmodel.SyncViewModel.SyncAccountData
import org.totschnig.myexpenses.widget.updateAllWidgets

class OnboardingActivity : SyncBackendSetupActivity() {
    private val viewModel: OnboardingViewModel by viewModels()
    private val currencyViewModel: CurrencyViewModel by viewModels()

    private lateinit var onBackPressedCallback: OnBackPressedCallback

    private val syncAccounts = mutableStateOf<List<String>>(emptyList())

    override val drawToTopEdge = true

    override val drawToBottomEdge = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (prefHandler.isOnboardingCompleted && !viewModel.isExecuting) {
            startActivity(Intent(this, MyExpensesV2::class.java))
            finish()
            return
        }

        viewModel.setCloudLookupBusy(false)

        with((application as MyApplication).appComponent) {
            inject(currencyViewModel)
            inject(viewModel)
            inject(this@OnboardingActivity)
        }

        if (savedInstanceState == null) {
            try {
                prefHandler.setDefaultValues(this)
            } catch (e: Exception) {
                CrashHandler.report(e)
            }
        } else if (viewModel.uiState.value.currentStep == OnboardingStep.Welcome) {
            (
                supportFragmentManager.findFragmentByTag(FRAGMENT_TAG_RESTORE)
                    as? RestoreFromCloudDialogFragment
                )?.dismiss()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.accountSave.collect { result ->
                        result?.let {
                            it.onSuccess {
                                start()
                            }.onFailure { throwable ->
                                CrashHandler.report(throwable)
                                showSnackBar(throwable.safeMessage)
                            }
                            viewModel.accountSaveProcessed()
                        }
                    }
                }
                launch {
                    syncViewModel.syncSetupResult.collect { result ->
                        result?.let {
                            dismissSnackBar()
                            it.onSuccess {
                                start()
                            }.onFailure { throwable ->
                                viewModel.isExecuting = false
                                showDismissibleSnackBar(throwable.safeMessage)
                            }
                            syncViewModel.syncSetupResultProcessed()
                        }
                    }
                }
            }
        }

        onBackPressedCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (!viewModel.navigateBack()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    onBackPressedCallback.isEnabled = state.currentStep.previous() != null
                }
            }
        }

        refreshSyncAccounts()

        setContent {
            AppTheme {
                OnboardingScreen(
                    viewModel = viewModel,
                    currencies = currencyViewModel.currenciesFromEnum,
                    defaultCurrencyCode = currencyViewModel.default.code,
                    accountTypes = AccountType.initialAccountTypes,
                    syncAccounts = syncAccounts.value,
                    availableSyncBackends = BackendService.allAvailable(this)
                        .map { it.id to it.label },
                    onSafeguardsNext = { path ->
                        if (viewModel.uiState.value.safeguards.sqlEncrypt && !isSqlCryptLoaded) {
                            viewModel.requestSqlCryptConfirmation(
                                SqlCryptContinuation.AdvanceFromSafeguards(path)
                            )
                        } else {
                            advanceFromSafeguards(path)
                        }
                    },
                    onRestoreLocalClick = {
                        if (viewModel.uiState.value.restore.encryptDatabase && !isSqlCryptLoaded) {
                            viewModel.requestSqlCryptConfirmation(
                                SqlCryptContinuation.LaunchLocalRestore
                            )
                        } else {
                            launchLocalRestore(viewModel.uiState.value.restore.encryptDatabase)
                        }
                    },
                    onSelectCloudAccount = { account ->
                        if (!viewModel.isBusy) {
                            fetchAccountData(account)
                        }
                    },
                    onStartSyncBackendClick = { backendId ->
                        if (!viewModel.isBusy) {
                            startSetup(backendId)
                        }
                    },
                    onLearnMoreEncrypt = {
                        ConfirmationDialogFragment.newInstance(
                            Bundle().apply {
                                putString(
                                    ConfirmationDialogFragment.KEY_MESSAGE,
                                    getString(R.string.encrypt_database_info)
                                )
                                putInt(
                                    ConfirmationDialogFragment.KEY_COMMAND_NEGATIVE,
                                    R.id.ENCRYPT_CANCEL_COMMAND
                                )
                                putInt(
                                    ConfirmationDialogFragment.KEY_COMMAND_POSITIVE,
                                    R.id.FAQ_COMMAND
                                )
                                putInt(
                                    ConfirmationDialogFragment.KEY_POSITIVE_BUTTON_LABEL,
                                    R.string.learn_more
                                )
                                putBundle(
                                    ConfirmationDialogFragment.KEY_TAG_POSITIVE_BUNDLE,
                                    Bundle(1).apply {
                                        putString(KEY_PATH, "data-encryption")
                                    }
                                )
                            }
                        ).show(supportFragmentManager, "ENCRYPT")
                    },
                    onGetStartedClick = {
                        if (viewModel.uiState.value.safeguards.sqlEncrypt && !isSqlCryptLoaded) {
                            viewModel.requestSqlCryptConfirmation(
                                SqlCryptContinuation.AdvanceFromSafeguards(OnboardingPath.MANUAL)
                            )
                        } else {
                            viewModel.saveAccountAndComplete()
                        }
                    },
                    onConfirmSqlCryptDownload = {
                        if (viewModel.confirmSqlCryptDownload() != null) {
                            requireSqlCrypt()
                        }
                    },
                    onDismissSqlCryptConfirmation = {
                        viewModel.dismissSqlCryptConfirmation()
                    },
                    bankingTrialInfo = ContribFeature.BANKING.fullInfo(this).takeIf {
                        !licenceHandler.hasAccessTo(ContribFeature.BANKING)
                    },
                    bankingStepContent = {
                        bankingFeature.onboardingStepRenderer?.invoke(
                            { onReady -> viewModel.prepareForBanking(onReady) },
                            {
                                if (prefHandler.commitBoolean(PrefKey.ONBOARDING_COMPLETED, true)) {
                                    start()
                                } else {
                                    showSnackBar("Failed to persist onboarding completion")
                                }
                            },
                            viewModel::setBankingBusy,
                            { message, onDismissed ->
                                showDismissibleSnackBar(
                                    message,
                                    object : Snackbar.Callback() {
                                        override fun onDismissed(
                                            transientBottomBar: Snackbar?,
                                            event: Int
                                        ) {
                                            if (event == DISMISS_EVENT_SWIPE ||
                                                event == DISMISS_EVENT_ACTION ||
                                                event == DISMISS_EVENT_TIMEOUT
                                            ) {
                                                onDismissed()
                                            }
                                        }
                                    }
                                )
                            }
                        )
                    }
                )
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu) = false

    fun start() {
        prefHandler.putInt(PrefKey.CURRENT_VERSION, versionNumber)
        prefHandler.putInt(PrefKey.FIRST_INSTALL_VERSION, versionNumber)
        updateAllWidgets(this)
        val intent = Intent(this, MyExpensesV2::class.java)
        startActivity(intent)
        finish()
    }

    override val createAccountTaskShouldReturnBackups = true

    override val createAccountTaskShouldQueryLocalAccounts = false

    override fun onResume() {
        super.onResume()
        refreshSyncAccounts()
    }

    private fun refreshSyncAccounts() {
        syncAccounts.value = getAccountNames(this).toList()
    }

    override fun onCloudLookupStateChanged(inProgress: Boolean) {
        viewModel.setCloudLookupBusy(inProgress)
    }

    override fun onReceiveSyncAccountData(data: SyncAccountData) {
        lifecycleScope.launch {
            lifecycle.withResumed {
                refreshSyncAccounts()
                when (viewModel.uiState.value.currentStep) {
                    OnboardingStep.RestoreBackup -> {
                        when {
                            data.backups.isNotEmpty() -> {
                                RestoreFromCloudDialogFragment.newInstance(
                                    data.accountName,
                                    data.backups,
                                    emptyList()
                                ).show(supportFragmentManager, FRAGMENT_TAG_RESTORE)
                            }

                            data.remoteAccounts.isNotEmpty() -> {
                                showSnackBar(
                                    message = getString(R.string.onboarding_no_backups_found) +
                                        " " +
                                        getString(R.string.onboarding_sync_accounts_available),
                                    duration = Snackbar.LENGTH_LONG,
                                    snackBarAction = SnackbarAction(
                                        getString(R.string.onboarding_path_sync_cloud)
                                    ) {
                                        viewModel.selectPath(OnboardingPath.SYNC)
                                    }
                                )
                            }

                            else -> {
                                showSnackBar(R.string.onboarding_no_backups_found)
                            }
                        }
                    }

                    OnboardingStep.SyncBackendSelect -> {
                        when {
                            data.remoteAccounts.isNotEmpty() -> {
                                if (checkForDuplicateUuids(data.remoteAccounts)) {
                                    showSnackBar("Found accounts with duplicate uuids")
                                } else {
                                    RestoreFromCloudDialogFragment.newInstance(
                                        data.accountName,
                                        emptyList(),
                                        data.remoteAccounts
                                    ).show(supportFragmentManager, FRAGMENT_TAG_RESTORE)
                                }
                            }

                            data.backups.isNotEmpty() -> {
                                showSnackBar(
                                    message =
                                        getString(R.string.onboarding_no_sync_accounts_found) +
                                            " " +
                                            getString(R.string.onboarding_backups_available),
                                    duration = Snackbar.LENGTH_LONG,
                                    snackBarAction = SnackbarAction(
                                        getString(R.string.onboarding_path_restore_backup)
                                    ) {
                                        viewModel.selectPath(OnboardingPath.RESTORE)
                                    }
                                )
                            }

                            else -> {
                                showSnackBar(R.string.onboarding_no_sync_accounts_found)
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }

    private fun advanceFromSafeguards(path: OnboardingPath) {
        when (path) {
            OnboardingPath.MANUAL -> viewModel.navigateToStep(OnboardingStep.ManualAccountSetup)

            OnboardingPath.SYNC -> viewModel.navigateToStep(OnboardingStep.SyncBackendSelect)

            OnboardingPath.BANKING -> if (licenceHandler.hasTrialAccessTo(ContribFeature.BANKING)) {
                contribFeatureCalled(ContribFeature.BANKING, null)
            } else {
                contribFeatureRequested(ContribFeature.BANKING, null)
            }

            OnboardingPath.RESTORE -> viewModel.navigateToStep(OnboardingStep.RestoreBackup)
        }
    }

    private fun launchLocalRestore(encrypt: Boolean) {
        withResultCallbackLauncher.launch(
            Intent(this, BackupRestoreActivity::class.java).apply {
                action = BackupRestoreActivity.ACTION_RESTORE
                putExtra(KEY_ENCRYPT, encrypt)
            }
        )
    }

    private fun launchCloudBackupRestore(
        syncAccountName: String,
        backup: String,
        password: String?,
        encrypt: Boolean
    ) {
        doRestore(
            Bundle(4).apply {
                putString(KEY_SYNC_ACCOUNT_NAME, syncAccountName)
                putString(KEY_BACKUP_FROM_SYNC, backup)
                putString(KEY_PASSWORD, password)
                putBoolean(KEY_ENCRYPT, encrypt)
            }
        )
    }

    override fun onSqlCryptReady() {
        viewModel.consumePendingSqlCryptContinuation()?.let { continuation ->
            featureManager.initActivity(this)
            when (continuation) {
                is SqlCryptContinuation.AdvanceFromSafeguards ->
                    advanceFromSafeguards(continuation.path)

                SqlCryptContinuation.LaunchLocalRestore ->
                    launchLocalRestore(encrypt = true)

                is SqlCryptContinuation.LaunchCloudBackupRestore ->
                    launchCloudBackupRestore(
                        syncAccountName = continuation.accountName,
                        backup = continuation.backup,
                        password = continuation.password,
                        encrypt = true
                    )
            }
        }
    }

    override fun onFeatureError(throwable: Throwable, feature: Feature?) {
        super.onFeatureError(throwable, feature)
        if (feature == null || feature == Feature.SQLCRYPT) {
            viewModel.clearPendingSqlCryptContinuation()
        }
    }

    override fun onBeforeStartRestore(args: Bundle) {
        viewModel.isExecuting = true
    }

    override fun onPostRestoreTask(result: Result<Unit>) {
        super.onPostRestoreTask(result)
        result.onSuccess {
            prefHandler.commitBoolean(PrefKey.ONBOARDING_COMPLETED, true)
            restartAfterRestore()
        }.onFailure {
            viewModel.isExecuting = false
        }
    }

    fun setupFromBackup(syncAccount: String, backup: String?, password: String?) {
        val backupName = backup ?: return
        val encrypt = viewModel.uiState.value.restore.encryptDatabase
        if (encrypt && !isSqlCryptLoaded) {
            viewModel.requestSqlCryptConfirmation(
                SqlCryptContinuation.LaunchCloudBackupRestore(
                    accountName = syncAccount,
                    backup = backupName,
                    password = password
                )
            )
        } else {
            launchCloudBackupRestore(
                syncAccountName = syncAccount,
                backup = backupName,
                password = password,
                encrypt = encrypt
            )
        }
    }

    fun setupFromSyncAccounts(syncAccount: String, syncAccounts: List<AccountMetaData>) {
        viewModel.isExecuting = true
        showSnackBarIndefinite(R.string.progress_dialog_fetching_data_from_sync_backend)
        syncViewModel.setupFromSyncAccounts(
            accountUuids = syncAccounts.map { it.uuid },
            accountName = syncAccount,
            onBeforeDbWrite = { viewModel.applySafeguardsSettings() }
        )
    }

    override fun onNegative(args: Bundle) {
        if (args.getInt(ConfirmationDialogFragment.KEY_COMMAND_NEGATIVE) ==
            R.id.ENCRYPT_CANCEL_COMMAND
        ) {
            if (viewModel.uiState.value.currentStep == OnboardingStep.RestoreBackup) {
                viewModel.setRestoreEncryptDatabase(false)
            } else {
                viewModel.setSqlEncrypt(false)
            }
        }
    }

    override fun startBanking() {
        val state = viewModel.uiState.value
        if (state.currentStep != OnboardingStep.Safeguards(OnboardingPath.BANKING) ||
            state.isBusy
        ) {
            return
        }
        if (bankingFeature.onboardingStepRenderer != null) {
            viewModel.navigateToStep(OnboardingStep.BankingSetup)
        } else {
            showSnackBar("BankingFeature not installed")
        }
    }
}
