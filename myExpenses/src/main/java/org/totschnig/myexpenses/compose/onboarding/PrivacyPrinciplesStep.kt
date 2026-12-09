package org.totschnig.myexpenses.compose.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags

@Composable
fun PrivacyPrinciplesStep(
    onNextClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(12.dp))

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

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = onNextClick,
            modifier = Modifier.fillMaxWidth().testTag(TestTags.Onboarding.STEP_1_NEXT)
        ) {
            Text(stringResource(com.android.setupwizardlib.R.string.suw_next_button_label))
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
