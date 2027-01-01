package org.totschnig.myexpenses.sync.partydebt

import java.io.IOException
import java.io.InterruptedIOException
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import org.totschnig.myexpenses.util.crypt.EncryptionHelper

/** A single backend-root resource. Transport and application share this conditional I/O contract. */
interface PartyDebtStore {
    class Resource(val etag: String, val bytes: ByteArray)

    class Unsupported : IOException("Conditional storage unavailable")

    /** Only a definitive not-found response is absence. */
    @Throws(IOException::class)
    fun read(): Resource?

    /** Null means create-only. False means precondition failed and the caller must read again. */
    @Throws(IOException::class)
    fun write(expectedTag: String?, bytes: ByteArray): Boolean

    companion object {
        // Allow room for the existing sync encryption envelope. The codec bounds the plaintext.
        const val MAX_STORED_BYTES = PartyDebtCodec.MAX_BYTES + 1024
    }
}

internal class EncryptedPartyDebtStore(
    private val file: PartyDebtStore,
    private val password: String,
    private val key: SecretKey,
    private val salt: ByteArray
) : PartyDebtStore {
    override fun read(): PartyDebtStore.Resource? = file.read()?.let {
        val plain = protectedBytes { EncryptionHelper.decrypt(it.bytes, password, key, salt) }
        PartyDebtStore.Resource(it.etag, plain)
    }

    override fun write(expectedTag: String?, bytes: ByteArray): Boolean =
        file.write(expectedTag, protectedBytes { EncryptionHelper.encrypt(bytes, key, salt) })

    private fun protectedBytes(block: () -> ByteArray) = try {
        block()
    } catch (_: GeneralSecurityException) {
        throw IOException("Could not process encrypted party and debt data")
    }
}

private const val MAX_WRITES = 3

/**
 * Only the returned snapshot may be acknowledged. The projection and original base stay fixed
 * across retries. A concurrent creator may choose the first document ID, never a later one.
 */
internal fun PartyDebtStore.publish(
    base: PartyDebtSnapshot?,
    local: PartyDebtSnapshot,
    initial: PartyDebtStore.Resource? = read(),
    beforeWrite: () -> Unit = {}
): PartyDebtSnapshot {
    var resource = initial
    var remote = resource?.let { PartyDebtCodec.decode(it.bytes) }
    repeat(MAX_WRITES) {
        val result = reconcile(base, local, remote)
        if (!result.needsWrite) return result.snapshot
        val bytes = PartyDebtCodec.encode(result.snapshot)
        beforeWrite()
        val accepted = try {
            write(resource?.etag, bytes)
        } catch (_: InterruptedIOException) {
            // A timeout can occur after persistence. Read back once, never blindly repeat a PUT.
            true
        }
        val saved = readRequired()
        val current = PartyDebtCodec.decode(saved.bytes)
        if (saved.etag == resource?.etag && current != remote) throw PartyDebtStore.Unsupported()
        if (accepted) return confirm(result.snapshot, current)
        // A 412 can race another update, deletion or replacement even during a first join.
        remote?.let { reconcile(it, it, current) }
        resource = saved
        remote = current
    }
    throw IOException("Concurrent shared snapshot updates")
}

private fun PartyDebtStore.readRequired() =
    read() ?: throw SnapshotConflict(ConflictReason.MISSING_DOCUMENT)

private fun confirm(expected: PartyDebtSnapshot, saved: PartyDebtSnapshot): PartyDebtSnapshot {
    if (expected != saved) throw IOException("Unconfirmed shared snapshot")
    return saved
}
