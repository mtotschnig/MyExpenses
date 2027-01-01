package org.totschnig.myexpenses.viewmodel

import android.accounts.AccountManager
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.provider.PartyDebtState
import org.totschnig.myexpenses.provider.SharingSettings
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.disableSharing
import org.totschnig.myexpenses.provider.enableSharing
import org.totschnig.myexpenses.provider.settings
import org.totschnig.myexpenses.sync.BackendService
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_ENCRYPTED
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SHARING_GRANT
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SYNC_PROVIDER_URL
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SYNC_PROVIDER_USERNAME
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getAccount

internal class SharingBackend(
    val name: String,
    val encrypted: Boolean,
    val settings: SharingSettings,
    val grant: String?,
    val url: String,
    val user: String?
)

private fun <T> SyncViewModel.withState(
    name: String,
    edit: Boolean = false,
    action: PartyDebtState.() -> T
): T {
    val client = checkNotNull(
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)
    )
    return client.use {
        val provider = it.localContentProvider as TransactionProvider
        val result = PartyDebtState(provider.helper.writableDatabase, name).action()
        if (edit) {
            provider.dirty = true
            provider.notifyChange(TransactionProvider.DEBTS_URI, false)
        }
        result
    }
}

private fun SyncViewModel.readBackend(name: String): SharingBackend {
    require(BackendService.forAccount(name).getOrNull() == BackendService.WEBDAV)
    val manager = AccountManager.get(getApplication())
    val account = getAccount(name)
    val grant = manager.getUserData(account, KEY_SHARING_GRANT)
    return SharingBackend(
        name,
        manager.getUserData(account, KEY_ENCRYPTED) != null,
        withState(name) { settings(grant) },
        grant,
        checkNotNull(manager.getUserData(account, KEY_SYNC_PROVIDER_URL)),
        manager.getUserData(account, KEY_SYNC_PROVIDER_USERNAME)
    )
}

internal suspend fun SyncViewModel.sharingBackend(name: String) = withContext(Dispatchers.IO) {
    runCatching { readBackend(name) }
}

internal suspend fun SyncViewModel.saveSharing(
    shown: SharingBackend,
    choices: Set<String>?
) = withContext(Dispatchers.IO) {
    runCatching {
        val current = readBackend(shown.name)
        check(current.url == shown.url && current.user == shown.user)
        check(current.encrypted == shown.encrypted && current.grant == shown.grant)
        if (choices == null) {
            withState(shown.name, edit = true) { disableSharing() }
        } else {
            check(current.settings.acknowledged == shown.settings.acknowledged)
            // Rotate on each approval so an in-flight pass cannot commit a superseded selection.
            val manager = AccountManager.get(getApplication())
            val account = getAccount(shown.name)
            val grant = UUID.randomUUID().toString()
            withState(shown.name, edit = true) {
                enableSharing(grant, choices, shown.grant, shown.settings.matches)
            }
            manager.setUserData(account, KEY_SHARING_GRANT, grant)
            check(manager.getUserData(account, KEY_SHARING_GRANT) == grant)
        }
    }
}

internal fun SyncViewModel.pauseSharing(name: String) {
    if (BackendService.forAccount(name).getOrNull() != BackendService.WEBDAV) return
    withState(name, edit = true) { disableSharing() }
    AccountManager.get(getApplication()).setUserData(getAccount(name), KEY_SHARING_GRANT, null)
}
