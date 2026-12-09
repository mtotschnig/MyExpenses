package org.totschnig.myexpenses.activity

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.evernote.android.state.State
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.AppTheme
import org.totschnig.myexpenses.compose.onboarding.OnboardingScreen
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment
import org.totschnig.myexpenses.dialog.RestoreFromCloudDialogFragment
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.provider.KEY_PATH
import org.totschnig.myexpenses.provider.KEY_SYNC_ACCOUNT_NAME
import org.totschnig.myexpenses.sync.BackendService
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getAccountNames
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.distrib.DistributionHelper.versionNumber
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.viewmodel.CurrencyViewModel
import org.totschnig.myexpenses.viewmodel.OnboardingUiState
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_BACKUP_FROM_SYNC
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_PASSWORD
import org.totschnig.myexpenses.viewmodel.SyncViewModel.SyncAccountData
import org.totschnig.myexpenses.widget.updateAllWidgets

class OnboardingActivity : SyncBackendSetupActivity() {
    private val viewModel: OnboardingViewModel by viewModels()
    private val currencyViewModel: CurrencyViewModel by viewModels()

    private lateinit var onBackPressedCallback: OnBackPressedCallback

    private val startBanking =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                start()
            }
        }

    @State
    var accountName: String? = null

    override val drawToTopEdge = true

    override val drawToBottomEdge = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (prefHandler.isOnboardingCompleted) {
            startActivity(Intent(this, MyExpensesV2::class.java))
            finish()
            return
        }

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
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.accountSave.collect { result ->
                    result.onSuccess {
                        start()
                    }.onFailure {
                        CrashHandler.report(it)
                        showSnackBar(it.safeMessage)
                    }
                }
            }
        }

        onBackPressedCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                val activeChapter = viewModel.uiState.value.activeChapter
                if (activeChapter > OnboardingUiState.CHAPTER_HOW_IT_WORKS) {
                    viewModel.navigateToChapter(activeChapter - 1)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    onBackPressedCallback.isEnabled =
                        state.activeChapter > OnboardingUiState.CHAPTER_HOW_IT_WORKS
                }
            }
        }

        setContent {
            AppTheme {
                OnboardingScreen(
                    viewModel = viewModel,
                    currencies = currencyViewModel.currenciesFromEnum,
                    defaultCurrencyCode = currencyViewModel.default.code,
                    accountTypes = AccountType.initialAccountTypes,
                    syncAccounts = getAccountNames(this).toList(),
                    availableSyncBackends = BackendService.allAvailable(this)
                        .map { it.id to it.label },
                    onRestoreLocalClick = {
                        withResultCallbackLauncher.launch(
                            Intent(this, BackupRestoreActivity::class.java).apply {
                                action = BackupRestoreActivity.ACTION_RESTORE
                            }
                        )
                    },
                    onRestoreCloudClick = { account ->
                        fetchAccountData(account)
                    },
                    onStartSyncBackendClick = { backendId ->
                        startSetup(backendId)
                    },
                    onStartBankingClick = {
                        contribFeatureCalled(ContribFeature.BANKING, null)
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

    override fun onReceiveSyncAccountData(data: SyncAccountData) {
        lifecycleScope.launch {
            lifecycle.withResumed {
                accountName = data.accountName
                if (data.backups.isNotEmpty() || data.remoteAccounts.isNotEmpty()) {
                    if (checkForDuplicateUuids(data.remoteAccounts)) {
                        showSnackBar("Found accounts with duplicate uuids")
                    } else {
                        RestoreFromCloudDialogFragment.newInstance(
                            data.backups,
                            data.remoteAccounts
                        )
                            .show(supportFragmentManager, FRAGMENT_TAG_RESTORE)
                    }
                } else {
                    showSnackBar("Neither backups nor sync accounts found")
                }
            }
        }
    }

    override fun onPostRestoreTask(result: Result<Unit>) {
        super.onPostRestoreTask(result)
        result.onSuccess {
            restartAfterRestore()
        }
    }

    fun setupFromBackup(backup: String?, password: String?) {
        prefHandler.isOnboardingCompleted = true
        doRestore(
            Bundle(4).apply {
                putString(KEY_SYNC_ACCOUNT_NAME, accountName)
                putString(KEY_BACKUP_FROM_SYNC, backup)
                putString(KEY_PASSWORD, password)
            }
        )
    }

    fun setupFromSyncAccounts(syncAccounts: List<AccountMetaData>) {
        prefHandler.isOnboardingCompleted = true
        doWithEncryptionCheck {
            showSnackBarIndefinite(R.string.progress_dialog_fetching_data_from_sync_backend)
            syncViewModel.setupFromSyncAccounts(syncAccounts.map { it.uuid }, accountName!!)
                .observe(this) { result ->
                    dismissSnackBar()
                    result.onSuccess {
                        start()
                    }.onFailure {
                        showDismissibleSnackBar(it.safeMessage)
                    }
                }
        }
    }

    override fun onNegative(args: Bundle) {
        if (args.getInt(ConfirmationDialogFragment.KEY_COMMAND_NEGATIVE) ==
            R.id.ENCRYPT_CANCEL_COMMAND
        ) {
            prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, false)
            viewModel.setSqlEncrypt(false)
        }
    }

    override fun startBanking() {
        bankingFeature.bankingActivityClass?.let {
            startBanking.launch(Intent(this, bankingFeature.bankingActivityClass))
        } ?: run {
            showSnackBar("BankingFeature not installed")
        }
    }
}
