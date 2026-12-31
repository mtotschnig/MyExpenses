package org.totschnig.myexpenses.sync

import android.accounts.AccountManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.sync.partydebt.MemoryStore
import org.totschnig.myexpenses.sync.partydebt.example
import org.totschnig.myexpenses.sync.partydebt.publish
import org.totschnig.myexpenses.util.crypt.EncryptionHelper

/**
 * Exercises the real [AbstractSyncBackendProvider] encryption setup against an in-memory backend.
 */
@RunWith(AndroidJUnit4::class)
class SyncEncryptionSaltTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val password = "correct horse battery staple"

    /** Backend files, keyed by path; contents are the raw bytes as stored remotely. */
    private class InMemoryProvider(
        context: Context,
        val files: MutableMap<String, ByteArray>
    ) : AbstractSyncBackendProvider<String>(context) {

        override val accountRes = "account"
        override val sharedPreferencesName = "in_memory_test"
        override val isEmpty: Boolean get() = files.isEmpty()
        override val remoteAccountList: List<Result<AccountMetaData>> = emptyList()

        override fun conditionalRootFile(name: String, mimeType: String) = MemoryStore(files, name)

        private fun path(inAccountDir: Boolean, folder: String?, name: String) =
            listOfNotNull(if (inAccountDir) accountRes else null, folder, name).joinToString("/")

        override fun saveFileContents(
            toAccountDir: Boolean,
            folder: String?,
            fileName: String,
            fileContents: String,
            mimeType: String,
            maybeEncrypt: Boolean
        ) {
            files[path(toAccountDir, folder, fileName)] =
                maybeEncrypt(
                    ByteArrayInputStream(fileContents.toByteArray()),
                    maybeEncrypt
                ).readBytes()
        }

        override fun readFileContents(
            fromAccountDir: Boolean,
            fileName: String,
            maybeDecrypt: Boolean
        ) =
            files[path(fromAccountDir, null, fileName)]?.let {
                maybeDecrypt(ByteArrayInputStream(it), maybeDecrypt).readBytes().decodeToString()
            }

        fun write(name: String, contents: String) = saveFileContents(
            true,
            null,
            name,
            contents,
            "",
            true
        )

        fun read(name: String) = readFileContents(true, name, true)

        override fun getResInAccountDir(resourceName: String) =
            path(true, null, resourceName).takeIf { files.containsKey(it) }

        override fun saveUriToCollection(
            fileName: String,
            uri: Uri,
            collection: String,
            maybeEncrypt: Boolean
        ) =
            throw UnsupportedOperationException()

        override fun writeAccount(account: Account, update: Boolean) = Unit

        override fun readAccountMetaData(): Result<AccountMetaData> = Result.failure(IOException())

        override fun resetAccountData(uuid: String) = Unit

        override fun getCollection(collectionName: String, require: Boolean): String? = null

        override fun childrenForCollection(folder: String?): Collection<String> = emptyList()

        override fun nameForResource(resource: String) = resource.substringAfterLast('/')

        override fun isCollection(resource: String) = false

        override fun getInputStream(resource: String): InputStream =
            ByteArrayInputStream(files[resource] ?: throw IOException(resource))
    }

    private fun setUp(
        files: MutableMap<String, ByteArray>,
        password: String?,
        create: Boolean = false
    ) =
        InMemoryProvider(context, files).also {
            runBlocking {
                it.setUp(
                    AccountManager.get(context),
                    android.accounts.Account("test", "test"),
                    password,
                    create
                )
            }
        }

    /** Creates a file in the legacy ME_ENC_01 format, as written by versions before the fix. */
    private fun legacyV1(plain: ByteArray): ByteArray {
        val iv = EncryptionHelper.generateRandom(EncryptionHelper.ENCRYPTION_IV_LENGTH)
        val cipher = Cipher.getInstance(EncryptionHelper.ALGORITHM_SYMMETRIC)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            EncryptionHelper.generateSymmetricKeyFromPasswordV1(password),
            GCMParameterSpec(EncryptionHelper.GCM_TAG_LENGTH, iv)
        )
        return EncryptionHelper.MAGIC_NUMBER_V1.toByteArray() + iv + cipher.doFinal(plain)
    }

    private fun legacyV1Token() =
        Base64.getEncoder().encodeToString(
            legacyV1(EncryptionHelper.generateRandom(10))
        ).toByteArray()

    private fun tokenSalt(files: Map<String, ByteArray>) =
        EncryptionHelper.extractSaltV2(Base64.getMimeDecoder().decode(files.getValue(TOKEN)))

    @Test
    fun sharedSnapshotUsesTheBackendEnvelopeAcrossSessions() {
        val files = mutableMapOf<String, ByteArray>()
        val first = setUp(files, password, create = true)
        val snapshot = example()
        requireNotNull(first.partyDebtStore).publish(null, snapshot)
        val name = "parties-debts-v1.enc"
        val contents = files.getValue(name)
        assertThat(EncryptionHelper.extractSaltV2(contents)).isEqualTo(tokenSalt(files))
        assertThat(contents.decodeToString()).doesNotContain("Equipment")
        val second = requireNotNull(setUp(files, password).partyDebtStore)
        assertThat(second.publish(snapshot, snapshot)).isEqualTo(snapshot)
        files[name] = "invalid".encodeToByteArray()
        assertThrows(IOException::class.java) { second.publish(snapshot, snapshot) }
    }

    @Test
    fun readableSharedSnapshotUsesOnlyTheRootJsonFile() {
        val files = mutableMapOf<String, ByteArray>()
        val provider = setUp(files, null)
        assertThat(files).isEmpty()
        val snapshot = example()
        requireNotNull(provider.partyDebtStore).publish(null, snapshot)
        assertThat(files.keys).containsExactly("parties-debts-v1.json")
        assertThat(files.values.single().decodeToString()).contains("Equipment")
    }

    @Test
    fun newEncryptedBackend_writesV2Token_andFilesUseItsSalt() {
        val files = mutableMapOf<String, ByteArray>()
        val provider = setUp(files, password, create = true)

        val salt = tokenSalt(files)
        assertThat(salt).isNotNull()
        provider.write("data.enc", "hello")
        assertThat(
            EncryptionHelper.extractSaltV2(files.getValue("account/data.enc"))
        ).isEqualTo(salt)
    }

    @Test
    fun saltIsStableAcrossSessions() {
        val files = mutableMapOf<String, ByteArray>()
        setUp(files, password, create = true)
        val token = files.getValue(TOKEN)

        val second = setUp(files, password)
        second.write("data.enc", "from second session")
        val third = setUp(files, password)
        third.write("other.enc", "from third session")

        assertThat(files.getValue(TOKEN)).isEqualTo(token)
        val salt = tokenSalt(files)
        assertThat(
            EncryptionHelper.extractSaltV2(files.getValue("account/data.enc"))
        ).isEqualTo(salt)
        assertThat(
            EncryptionHelper.extractSaltV2(files.getValue("account/other.enc"))
        ).isEqualTo(salt)
        assertThat(setUp(files, password).read("data.enc")).isEqualTo("from second session")
    }

    @Test
    fun legacyV1Token_isMigratedToV2_andLegacyDataStaysReadable() {
        val files = mutableMapOf(
            TOKEN to legacyV1Token(),
            "account/old.enc" to legacyV1("old data".toByteArray())
        )

        val provider = setUp(files, password)

        val salt = tokenSalt(files)
        assertThat(salt).isNotNull()
        assertThat(provider.read("old.enc")).isEqualTo("old data")
        provider.write("new.enc", "new data")
        assertThat(
            EncryptionHelper.extractSaltV2(files.getValue("account/new.enc"))
        ).isEqualTo(salt)

        val migratedToken = files.getValue(TOKEN)
        val next = setUp(files, password)
        assertThat(files.getValue(TOKEN)).isEqualTo(migratedToken)
        assertThat(next.read("new.enc")).isEqualTo("new data")
        assertThat(next.read("old.enc")).isEqualTo("old data")
    }

    @Test
    fun wrongPassword_onLegacyToken_isRejected_andTokenLeftUntouched() {
        val token = legacyV1Token()
        val files = mutableMapOf(TOKEN to token)

        assertThrows(SyncBackendProvider.EncryptionException::class.java) {
            setUp(files, "wrong password")
        }
        assertThat(files.getValue(TOKEN)).isEqualTo(token)
    }

    @Test
    fun wrongPassword_afterMigration_isRejected() {
        val files = mutableMapOf(TOKEN to legacyV1Token())
        setUp(files, password)

        assertThrows(SyncBackendProvider.EncryptionException::class.java) {
            setUp(files, "wrong password")
        }
    }

    companion object {
        private const val TOKEN = AbstractSyncBackendProvider.ENCRYPTION_TOKEN_FILE_NAME
    }
}
