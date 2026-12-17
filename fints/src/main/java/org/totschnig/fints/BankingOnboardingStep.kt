package org.totschnig.fints

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import java.time.LocalDate
import kotlinx.coroutines.flow.filterNotNull
import org.totschnig.fints.BankingViewModel.WorkState
import org.totschnig.fints.R as RF
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.rememberMutableStateMapOf

@Composable
internal fun BankingOnboardingStep(
    onBeforeDbWrite: (() -> Unit) -> Unit,
    onComplete: () -> Unit,
    onBusyChanged: (Boolean) -> Unit,
    onShowMessage: (String, () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val activity = checkNotNull(LocalActivity.current as? ComponentActivity)
    val viewModel = remember(activity) {
        ViewModelProvider(activity)[BankingViewModel::class.java].also { vm ->
            DaggerFinTSComponent.builder()
                .appComponent((context.applicationContext as MyApplication).appComponent)
                .build()
                .inject(vm)
        }
    }

    val bankingCredentials: MutableState<BankingCredentials> =
        rememberSaveable { mutableStateOf(BankingCredentials.EMPTY) }

    val workState by viewModel.workState.collectAsState()
    val errorState by viewModel.errorState.collectAsState()
    val tanRequested by viewModel.tanRequested.observeAsState()
    val tanMediumRequested by viewModel.tanMediumRequested.observeAsState()
    val pushTanRequested by viewModel.pushTanRequested.observeAsState()
    val secMechRequested by viewModel.secMechRequested.observeAsState()

    val isLoading = workState is WorkState.Loading
    LaunchedEffect(isLoading) {
        onBusyChanged(isLoading)
    }

    LaunchedEffect(viewModel) {
        viewModel.instMessage
            .filterNotNull()
            .collect { message ->
                onShowMessage(message) {
                    viewModel.messageShown()
                }
            }
    }

    DisposableEffect(viewModel) {
        onDispose {
            if (!activity.isChangingConfigurations) {
                onBusyChanged(false)
                viewModel.onSetupDialogDismissed()
                viewModel.reset()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (val state = workState) {
            is WorkState.Loading -> {
                Loading(state.message)
            }

            is WorkState.AccountsLoaded -> {
                val selectedAccounts = rememberMutableStateMapOf<Int, AccountImportConfig>()
                var nrDays: Long? by rememberSaveable { mutableStateOf(null) }
                val createAccountLabel = stringResource(R.string.menu_create_account)
                val targetOptions = remember(createAccountLabel) {
                    listOf(0L to createAccountLabel)
                }

                Text(
                    text = stringResource(RF.string.select_accounts),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                AccountSelectionContent(
                    supportedGvs = state.supportedGvs,
                    accounts = state.accounts,
                    selectedAccounts = selectedAccounts,
                    targetOptions = targetOptions,
                    nrDays = nrDays,
                    onNrDaysChanged = { nrDays = it },
                    errorMessage = errorState,
                    showExistingAccountHelp = false,
                    onUpdateGv = { _, _ -> }
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.onSetupDialogDismissed()
                            viewModel.reset()
                        }
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    Button(
                        onClick = {
                            viewModel.importAccounts(
                                bankingCredentials.value,
                                state.bank,
                                state.accounts.mapIndexedNotNull { index, pair ->
                                    selectedAccounts[index]?.takeIf { it.isSelected }
                                        ?.let { pair.first to it }
                                },
                                nrDays?.let { LocalDate.now().minusDays(it) }
                            )
                        },
                        enabled = selectedAccounts.values.any { it.isSelected }
                    ) {
                        Text(stringResource(R.string.menu_import))
                    }
                }
            }

            is WorkState.Success -> {
                Error(errorMessage = errorState)
                if (state.message.isNotEmpty()) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onComplete,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.onboarding_get_started))
                }
            }

            is WorkState.Abort -> {
                Error(errorMessage = errorState)
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { viewModel.reset() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            }

            else -> {
                val autofillManager = LocalAutofillManager.current
                fun onSubmitCredentials() {
                    autofillManager?.commit()
                    onBeforeDbWrite {
                        viewModel.addBank(
                            bankingCredentials = bankingCredentials.value,
                            skipDuplicateCheck = true
                        )
                    }
                }

                Error(errorMessage = errorState)
                Help(
                    listOf(
                        stringResource(RF.string.fints_intro_1),
                        stringResource(RF.string.fints_intro_2)
                    )
                )
                BankingCredentials(
                    bankingCredentials = bankingCredentials,
                    onDone = ::onSubmitCredentials,
                    searchBanks = viewModel::searchBanks
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = ::onSubmitCredentials,
                    enabled = bankingCredentials.value.isComplete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Text(stringResource(RF.string.load))
                }
            }
        }
    }

    TanDialog(tanRequested)
    TanMediaDialog(tanMediumRequested)
    PushTanDialog(pushTanRequested)
    SecMechDialog(secMechRequested)
}
