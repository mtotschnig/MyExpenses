package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.ContentProviderOperation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.math.BigDecimal
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.toContentValues
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.DbUtils
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.tracking.Tracker

enum class OnboardingPath {
    MANUAL,
    RESTORE,
    SYNC,
    BANKING
}

sealed interface OnboardingStep {
    data object Welcome : OnboardingStep

    data class Safeguards(val path: OnboardingPath) : OnboardingStep

    data object ManualAccountSetup : OnboardingStep

    data object RestoreBackup : OnboardingStep

    data object SyncBackendSelect : OnboardingStep

    data object BankingSetup : OnboardingStep

    fun previous(): OnboardingStep? = when (this) {
        Welcome -> null
        is Safeguards, RestoreBackup -> Welcome
        ManualAccountSetup -> Safeguards(OnboardingPath.MANUAL)
        SyncBackendSelect -> Safeguards(OnboardingPath.SYNC)
        BankingSetup -> Safeguards(OnboardingPath.BANKING)
    }
}

data class SafeguardsState(
    val sqlEncrypt: Boolean = false,
    val trackingEnabled: Boolean = true,
    val crashReportsEnabled: Boolean = true,
    val autoBackupEnabled: Boolean = false
)

data class ManualAccountState(
    val selectedCurrencyCode: String = "EUR",
    val selectedAccountType: AccountType = AccountType.CASH,
    val accountColor: Int = Account.DEFAULT_COLOR
)

data class RestoreBackupState(
    val encryptDatabase: Boolean = false
)

sealed interface SqlCryptContinuation {
    data class AdvanceFromSafeguards(val path: OnboardingPath) : SqlCryptContinuation

    data object LaunchLocalRestore : SqlCryptContinuation

    data class LaunchCloudBackupRestore(
        val accountName: String,
        val backup: String,
        val password: String?
    ) : SqlCryptContinuation
}

data class OnboardingUiState(
    val currentStep: OnboardingStep = OnboardingStep.Welcome,
    val safeguards: SafeguardsState = SafeguardsState(),
    val manualAccount: ManualAccountState = ManualAccountState(),
    val restore: RestoreBackupState = RestoreBackupState(),
    val isExecuting: Boolean = false,
    val awaitingSqlCrypt: Boolean = false,
    val bankingBusy: Boolean = false,
    val cloudLookupBusy: Boolean = false,
    val pendingSqlCryptConfirm: SqlCryptContinuation? = null
) {
    val isBusy: Boolean
        get() = isExecuting || awaitingSqlCrypt || bankingBusy || cloudLookupBusy
}

