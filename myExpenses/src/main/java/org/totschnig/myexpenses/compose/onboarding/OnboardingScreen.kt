package org.totschnig.myexpenses.compose.onboarding

import android.content.Context
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Security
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
import androidx.compose.material3.SheetState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.viewmodel.OnboardingChapter
import org.totschnig.myexpenses.viewmodel.OnboardingChapter.HOW_IT_WORKS
import org.totschnig.myexpenses.viewmodel.OnboardingChapter.INITIAL_SETUP
import org.totschnig.myexpenses.viewmodel.OnboardingChapter.SECURITY_PRIVACY
import org.totschnig.myexpenses.viewmodel.OnboardingUiState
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

    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val widthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val isExpandedWindow = widthDp >= 840.dp

    LaunchedEffect(defaultLabel, defaultCurrencyCode, accountTypes) {
        viewModel.initDefaultLabel(defaultLabel)
        viewModel.initDefaultCurrency(defaultCurrencyCode)
        viewModel.initDefaultAccountType(accountTypes)
    }

    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            OnboardingBottomBar(
                maxChapterReached = uiState.maxChapterReached,
                onRestoreClick = {
                    viewModel.applyPrivacySettings()
                    viewModel.setShowRestoreBottomSheet(true)
                },
                onGetStartedClick = {
                    viewModel.saveAccountAndComplete()
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (isExpandedWindow) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1100.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    // Left Column: Branding & Step Navigation Rail
                    Column(
                        modifier = Modifier.weight(NAV_PANE_WEIGHT),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        OnboardingHeader(context = context)

                        Spacer(modifier = Modifier.height(24.dp))

                        OnboardingNavRail(
                            uiState = uiState,
                            onNavigateToChapter = viewModel::navigateToChapter
                        )
                    }

                    // Right Column: Active Step Content
                    Column(
                        modifier = Modifier.weight(CONTENT_PANE_WEIGHT)
                    ) {
                        AnimatedContent(
                            targetState = uiState.activeChapter,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "onboarding_step_crossfade"
                        ) { activeChapter ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            ) {
                                Column(modifier = Modifier.padding(24.dp)) {
                                    when (activeChapter) {
                                        HOW_IT_WORKS -> {
                                            Text(
                                                text = HOW_IT_WORKS.title(),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            PrivacyPrinciplesStep(
                                                onNextClick = {
                                                    viewModel.navigateToChapter(
                                                        SECURITY_PRIVACY
                                                    )
                                                }
                                            )
                                        }

                                        SECURITY_PRIVACY -> {
                                            Text(
                                                text = SECURITY_PRIVACY.title(),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            SafeguardsStep(
                                                sqlEncrypt = uiState.sqlEncrypt,
                                                onSqlEncryptChanged = {
                                                    viewModel.setSqlEncrypt(it)
                                                },
                                                trackingEnabled = uiState.trackingEnabled,
                                                onTrackingChanged = {
                                                    viewModel.setTrackingEnabled(it)
                                                },
                                                crashReportsEnabled = uiState.crashReportsEnabled,
                                                onCrashReportsChanged = {
                                                    viewModel.setCrashReportsEnabled(it)
                                                },
                                                autoBackupEnabled = uiState.autoBackupEnabled,
                                                onAutoBackupChanged = {
                                                    viewModel.setAutoBackupEnabled(it)
                                                },
                                                backupPassphrase = viewModel.backupPassphraseState,
                                                onLearnMoreEncrypt = onLearnMoreEncrypt,
                                                onNextClick = {
                                                    viewModel.applyPrivacySettings()
                                                    viewModel.navigateToChapter(
                                                        INITIAL_SETUP
                                                    )
                                                }
                                            )
                                        }

                                        else -> {
                                            Text(
                                                text = INITIAL_SETUP.title(),
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            AccountSetupStep(
                                                labelState = viewModel.labelState,
                                                amountState = viewModel.amountState,
                                                selectedCurrencyCode = uiState.selectedCurrencyCode,
                                                onCurrencyCodeChange = {
                                                    viewModel.setSelectedCurrencyCode(it)
                                                },
                                                currencies = currencies,
                                                selectedAccountType = uiState.selectedAccountType,
                                                onAccountTypeChange = {
                                                    viewModel.setSelectedAccountType(it)
                                                },
                                                accountTypes = accountTypes,
                                                descriptionState = viewModel.descriptionState,
                                                accountColor = uiState.accountColor,
                                                onAccountColorChange = {
                                                    viewModel.setAccountColor(it)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OnboardingHeader(context = context)

                    HowItWorksCard(
                        uiState = uiState,
                        onNavigateToChapter = viewModel::navigateToChapter
                    )

                    SecurityPrivacyCard(
                        uiState = uiState,
                        viewModel = viewModel,
                        onLearnMoreEncrypt = onLearnMoreEncrypt
                    )

                    InitialSetupCard(
                        uiState = uiState,
                        viewModel = viewModel,
                        currencies = currencies,
                        accountTypes = accountTypes
                    )
                }
            }
        }
    }

    if (uiState.showRestoreBottomSheet) {
        RestoreBottomSheet(
            sheetState = sheetState,
            syncAccounts = syncAccounts,
            availableSyncBackends = availableSyncBackends,
            isBankingAvailable = isBankingAvailable,
            onDismiss = { viewModel.setShowRestoreBottomSheet(false) },
            onRestoreLocalClick = {
                viewModel.setShowRestoreBottomSheet(false)
                viewModel.applyPrivacySettings()
                onRestoreLocalClick()
            },
            onRestoreCloudClick = { accountName ->
                viewModel.setShowRestoreBottomSheet(false)
                viewModel.applyPrivacySettings()
                onRestoreCloudClick(accountName)
            },
            onStartSyncBackendClick = { backendId ->
                viewModel.setShowRestoreBottomSheet(false)
                viewModel.applyPrivacySettings()
                onStartSyncBackendClick(backendId)
            },
            onStartBankingClick = {
                viewModel.setShowRestoreBottomSheet(false)
                viewModel.applyPrivacySettings()
                onStartBankingClick()
            }
        )
    }
}

@Composable
private fun OnboardingNavRail(
    uiState: OnboardingUiState,
    onNavigateToChapter: (OnboardingChapter) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Steps",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val step1Selected = uiState.activeChapter == HOW_IT_WORKS
            Surface(
                onClick = { onNavigateToChapter(HOW_IT_WORKS) },
                shape = MaterialTheme.shapes.medium,
                color = if (step1Selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        tint = if (step1Selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = HOW_IT_WORKS.title(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (step1Selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (step1Selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }

            val step2Selected = uiState.activeChapter == SECURITY_PRIVACY
            val step2Enabled = uiState.maxChapterReached >= SECURITY_PRIVACY
            Surface(
                onClick = { if (step2Enabled) onNavigateToChapter(SECURITY_PRIVACY) },
                enabled = step2Enabled,
                shape = MaterialTheme.shapes.medium,
                color = if (step2Selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = if (step2Selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = SECURITY_PRIVACY.title(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (step2Selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (step2Enabled) {
                                if (step2Selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            }
                        )
                        if (step2Enabled) {
                            Text(
                                text = if (uiState.sqlEncrypt) {
                                    "Database Encrypted"
                                } else {
                                    "Standard Storage"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            val step3Selected = uiState.activeChapter == INITIAL_SETUP
            val step3Enabled = uiState.maxChapterReached >= INITIAL_SETUP
            Surface(
                onClick = { if (step3Enabled) onNavigateToChapter(INITIAL_SETUP) },
                enabled = step3Enabled,
                shape = MaterialTheme.shapes.medium,
                color = if (step3Selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = if (step3Selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = INITIAL_SETUP.title(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (step3Selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (step3Enabled) {
                            if (step3Selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingBottomBar(
    maxChapterReached: OnboardingChapter,
    onRestoreClick: () -> Unit,
    onGetStartedClick: () -> Unit
) {
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1100.dp)
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onRestoreClick) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = stringResource(R.string.onboarding_btn_restore),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Button(
                    enabled = maxChapterReached >= INITIAL_SETUP,
                    onClick = onGetStartedClick
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_get_started),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeader(context: Context) {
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
}

val stepInnerPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp)

@Composable
private fun HowItWorksCard(
    uiState: OnboardingUiState,
    onNavigateToChapter: (OnboardingChapter) -> Unit
) {
    val isCurrentActive = uiState.activeChapter == HOW_IT_WORKS
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrentActive) {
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
                    .clickable {
                        onNavigateToChapter(
                            if (isCurrentActive) {
                                SECURITY_PRIVACY
                            } else {
                                HOW_IT_WORKS
                            }
                        )
                    }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = HOW_IT_WORKS.title(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Icon(
                    imageVector = if (isCurrentActive) {
                        Icons.Default.ExpandLess
                    } else {
                        Icons.Default.ExpandMore
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                modifier = Modifier.padding(stepInnerPadding),
                visible = isCurrentActive
            ) {
                PrivacyPrinciplesStep(
                    onNextClick = { onNavigateToChapter(SECURITY_PRIVACY) }
                )
            }
        }
    }
}

@Composable
private fun SecurityPrivacyCard(
    uiState: OnboardingUiState,
    viewModel: OnboardingViewModel,
    onLearnMoreEncrypt: () -> Unit
) {
    val isCurrentActive = uiState.activeChapter == SECURITY_PRIVACY
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrentActive) {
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
                    .clickable(enabled = uiState.maxChapterReached >= SECURITY_PRIVACY) {
                        viewModel.navigateToChapter(
                            if (isCurrentActive) {
                                INITIAL_SETUP
                            } else {
                                SECURITY_PRIVACY
                            }
                        )
                    }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SECURITY_PRIVACY.title(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (uiState.maxChapterReached >= SECURITY_PRIVACY) {
                    Icon(
                        imageVector = if (isCurrentActive) {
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
                modifier = Modifier.padding(stepInnerPadding),
                visible = isCurrentActive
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
                        viewModel.navigateToChapter(INITIAL_SETUP)
                    }
                )
            }
        }
    }
}

@Composable
private fun InitialSetupCard(
    uiState: OnboardingUiState,
    viewModel: OnboardingViewModel,
    currencies: List<Currency>,
    accountTypes: List<AccountType>
) {
    val isCurrentActive = uiState.activeChapter == INITIAL_SETUP
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrentActive) {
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
                    .clickable(enabled = uiState.maxChapterReached >= INITIAL_SETUP) {
                        viewModel.navigateToChapter(
                            if (isCurrentActive) {
                                null
                            } else {
                                INITIAL_SETUP
                            }
                        )
                    }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = INITIAL_SETUP.title(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrentActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                if (uiState.maxChapterReached >= INITIAL_SETUP) {
                    Icon(
                        imageVector = if (isCurrentActive) {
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
                modifier = Modifier.padding(stepInnerPadding),
                visible = isCurrentActive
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestoreBottomSheet(
    sheetState: SheetState,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    isBankingAvailable: Boolean,
    onDismiss: () -> Unit,
    onRestoreLocalClick: () -> Unit,
    onRestoreCloudClick: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onStartBankingClick: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    .clickable(onClick = onRestoreLocalClick)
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
                            .clickable { onRestoreCloudClick(accountName) }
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
                            .clickable { onStartSyncBackendClick(backendId) }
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
                        .clickable(onClick = onStartBankingClick)
                ) { Text("Banking") }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private const val NAV_PANE_WEIGHT = 1f
private const val CONTENT_PANE_WEIGHT = 1.5f // 40% navigation rail, 60% active step content

@Composable
fun OnboardingChapter.title(): String = stringResource(
    R.string.onboarding_step_title_format,
    stepNumber,
    stringResource(titleResId)
)
