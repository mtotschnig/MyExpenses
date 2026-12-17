package org.totschnig.myexpenses.compose.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.viewmodel.OnboardingPath

@Composable
fun PrivacyPrinciplesStep(
    isBusy: Boolean,
    isBankingAvailable: Boolean,
    onSelectPath: (OnboardingPath) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        PrivacyFeatureRow(
            icon = Icons.Default.Lock,
            text = stringResource(R.string.onboarding_privacy_bullet_no_account)
        )
        Spacer(modifier = Modifier.height(10.dp))
        PrivacyFeatureRow(
            icon = Icons.Default.PhoneAndroid,
            text = stringResource(R.string.onboarding_privacy_bullet_local_only)
        )
        Spacer(modifier = Modifier.height(10.dp))
        PrivacyFeatureRow(
            icon = Icons.Default.CloudDownload,
            text = stringResource(R.string.onboarding_privacy_bullet_byoc)
        )

        Spacer(modifier = Modifier.height(24.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.LeadingButton(
                        onClick = { onSelectPath(OnboardingPath.MANUAL) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag(TestTags.Onboarding.START_FRESH)
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_get_started),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                },
                trailingButton = {
                    Box {
                        SplitButtonDefaults.TrailingButton(
                            checked = menuExpanded,
                            onCheckedChange = { menuExpanded = it },
                            enabled = !isBusy,
                            modifier = Modifier.testTag(TestTags.Onboarding.PATH_MENU)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(
                                    androidx.appcompat.R.string.abc_action_menu_overflow_description
                                )
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.onboarding_path_restore_backup))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.FolderZip, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onSelectPath(OnboardingPath.RESTORE)
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.onboarding_path_sync_cloud))
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Cloud, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onSelectPath(OnboardingPath.SYNC)
                                }
                            )
                            if (isBankingAvailable) {
                                DropdownMenuItem(
                                    text = {
                                        Text("Banking")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.AccountBalance,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onSelectPath(OnboardingPath.BANKING)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun PrivacyFeatureRow(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
