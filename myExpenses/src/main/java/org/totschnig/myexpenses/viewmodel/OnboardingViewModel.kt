package org.totschnig.myexpenses.viewmodel

import android.app.Application
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.tracking.Tracker
import javax.inject.Inject

enum class OnboardingStep {
    WELCOME,
    ACCOUNT_SETUP
}

data class OnboardingUiState(
    val currentStep: OnboardingStep = OnboardingStep.WELCOME,
    val accountColor: Int = Account.DEFAULT_COLOR,
    val moreOptionsShown: Boolean = false,
    val sqlEncrypt: Boolean = false,
    val trackingEnabled: Boolean = true,
    val crashReportsEnabled: Boolean = true,
    val autoBackupEnabled: Boolean = false
)

class OnboardingViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : ContentResolvingAndroidViewModel(application) {

    @Inject
    lateinit var tracker: Tracker

    @Inject
    lateinit var crashHandler: CrashHandler

    val backupPassphraseState = TextFieldState()

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _accountSaved = MutableLiveData<Result<Unit>>()
    val accountSave: LiveData<Result<Unit>> = _accountSaved

    private val securePrefs by lazy {
        getApplication<MyApplication>().appComponent.securePreferenceDataStore()
    }

    fun initPreferences() {
        _uiState.update {
            it.copy(
                sqlEncrypt = prefHandler.encryptDatabase,
                trackingEnabled = prefHandler.getBoolean(PrefKey.TRACKING, true),
                crashReportsEnabled = prefHandler.getBoolean(PrefKey.CRASHREPORT_ENABLED, true),
                autoBackupEnabled = prefHandler.getBoolean(PrefKey.AUTO_BACKUP, false)
            )
        }
    }

    fun setStep(step: OnboardingStep) {
        _uiState.update { it.copy(currentStep = step) }
    }

    fun setAccountColor(color: Int) {
        _uiState.update { it.copy(accountColor = color) }
    }

    fun setMoreOptionsShown(shown: Boolean) {
        _uiState.update { it.copy(moreOptionsShown = shown) }
    }

    fun setSqlEncrypt(enabled: Boolean) {
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, enabled)
        _uiState.update { it.copy(sqlEncrypt = enabled) }
    }

    fun setTrackingEnabled(enabled: Boolean) {
        _uiState.update { it.copy(trackingEnabled = enabled) }
    }

    fun setCrashReportsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(crashReportsEnabled = enabled) }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        _uiState.update { it.copy(autoBackupEnabled = enabled) }
    }

    fun applyPrivacySettings() {
        val currentState = _uiState.value
        val passphrase = backupPassphraseState.text.toString()
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, currentState.sqlEncrypt)
        prefHandler.putBoolean(PrefKey.TRACKING, currentState.trackingEnabled)
        tracker.setEnabled(currentState.trackingEnabled)
        prefHandler.putBoolean(PrefKey.CRASHREPORT_ENABLED, currentState.crashReportsEnabled)
        crashHandler.setEnabled(currentState.crashReportsEnabled)
        prefHandler.putBoolean(PrefKey.AUTO_BACKUP, currentState.autoBackupEnabled)
        if (passphrase.isNotEmpty()) {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), passphrase)
        } else {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), null)
        }
    }

    fun saveAccountAndComplete(account: Account) {
        viewModelScope.launch(context = coroutineContext()) {
            applyPrivacySettings()

            _accountSaved.postValue(runCatching {
                prefHandler.isOnboardingCompleted = true
                val accountType = account.type?.name?.let { repository.findAccountType(it) } ?: account.type
                account.copy(type = accountType).createIn(repository)
                Unit
            })
        }
    }
}
