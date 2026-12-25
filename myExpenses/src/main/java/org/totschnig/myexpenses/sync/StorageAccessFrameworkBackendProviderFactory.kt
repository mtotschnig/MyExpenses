package org.totschnig.myexpenses.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import androidx.annotation.Keep
import androidx.core.net.toUri
import org.totschnig.myexpenses.activity.SafSetup

@Keep
class StorageAccessFrameworkBackendProviderFactory : SyncBackendProviderFactory() {

    override fun fromAccount(
        context: Context,
        account: Account,
        accountManager: AccountManager
    ) = StorageAccessFrameworkBackendProvider(
        context,
        accountManager.getSyncProviderUrl(account).toUri()
    )

    override val setupActivityClass = SafSetup::class.java
}
