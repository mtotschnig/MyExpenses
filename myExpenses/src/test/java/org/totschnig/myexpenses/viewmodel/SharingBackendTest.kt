package org.totschnig.myexpenses.viewmodel

import android.accounts.AccountManager
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.provider.SharingStatus
import org.totschnig.myexpenses.sync.BackendService
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_ENCRYPTED
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SYNC_PROVIDER_URL
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getAccount

@RunWith(AndroidJUnit4::class)
class SharingBackendTest : BaseTestWithRepository() {
    private val url = "https://example.invalid/synthetic"
    private val name = BackendService.WEBDAV.buildAccountName(url)
    private val account = getAccount(name)
    private val manager = AccountManager.get(application)
    private val model = SyncViewModel(application)

    @Before
    fun setup() {
        application.appComponent.inject(model)
        val data = Bundle().apply { putString(KEY_SYNC_PROVIDER_URL, url) }
        check(manager.addAccountExplicitly(account, null, data))
        insertAccount("Shared", syncAccountName = name)
        insertAccount("Private")
    }

    private suspend fun read() = model.sharingBackend(name).getOrThrow()

    @Test
    fun joinRetryAndOptOutAreScopedToOneAccount() = runBlocking {
        val first = read()
        assertThat(first.settings.linkedAccounts).isEqualTo(1)
        assertThat(first.encrypted).isFalse()
        assertThat(first.settings.status).isEqualTo(SharingStatus.OFF)
        model.saveSharing(first, emptySet()).getOrThrow()
        val joined = read()
        assertThat(joined.settings.enabled).isTrue()
        assertThat(joined.settings.status).isEqualTo(SharingStatus.PENDING)
        assertThat(model.saveSharing(first, emptySet()).isFailure).isTrue()
        model.saveSharing(joined, emptySet()).getOrThrow()
        val retry = read()
        assertThat(retry.grant).isNotEqualTo(joined.grant)
        model.saveSharing(retry, null).getOrThrow()
        assertThat(read().settings.enabled).isFalse()
    }

    @Test
    fun changingEncryptionOrDestinationRequiresANewDecision() = runBlocking {
        val readable = read()
        manager.setUserData(account, KEY_ENCRYPTED, "true")
        assertThat(model.saveSharing(readable, emptySet()).isFailure).isTrue()
        val encrypted = read()
        assertThat(encrypted.encrypted).isTrue()
        manager.setUserData(account, KEY_SYNC_PROVIDER_URL, "$url/replacement")
        assertThat(model.saveSharing(encrypted, emptySet()).isFailure).isTrue()
        assertThat(read().settings.enabled).isFalse()
    }

    @Test
    fun removingAndRecreatingAnAndroidAccountDoesNotRestoreConsent() = runBlocking {
        model.saveSharing(read(), emptySet()).getOrThrow()
        model.pauseSharing(name)
        check(manager.removeAccountExplicitly(account))
        val data = Bundle().apply { putString(KEY_SYNC_PROVIDER_URL, url) }
        check(manager.addAccountExplicitly(account, null, data))
        assertThat(read().grant).isNull()
        assertThat(read().settings.enabled).isFalse()
    }
}
