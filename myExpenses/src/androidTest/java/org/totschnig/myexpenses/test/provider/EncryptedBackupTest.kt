package org.totschnig.myexpenses.test.provider

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.provider.BaseTransactionProvider
import org.totschnig.myexpenses.provider.TransactionProvider

@RunWith(AndroidJUnit4::class)
class EncryptedBackupTest {

    @Test
    fun testBackupDoesNotCloseConnectionPoolWhileQuerying() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefHandler = context.injector.prefHandler()

        // Test assumes database encryption is enabled (-e withEncryption true)
        Assume.assumeTrue(
            "Test requires encrypted database preference",
            prefHandler.encryptDatabase
        )

        val provider = context.contentResolver
            .acquireContentProviderClient(TransactionProvider.AUTHORITY)!!
            .localContentProvider as BaseTransactionProvider

        val running = AtomicBoolean(true)
        var caughtException: Exception? = null

        // Thread 1: Keep querying continuously via ContentResolver
        val queryThread = Thread {
            while (running.get()) {
                try {
                    context.contentResolver.query(
                        TransactionProvider.TRANSACTIONS_URI,
                        null,
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        // Simulates Copper's mapToList reading from cursor
                        while (cursor.moveToNext()) {
                            // Read columns to force SQLiteCursor.fillWindow()
                            cursor.getString(0)
                        }
                    }
                } catch (e: Exception) {
                    caughtException = e
                    break
                }
            }
        }

        queryThread.start()
        Thread.sleep(50) // Let query thread start

        // Thread 2: Trigger backup (which calls _helper?.close() when encrypted)
        val backupDir = File(context.cacheDir, "test_backup").apply { mkdirs() }
        try {
            provider.backup(context, backupDir, false).getOrThrow()
        } finally {
            running.set(false)
            queryThread.join(2000)
            assertThat(queryThread.isAlive).isFalse()
        }

        // Assert that IllegalStateException was thrown due to closed connection pool
        assertThat(caughtException).isNull()
    }
}
