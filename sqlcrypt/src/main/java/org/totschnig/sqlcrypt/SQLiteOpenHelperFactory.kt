package org.totschnig.sqlcrypt

import android.content.Context
import androidx.annotation.Keep
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.totschnig.myexpenses.di.SqlCryptProvider
import org.totschnig.myexpenses.util.crypt.PassphraseRepository

private const val PASSPHRASE_LENGTH = 32

@Keep
class SQLiteOpenHelperFactory : SqlCryptProvider {
    private fun passPhrase(context: Context): ByteArray =
        PassphraseRepository(context, File(context.filesDir, "passphrase.bin")) {
            val random = SecureRandom.getInstanceStrong()
            val result = ByteArray(PASSPHRASE_LENGTH)

            random.nextBytes(result)

            // filter out zero byte values, as SQLCipher does not like them
            while (result.contains(0)) {
                random.nextBytes(result)
            }

            result
        }
            .getPassphrase()

    override fun provideEncryptedDatabase(context: Context): SupportOpenHelperFactory {
        System.loadLibrary("sqlcipher")
        return SupportOpenHelperFactory(passPhrase(context))
    }

    /**
     * https://commonsware.com/Room/pages/chap-sqlciphermgmt-001.html
     */
    override fun decrypt(context: Context, encrypted: SupportSQLiteDatabase, backupDb: File) {
        require(encrypted is SQLiteDatabase)
        System.loadLibrary("sqlcipher")

        if (backupDb.exists()) {
            backupDb.delete()
        }

        //language=text
        encrypted.compileStatement("ATTACH DATABASE ? AS plaintext KEY ''").use { stmt ->
            stmt.bindString(1, backupDb.absolutePath)
            stmt.execute()
        }

        try {
            encrypted.rawExecSQL("SELECT sqlcipher_export('plaintext')")
            // Set user_version directly on the attached DB before detaching
            encrypted.rawExecSQL("PRAGMA plaintext.user_version = ${encrypted.version}")
        } finally {
            encrypted.rawExecSQL("DETACH DATABASE plaintext")
        }
    }

    /**
     * https://commonsware.com/Room/pages/chap-sqlciphermgmt-001.html
     */
    override fun encrypt(context: Context, backupFile: File, currentDb: File) {
        System.loadLibrary("sqlcipher")
        if (currentDb.exists()) {
            if (!currentDb.delete()) {
                throw IOException("File $currentDb exists and cannot be deleted.")
            }
        }
        val version = SQLiteDatabase.openDatabase(
            backupFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READWRITE
        ).use {
            it.version
        }

        SQLiteDatabase.openOrCreateDatabase(
            currentDb.absolutePath,
            passPhrase(context),
            null,
            null
        ).use { db ->
            //language=text
            db.compileStatement("ATTACH DATABASE ? AS plaintext KEY ''").use {
                it.bindString(1, backupFile.absolutePath)
                it.execute()
                db.rawExecSQL("SELECT sqlcipher_export('main', 'plaintext')")
                db.rawExecSQL("DETACH DATABASE plaintext")
                db.version = version
            }
        }
    }
}
