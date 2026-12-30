package org.totschnig.myexpenses.provider

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.File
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

    @Test
    fun writePreferencesToXml_roundTripsThroughAndroidSharedPreferences() {
        val context = ApplicationProvider.getApplicationContext<MyApplication>()
        val sourcePrefs: Map<String, Any?> = linkedMapOf(
            "str_plain" to "hello world",
            "str_empty" to "",
            "str_whitespace" to "   ",
            "str_padded" to " padded ",
            "str_multiline" to "line1\nline2\tindented",
            "str_xml_chars" to "<tag attr=\"val\">&'test'</tag>",
            "str_unicode" to "€ 100 💰",
            "int_val" to Int.MIN_VALUE,
            "long_val" to Long.MAX_VALUE,
            "float_val" to 3.14f,
            "bool_true" to true,
            "bool_false" to false,
            "set_empty" to emptySet<String>(),
            "set_values" to setOf("alpha", "<beta>&gamma", "💰"),
            "null_val" to null,
            "unsupported_val" to Any()
        )

        val sharedPrefsDir = File(context.filesDir.parentFile!!, "shared_prefs").apply { mkdirs() }
        val prefsName = "backup_temp_roundtrip"
        val targetFile = File(sharedPrefsDir, "$prefsName.xml")

        writePreferencesToXml(sourcePrefs, targetFile)

        val restored = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        assertThat(restored.getString("str_plain", null)).isEqualTo("hello world")
        assertThat(restored.getString("str_empty", null)).isEqualTo("")
        assertThat(restored.getString("str_whitespace", null)).isEqualTo("   ")
        assertThat(restored.getString("str_padded", null)).isEqualTo(" padded ")
        assertThat(restored.getString("str_multiline", null)).isEqualTo("line1\nline2\tindented")
        assertThat(restored.getString("str_xml_chars", null))
            .isEqualTo("<tag attr=\"val\">&'test'</tag>")
        assertThat(restored.getString("str_unicode", null)).isEqualTo("€ 100 💰")
        assertThat(restored.getInt("int_val", 0)).isEqualTo(Int.MIN_VALUE)
        assertThat(restored.getLong("long_val", 0L)).isEqualTo(Long.MAX_VALUE)
        assertThat(restored.getFloat("float_val", 0f)).isEqualTo(3.14f)
        assertThat(restored.getBoolean("bool_true", false)).isTrue()
        assertThat(restored.getBoolean("bool_false", true)).isFalse()
        assertThat(restored.getStringSet("set_empty", null)).isEmpty()
        assertThat(restored.getStringSet("set_values", null))
            .containsExactly("alpha", "<beta>&gamma", "💰")
        assertThat(restored.contains("null_val")).isFalse()
        assertThat(restored.contains("unsupported_val")).isFalse()
    }

    @Test
    fun backup_succeedsEvenWhenSharedPreferencesXmlFileIsMissingOnDisk() {
        val context = ApplicationProvider.getApplicationContext<MyApplication>()
        context.prefHandler.putString("sync_test_key", "cached_value")
        context.prefHandler.putBoolean(PrefKey.AUTO_BACKUP_DIRTY, true)

        // Simulate SharedPreferencesImpl.writeToFile() having renamed the file to .bak
        val sharedPrefsDir = File(context.filesDir.parentFile!!, "shared_prefs")
        sharedPrefsDir.listFiles()?.forEach { it.delete() }
        assertThat(
            File(sharedPrefsDir, "${context.packageName}_preferences.xml").exists()
        ).isFalse()

        val backupDir = File(context.cacheDir, "backup_snapshot_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            context.contentResolver
                .acquireContentProviderClient(TransactionProvider.AUTHORITY)!!
                .use { client ->
                    val provider = client.localContentProvider as BaseTransactionProvider
                    provider.backup(context, backupDir, false).getOrThrow()
                }

            val backupPrefFile = getBackupPrefFile(backupDir)
            assertThat(backupPrefFile.exists()).isTrue()

            val restoredName = "backup_snapshot_verify"
            sharedPrefsDir.mkdirs()
            backupPrefFile.copyTo(File(sharedPrefsDir, "$restoredName.xml"), overwrite = true)
            val restored = context.getSharedPreferences(restoredName, Context.MODE_PRIVATE)
            assertThat(restored.getString("sync_test_key", null)).isEqualTo("cached_value")
            assertThat(context.prefHandler.getBoolean(PrefKey.AUTO_BACKUP_DIRTY, true)).isFalse()
        } finally {
            backupDir.deleteRecursively()
        }
    }
}
