package org.totschnig.myexpenses.feature

import android.app.Activity
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentManager
import org.totschnig.myexpenses.db2.FinTsAttribute
import org.totschnig.myexpenses.model2.Bank

interface BankingFeature {
    companion object : BankingFeature {
        const val TAG = "Banking"
    }

    val bankingActivityClass: Class<out Activity>?
        get() = null

    fun startSyncFragment(
        bankId: Long,
        accountId: Long,
        accountTypeId: Long,
        fragmentManager: FragmentManager
    ) {
    }

    val bankIconRenderer: @Composable ((Modifier, Bank) -> Unit)?
        get() = null

    val onboardingStepRenderer: (
        @Composable (
            onBeforeDbWrite: (() -> Unit) -> Unit,
            onComplete: () -> Unit,
            onBusyChanged: (Boolean) -> Unit,
            onShowMessage: (String, () -> Unit) -> Unit
        ) -> Unit
    )?
        get() = null

    @DrawableRes
    fun bankIcon(bank: Bank): Int? = null

    fun syncMenuTitle(context: Context): String = "FinTS"

    fun resolveAttributeLabel(context: Context, finTsAttribute: FinTsAttribute): String =
        finTsAttribute.name
}
