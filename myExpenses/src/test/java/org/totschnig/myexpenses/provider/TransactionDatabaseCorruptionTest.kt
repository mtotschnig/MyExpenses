package org.totschnig.myexpenses.provider

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransactionDatabaseCorruptionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun reportsSqliteHeaderSidecarsAndSiblingWithoutLeakingPath() {
        val dir = tempFolder.newFolder("secret-user-dir")
        val dbFile = File(dir, "data").apply {
            writeBytes("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII) + ByteArray(84))
        }
        File(dir, "data-journal").writeBytes(ByteArray(128))
        File(dir, "data-wal").writeBytes(ByteArray(256))
        File(dir, "data.enc").writeBytes(ByteArray(64))

        val message = BaseTransactionDatabase.buildCorruptionDiagnostics(
            dbPath = dbFile.absolutePath,
            encryptDatabase = false,
            currentVersion = 901,
            onboardingCompleted = true
        )

        assertThat(message).contains("name=data")
        assertThat(message).contains("exists=true")
        assertThat(message).contains("size=100")
        assertThat(message).contains("header=sqlite3")
        assertThat(message).contains("sidecars=journal:128,wal:256")
        assertThat(message).contains("sibling=data.enc:64")
        assertThat(message).contains("encrypt=false")
        assertThat(message).contains("currentVersion=901")
        assertThat(message).contains("onboarding=true")
        assertThat(message).doesNotContain("secret-user-dir")
    }

    @Test
    fun classifiesZeroFilledNonSqliteEmptyAndMissingFiles() {
        val dir = tempFolder.newFolder("db-headers")

        val zeroFile = File(dir, "zero").apply { writeBytes(ByteArray(32)) }
        val zeroMsg = BaseTransactionDatabase.buildCorruptionDiagnostics(
            zeroFile.absolutePath,
            false,
            902,
            true
        )
        assertThat(zeroMsg).contains("header=zero(16)")
        assertThat(zeroMsg).contains("sidecars=none")
        assertThat(zeroMsg).contains("sibling=zero.enc:missing")

        val zipFile = File(dir, "data").apply {
            writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04) + ByteArray(20))
        }
        val otherMsg = BaseTransactionDatabase.buildCorruptionDiagnostics(
            zipFile.absolutePath,
            false,
            902,
            true
        )
        assertThat(otherMsg).contains("header=other(hex=504b0304)")

        val emptyFile = File(dir, "empty").apply { createNewFile() }
        val emptyMsg = BaseTransactionDatabase.buildCorruptionDiagnostics(
            emptyFile.absolutePath,
            false,
            -1,
            false
        )
        assertThat(emptyMsg).contains("header=empty")

        val missingFile = File(dir, "missing.enc")
        val missingMsg = BaseTransactionDatabase.buildCorruptionDiagnostics(
            missingFile.absolutePath,
            true,
            902,
            true
        )
        assertThat(missingMsg).contains("exists=false")
        assertThat(missingMsg).contains("header=missing")
        assertThat(missingMsg).contains("sibling=missing:missing")
    }
}
