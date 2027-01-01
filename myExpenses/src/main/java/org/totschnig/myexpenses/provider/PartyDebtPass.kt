package org.totschnig.myexpenses.provider

import android.content.ContentProviderClient
import android.content.SyncResult
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.ConflictReason
import org.totschnig.myexpenses.sync.partydebt.PartyDebtCodec
import org.totschnig.myexpenses.sync.partydebt.PartyDebtStore
import org.totschnig.myexpenses.sync.partydebt.SnapshotConflict
import org.totschnig.myexpenses.sync.partydebt.UnsupportedSnapshotVersion
import org.totschnig.myexpenses.sync.partydebt.publish

/** One instance per backend pass. Incomplete account passes must not publish dependencies. */
internal class PartyDebtPass private constructor(
    private val backend: String,
    private val store: PartyDebtStore,
    private val provider: ContentProviderClient,
    private var through: Long,
    private val grant: String
) {
    private val streams = Bundle()

    fun completed(uuid: String, sequence: SequenceNumber) {
        streams.putString(uuid, sequence.toString())
    }

    fun finish(expected: Int, cache: File, result: SyncResult) {
        var conflict: String? = null
        val status = try {
            when {
                streams.size() != expected || result.hasError() -> SharingStatus.FAILED
                expected == 0 -> SharingStatus.INCOMPLETE
                exchange(cache) -> SharingStatus.COMPLETE
                else -> SharingStatus.INCOMPLETE
            }
        } catch (_: PartyDebtStore.Unsupported) {
            SharingStatus.UNSUPPORTED
        } catch (_: UnsupportedSnapshotVersion) {
            SharingStatus.UNSUPPORTED
        } catch (_: IOException) {
            result.stats.numIoExceptions++
            SharingStatus.FAILED
        } catch (_: RemoteException) {
            result.databaseError = true
            SharingStatus.FAILED
        } catch (_: SQLiteException) {
            result.databaseError = true
            SharingStatus.FAILED
        } catch (e: SnapshotConflict) {
            result.stats.numConflictDetectedExceptions++
            conflict = e.key?.uuid
            e.status()
        } catch (_: IllegalArgumentException) {
            result.stats.numParseExceptions++
            SharingStatus.CONFLICT
        } catch (_: IllegalStateException) {
            result.stats.numConflictDetectedExceptions++
            SharingStatus.CONFLICT
        }
        report(provider, backend, grant, status, conflict)
    }

    // Unlink before writing so process death cannot leave a readable copy on disk.
    @OptIn(ExperimentalSerializationApi::class)
    private fun exchange(cache: File): Boolean {
        val temp = File.createTempFile("shared-", ".tmp", cache)
        RandomAccessFile(temp, "rw").use { file ->
            check(temp.delete())
            val resource = store.read()
            var plan = prepare(file)
            if (plan.base == null && resource != null) {
                val remote = PartyDebtCodec.decode(resource.bytes)
                file.setLength(0)
                file.write(resource.bytes)
                file.seek(0)
                val reply = call(file, apply = false, review = true)
                when (reply.getString(STATUS)) {
                    SharingStatus.IDENTITY.name -> throw SnapshotConflict(
                        ConflictReason.AMBIGUOUS_IDENTITY
                    )

                    SharingStatus.PENDING.name -> {
                        through = reply.getLong(THROUGH)
                        plan = prepare(file)
                        check(plan.base?.documentUuid == remote.documentUuid)
                    }
                }
            }
            val saved = store.publish(plan.base, plan.local, resource) {
                check(watermark(provider, backend, grant) == through)
            }
            file.setLength(0)
            file.seek(0)
            ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(file.fd)).use {
                Json.encodeToStream(ConfirmedSnapshot(plan, saved), it)
            }
            file.seek(0)
            return call(file, true).getBoolean(COMPLETE)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun prepare(file: RandomAccessFile): PartyDebtPlan {
        file.setLength(0)
        call(file, false)
        file.seek(0)
        return ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(file.fd)).use {
            Json.decodeFromStream<PartyDebtPlan>(it)
        }
    }

    private fun call(file: RandomAccessFile, apply: Boolean, review: Boolean = false): Bundle {
        ParcelFileDescriptor.dup(file.fd).use { descriptor ->
            val extras = Bundle().apply {
                putParcelable(FILE, descriptor)
                putString(GRANT, grant)
                putBoolean(APPLY, apply)
                putBoolean(REVIEW, review)
                putLong(THROUGH, through)
                putBundle(STREAMS, streams)
            }
            val reply = provider.call(SyncContract.METHOD_PARTY_DEBT, backend, extras)
            check(reply != null && reply.getBoolean(SyncContract.KEY_RESULT))
            return reply
        }
    }

    companion object {
        fun start(
            backend: String,
            store: PartyDebtStore?,
            provider: ContentProviderClient,
            grant: String?,
            requestedAccount: String? = null
        ): PartyDebtPass? {
            if (grant == null || requestedAccount != null) return null
            val through = watermark(provider, backend, grant)
            return when {
                through < 0 -> null

                store == null -> {
                    report(provider, backend, grant, SharingStatus.UNSUPPORTED)
                    null
                }

                else -> PartyDebtPass(backend, store, provider, through, grant)
            }
        }

        fun failed(provider: ContentProviderClient, backend: String, grant: String?) {
            if (grant != null) report(provider, backend, grant, SharingStatus.FAILED)
        }

        fun streamReset(
            provider: ContentProviderClient,
            backend: String,
            grant: String?,
            account: String
        ) {
            if (grant == null) return
            val extras = Bundle().apply {
                putString(GRANT, grant)
                putString(RESET_STREAM, account)
            }
            provider.call(SyncContract.METHOD_PARTY_DEBT, backend, extras)
        }
    }
}

internal fun SnapshotConflict.status() = when (reason) {
    ConflictReason.MISSING_DOCUMENT, ConflictReason.REPLACED_DOCUMENT,
    ConflictReason.STALE_REVISION, ConflictReason.LOST_HISTORY -> SharingStatus.HISTORY

    ConflictReason.AMBIGUOUS_IDENTITY -> SharingStatus.IDENTITY

    else -> SharingStatus.CONFLICT
}

private fun watermark(provider: ContentProviderClient, backend: String, grant: String) =
    try {
        val extras = Bundle().apply { putString(GRANT, grant) }
        provider.call(SyncContract.METHOD_PARTY_DEBT, backend, extras)?.getLong(THROUGH, -1) ?: -1L
    } catch (_: RemoteException) {
        -1L
    }

private fun report(
    provider: ContentProviderClient,
    backend: String,
    grant: String,
    status: SharingStatus,
    conflict: String? = null
) {
    val extras = Bundle().apply {
        putString(GRANT, grant)
        putString(STATUS, status.name)
        putString(CONFLICT, conflict)
    }
    try {
        provider.call(SyncContract.METHOD_PARTY_DEBT, backend, extras)
    } catch (_: RemoteException) {
        // A later pass refreshes the status if the provider process went away.
    }
}