class OnboardingViewModel(
    application: Application
) : ContentResolvingAndroidViewModel(application) {

    @Inject
    lateinit var tracker: Tracker

    @Inject
    lateinit var crashHandler: CrashHandler

    // Form Text Fields (retained by ViewModel across rotation)
    val labelState = TextFieldState()
    val amountState = TextFieldState("0")
    val descriptionState = TextFieldState("")
    val backupPassphraseState = TextFieldState()

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _accountSave = MutableStateFlow<Result<Unit>?>(null)
    val accountSave: StateFlow<Result<Unit>?> = _accountSave.asStateFlow()

    private var pendingSqlCryptContinuation: SqlCryptContinuation? = null

    fun accountSaveProcessed() {
        _accountSave.value = null
    }

    var isExecuting: Boolean
        get() = _uiState.value.isExecuting
        set(value) {
            _uiState.update { it.copy(isExecuting = value) }
        }

    val isBusy: Boolean
        get() = _uiState.value.isBusy

    fun setBankingBusy(busy: Boolean) {
        _uiState.update { it.copy(bankingBusy = busy) }
    }

    fun setCloudLookupBusy(busy: Boolean) {
        _uiState.update { it.copy(cloudLookupBusy = busy) }
    }

    private val securePrefs by lazy {
        getApplication<MyApplication>().appComponent.securePreferenceDataStore()
    }

    fun initDefaultLabel(defaultLabel: String) {
        if (labelState.text.isEmpty()) {
            labelState.edit { replace(0, length, defaultLabel) }
        }
    }

    fun initDefaultCurrency(defaultCurrencyCode: String) {
        if (_uiState.value.manualAccount.selectedCurrencyCode == "EUR" &&
            defaultCurrencyCode.isNotEmpty()
        ) {
            _uiState.update {
                it.copy(
                    manualAccount = it.manualAccount.copy(
                        selectedCurrencyCode = defaultCurrencyCode
                    )
                )
            }
        }
    }

    fun initDefaultAccountType(accountTypes: List<AccountType>) {
        if (accountTypes.isNotEmpty() &&
            _uiState.value.manualAccount.selectedAccountType == AccountType.CASH
        ) {
            val defaultType = accountTypes.find { it.isCashAccount } ?: accountTypes.firstOrNull()
                ?: AccountType.CASH
            _uiState.update {
                it.copy(
                    manualAccount = it.manualAccount.copy(selectedAccountType = defaultType)
                )
            }
        }
    }

    fun selectPath(path: OnboardingPath) {
        if (isBusy) return
        val step = when (path) {
            OnboardingPath.MANUAL -> OnboardingStep.Safeguards(OnboardingPath.MANUAL)
            OnboardingPath.RESTORE -> OnboardingStep.RestoreBackup
            OnboardingPath.SYNC -> OnboardingStep.Safeguards(OnboardingPath.SYNC)
            OnboardingPath.BANKING -> OnboardingStep.Safeguards(OnboardingPath.BANKING)
        }
        navigateToStep(step)
    }

    fun navigateToStep(step: OnboardingStep) {
        _uiState.update {
            it.copy(
                currentStep = step,
                pendingSqlCryptConfirm = null
            )
        }
    }

    fun navigateBack(): Boolean {
        if (isBusy) return true
        val previous = _uiState.value.currentStep.previous() ?: return false
        navigateToStep(previous)
        return true
    }

    fun setSqlEncrypt(enabled: Boolean) {
        if (isBusy) return
        _uiState.update {
            it.copy(safeguards = it.safeguards.copy(sqlEncrypt = enabled))
        }
    }

    fun setTrackingEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(safeguards = it.safeguards.copy(trackingEnabled = enabled))
        }
    }

    fun setCrashReportsEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(safeguards = it.safeguards.copy(crashReportsEnabled = enabled))
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(safeguards = it.safeguards.copy(autoBackupEnabled = enabled))
        }
    }

    fun setRestoreEncryptDatabase(enabled: Boolean) {
        if (isBusy) return
        _uiState.update {
            it.copy(restore = it.restore.copy(encryptDatabase = enabled))
        }
    }

    fun setSelectedCurrencyCode(code: String) {
        _uiState.update {
            it.copy(manualAccount = it.manualAccount.copy(selectedCurrencyCode = code))
        }
    }

    fun setSelectedAccountType(type: AccountType) {
        _uiState.update {
            it.copy(manualAccount = it.manualAccount.copy(selectedAccountType = type))
        }
    }

    fun setAccountColor(color: Int) {
        _uiState.update {
            it.copy(manualAccount = it.manualAccount.copy(accountColor = color))
        }
    }

    fun requestSqlCryptConfirmation(continuation: SqlCryptContinuation) {
        if (isBusy) return
        _uiState.update { it.copy(pendingSqlCryptConfirm = continuation) }
    }

    fun dismissSqlCryptConfirmation() {
        _uiState.update { it.copy(pendingSqlCryptConfirm = null) }
    }

    fun confirmSqlCryptDownload(): SqlCryptContinuation? {
        val continuation = _uiState.value.pendingSqlCryptConfirm ?: return null
        pendingSqlCryptContinuation = continuation
        _uiState.update {
            it.copy(
                pendingSqlCryptConfirm = null,
                awaitingSqlCrypt = true
            )
        }
        return continuation
    }

    fun consumePendingSqlCryptContinuation(): SqlCryptContinuation? {
        val continuation = pendingSqlCryptContinuation ?: return null
        pendingSqlCryptContinuation = null
        _uiState.update { it.copy(awaitingSqlCrypt = false) }
        return continuation
    }

    fun clearPendingSqlCryptContinuation() {
        pendingSqlCryptContinuation = null
        _uiState.update { it.copy(awaitingSqlCrypt = false) }
    }

    fun applySafeguardsSettings() {
        val safeguards = _uiState.value.safeguards
        val passphrase = backupPassphraseState.text.toString()
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, safeguards.sqlEncrypt)
        prefHandler.putBoolean(PrefKey.TRACKING, safeguards.trackingEnabled)
        tracker.setEnabled(safeguards.trackingEnabled)
        prefHandler.putBoolean(PrefKey.CRASHREPORT_ENABLED, safeguards.crashReportsEnabled)
        crashHandler.setEnabled(safeguards.crashReportsEnabled)
        prefHandler.putBoolean(PrefKey.AUTO_BACKUP, safeguards.autoBackupEnabled)
        if (passphrase.isNotEmpty()) {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), passphrase)
        } else {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), null)
        }
    }

    val currentAccount: Account
        get() {
            val accountState = _uiState.value.manualAccount
            val parsedAmount = amountState.text.toString().toBigDecimalOrNull() ?: BigDecimal.ZERO
            val rawLabel = labelState.text.toString()
            val finalLabel = rawLabel.ifBlank { "Cash" }
            return Account(
                label = finalLabel,
                currency = accountState.selectedCurrencyCode,
                openingBalance = parsedAmount.movePointRight(2).longValueExact(),
                description = descriptionState.text.toString(),
                type = accountState.selectedAccountType,
                color = accountState.accountColor
            )
        }

    fun saveAccountAndComplete(account: Account = currentAccount) {
        if (isExecuting) return

        isExecuting = true
        viewModelScope.launch(context = coroutineContext()) {
            val result = runCatching {
                applySafeguardsSettings()
                prefHandler.putString(PrefKey.HOME_CURRENCY, account.currency)
                DbUtils.resetUncompletedDatabase(getApplication())
                val accountType =
                    account.type?.name?.let { repository.findAccountType(it) } ?: account.type
                val manualUuid = account.uuid ?: generateUuid()
                val ops = arrayListOf(
                    ContentProviderOperation.newInsert(TransactionProvider.ACCOUNTS_URI)
                        .withValues(
                            account.copy(type = accountType).toContentValues().apply {
                                put(KEY_UUID, manualUuid)
                            }
                        )
                        .build()
                )
                contentResolver.applyBatch(TransactionProvider.AUTHORITY, ops)
                if (!prefHandler.commitBoolean(PrefKey.ONBOARDING_COMPLETED, true)) {
                    throw IOException("Failed to persist onboarding completion")
                }
            }.onFailure {
                isExecuting = false
            }

            _accountSave.value = result
        }
    }

    fun prepareForBanking(onReady: () -> Unit) {
        if (isExecuting) return
        isExecuting = true
        viewModelScope.launch {
            val result = withContext(coroutineContext()) {
                runCatching {
                    applySafeguardsSettings()
                    DbUtils.resetUncompletedDatabase(getApplication())
                }
            }
            isExecuting = false
            result.onSuccess {
                onReady()
            }.onFailure {
                _accountSave.value = Result.failure(it)
            }
        }
    }
}
