package org.totschnig.myexpenses.provider

import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.di.AppComponent
import org.totschnig.myexpenses.preference.DecryptionException
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.SecurePreferenceDataStore

@RunWith(RobolectricTestRunner::class)
class BackupUtilsTest {

    @Test
    fun doBackup_whenDecryptionFails_returnsFailureWithRecoveryMessage() {
        val context = ApplicationProvider.getApplicationContext<MyApplication>()
        val mockPrefHandler = mock<PrefHandler>()
        whenever(
            mockPrefHandler.getKey(PrefKey.EXPORT_PASSWORD)
        ).thenReturn("security_export_password")

        val mockSecureStore = mock<SecurePreferenceDataStore>()
        whenever(mockSecureStore.getString(eq("security_export_password"), anyOrNull())).thenThrow(
            DecryptionException()
        )

        val mockAppComponent = mock<AppComponent>()
        whenever(mockAppComponent.securePreferenceDataStore()).thenReturn(mockSecureStore)
        whenever(mockAppComponent.prefHandler()).thenReturn(mockPrefHandler)
        context.appComponent = mockAppComponent

        val result = doBackup(context, mockPrefHandler, null)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).isEqualTo(
            context.getString(R.string.backup_error_passphrase_decryption)
        )
    }

    @Test
    fun listOldBackups_snapshotsLastModifiedOncePerFile() {
        val mockPrefHandler = mock<PrefHandler>()
        whenever(mockPrefHandler.getInt(PrefKey.PURGE_BACKUP_KEEP, 0)).thenReturn(2)
        whenever(mockPrefHandler.getBoolean(PrefKey.PURGE_BACKUP, false)).thenReturn(true)
        whenever(
            mockPrefHandler.requireString(PrefKey.BACKUP_FILE_PREFIX, "myexpenses-backup")
        ).thenReturn("myexpenses-backup")

        val files = (1..64).map { index ->
            mock<DocumentFile>().also { file ->
                whenever(file.name).thenReturn(
                    "myexpenses-backup-202601%02d-120000.zip".format(index)
                )
                // Subsequent calls returning 0L would violate TimSort's contract if not snapshotted
                whenever(file.lastModified()).thenReturn(index.toLong() * 1000L, 0L)
            }
        }
        val appDir = mock<DocumentFile>()
        whenever(appDir.listFiles()).thenReturn(files.reversed().toTypedArray())

        val oldBackups = listOldBackups(appDir, mockPrefHandler)

        assertThat(oldBackups).containsExactlyElementsIn(files.dropLast(2)).inOrder()
        files.forEach { verify(it, times(1)).lastModified() }
    }
}
