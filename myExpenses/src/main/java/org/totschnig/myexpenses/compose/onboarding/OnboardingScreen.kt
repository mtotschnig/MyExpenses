package org.totschnig.myexpenses.compose.onboarding

import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.data.Currency

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    currencies: List<Currency>,
    defaultCurrencyCode: String,
    accountTypes: List<AccountType>,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onRestoreLocalClick: () -> Unit,
    onRestoreCloudClick: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onStartBankingClick: () -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    modifier: Modifier = Modifier,
    isBankingAvailable: Boolean = LocalResources.current.getBoolean(R.bool.fints)
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val defaultLabel = stringResource(R.string.default_account_name)

    LaunchedEffect(defaultLabel, defaultCurrencyCode, accountTypes) {
        viewModel.initDefaultLabel(defaultLabel)
        viewModel.initDefaultCurrency(defaultCurrencyCode)
        viewModel.initDefaultAccountType(accountTypes)
    }

    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            viewModel.applyPrivacySettings()
                            viewModel.setShowRestoreBottomSheet(true)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = stringResource(R.string.onboarding_btn_restore),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Button(
                        enabled = uiState.maxChapterReached >= 3,
                        onClick = {
                            viewModel.saveAccountAndComplete()
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_get_started),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // App Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Image(
                    painter = rememberDrawablePainter(
                        remember(context) {
                            AppCompatResources.getDrawable(context, R.mipmap.ic_myexpenses)
                        }
                    ),
                    contentDescription = stringResource(id = R.string.app_name),
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(
                        R.string.onboarding_welcome_title,
                        stringResource(R.string.app_name)
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.onboarding_welcome_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            // ==========================================
            // STEP 1: How it works
            // ==========================================
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.activeChapter == 1) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = uiState.maxChapterReached >= 1) {
                                viewModel.navigateToChapter(
                                    if (uiState.activeChapter ==
                                        1
                                    ) {
                                        2
                                    } else {
                                        1
                                    }
                                )
                            }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (uiState.maxChapterReached > 1) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = "1. How it works",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Icon(
                            imageVector = if (uiState.activeChapter == 1) {
                                Icons.Default.ExpandLess
                            } else {
                                Icons.Default.ExpandMore
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = uiState.activeChapter == 1
                    ) {
                        PrivacyPrinciplesStep(
                            onNextClick = { viewModel.navigateToChapter(2) }
                        )
                    }
                }
            }

            // ==========================================
            // STEP 2: Security & Privacy
            // ==========================================
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.activeChapter == 2) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = uiState.maxChapterReached >= 2) {
                                viewModel.navigateToChapter(
                                    if (uiState.activeChapter ==
                                        2
                                    ) {
                                        3
                                    } else {
                                        2
                                    }
                                )
                            }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (uiState.maxChapterReached > 2) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = "2. Security & Privacy",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (uiState.maxChapterReached >= 2) {
                            Icon(
                                imageVector = if (uiState.activeChapter == 2) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = uiState.activeChapter == 2
                    ) {
                        SafeguardsStep(
                            sqlEncrypt = uiState.sqlEncrypt,
                            onSqlEncryptChanged = { viewModel.setSqlEncrypt(it) },
                            trackingEnabled = uiState.trackingEnabled,
                            onTrackingChanged = { viewModel.setTrackingEnabled(it) },
                            crashReportsEnabled = uiState.crashReportsEnabled,
                            onCrashReportsChanged = { viewModel.setCrashReportsEnabled(it) },
                            autoBackupEnabled = uiState.autoBackupEnabled,
                            onAutoBackupChanged = { viewModel.setAutoBackupEnabled(it) },
                            backupPassphrase = viewModel.backupPassphraseState,
                            onLearnMoreEncrypt = onLearnMoreEncrypt,
                            onNextClick = {
                                viewModel.applyPrivacySettings()
                                viewModel.navigateToChapter(3)
                            }
                        )
                    }
                }
            }

            // ==========================================
            // STEP 3: Initial Setup
            // ==========================================
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.activeChapter == 3) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = uiState.maxChapterReached >= 3) {
                                viewModel.navigateToChapter(
                                    if (uiState.activeChapter ==
                                        3
                                    ) {
                                        0
                                    } else {
                                        3
                                    }
                                )
                            }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "3. Initial Setup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (uiState.activeChapter == 3) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        if (uiState.maxChapterReached >= 3) {
                            Icon(
                                imageVector = if (uiState.activeChapter == 3) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = uiState.activeChapter == 3
                    ) {
                        AccountSetupStep(
                            labelState = viewModel.labelState,
                            amountState = viewModel.amountState,
                            selectedCurrencyCode = uiState.selectedCurrencyCode,
                            onCurrencyCodeChange = { viewModel.setSelectedCurrencyCode(it) },
                            currencies = currencies,
                            selectedAccountType = uiState.selectedAccountType,
                            onAccountTypeChange = { viewModel.setSelectedAccountType(it) },
                            accountTypes = accountTypes,
                            descriptionState = viewModel.descriptionState,
                            accountColor = uiState.accountColor,
                            onAccountColorChange = { viewModel.setAccountColor(it) }
                        )
                    }
                }
            }
        }
    }

    if (uiState.showRestoreBottomSheet) {
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowRestoreBottomSheet(false) },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_restore_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )

                ListItem(
                    leadingContent = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.setShowRestoreBottomSheet(false)
                            viewModel.applyPrivacySettings()
                            onRestoreLocalClick()
                        }
                ) {
                    Text(stringResource(R.string.onboarding_restore_from_local))
                }

                if (syncAccounts.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    syncAccounts.forEach { accountName ->
                        ListItem(
                            leadingContent = {
                                Icon(
                                    Icons.Default.CloudDownload,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setShowRestoreBottomSheet(false)
                                    viewModel.applyPrivacySettings()
                                    onRestoreCloudClick(accountName)
                                }
                        ) { Text(accountName) }
                    }
                }

                if (availableSyncBackends.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = stringResource(R.string.onboarding_restore_from_cloud),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    availableSyncBackends.forEach { (backendId, backendLabel) ->
                        ListItem(
                            leadingContent = {
                                Icon(
                                    Icons.Default.Cloud,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setShowRestoreBottomSheet(false)
                                    viewModel.applyPrivacySettings()
                                    onStartSyncBackendClick(backendId)
                                }
                        ) { Text(backendLabel) }
                    }
                }

                if (isBankingAvailable) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Default.AccountBalance,
                                contentDescription = null
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setShowRestoreBottomSheet(false)
                                viewModel.applyPrivacySettings()
                                onStartBankingClick()
                            }
                    ) { Text("Banking") }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
