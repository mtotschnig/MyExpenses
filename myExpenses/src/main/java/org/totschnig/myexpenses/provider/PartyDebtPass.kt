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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.PartyDebtStore
import org.totschnig.myexpenses.sync.partydebt.SnapshotConflict
import org.totschnig.myexpenses.sync.partydebt.publish

private const val THROUGH = "through"
private const val APPLY = "apply"
private const val FILE = "file"
private const val STREAMS = "streams"

@Serializable
private data class ConfirmedSnapshot(val plan: PartyDebtPlan, val saved: PartyDebtSnapshot)

/** One instance per backend pass. Incomplete account passes must not publish dependencies. */
internal class PartyDebtPass private constructor(
    private val backend: String,
    private val store: PartyDebtStore,
    private val provider: ContentProviderClient,
    private val through: Long
) {
    private val streams = Bundle()

    fun completed(uuid: String, sequence: SequenceNumber) {
        streams.putString(uuid, sequence.toString())
    }

    fun finish(expected: Int, cache: File, result: SyncResult) {
        if (streams.size() != expected || result.hasError()) return
        try {
            exchange(cache)
        } catch (_: IOException) {
            result.stats.numIoExceptions++
        } catch (_: RemoteException) {
            result.databaseError = true
        } catch (_: SQLiteException) {
            result.databaseError = true
        } catch (_: SnapshotConflict) {
            result.stats.numConflictDetectedExceptions++
        } catch (_: IllegalArgumentException) {
            result.stats.numParseExceptions++
        } catch (_: IllegalStateException) {
            result.stats.numConflictDetectedExceptions++
        }
    }

    // The sync service runs in :sync. Keep large payloads out of Binder and unlink the
    // app-private temporary file before writing so process death cannot leave a readable copy.
    @OptIn(ExperimentalSerializationApi::class)
    private fun exchange(cache: File) {
        val temp = File.createTempFile("shared-", ".tmp", cache)
        RandomAccessFile(temp, "rw").use { file ->
            check(temp.delete())
            call(file, false)
            file.seek(0)
            val plan = ParcelFileDescriptor.AutoCloseInputStream(
                ParcelFileDescriptor.dup(file.fd)
            ).use { Json.decodeFromStream<PartyDebtPlan>(it) }
            val saved = store.publish(plan.base, plan.local)
            file.setLength(0)
            file.seek(0)
            ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(file.fd)).use {
                Json.encodeToStream(ConfirmedSnapshot(plan, saved), it)
            }
            file.seek(0)
            call(file, true)
        }
    }

    private fun call(file: RandomAccessFile, apply: Boolean) {
        ParcelFileDescriptor.dup(file.fd).use { descriptor ->
            val extras = Bundle().apply {
                putParcelable(FILE, descriptor)
                putBoolean(APPLY, apply)
                putLong(THROUGH, through)
                putBundle(STREAMS, streams)
            }
            val reply = provider.call(SyncContract.METHOD_PARTY_DEBT, backend, extras)
            check(reply?.getBoolean(SyncContract.KEY_RESULT) == true)
        }
    }

    companion object {
        fun start(
            backend: String,
            store: PartyDebtStore?,
            provider: ContentProviderClient
        ): PartyDebtPass? {
            if (store == null) return null
            val reply = try {
                provider.call(SyncContract.METHOD_PARTY_DEBT, backend, null)
            } catch (_: RemoteException) {
                null
            }
            val through = reply?.getLong(THROUGH, -1) ?: -1
            return if (through < 0) null else PartyDebtPass(backend, store, provider, through)
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal fun BaseTransactionProvider.partyDebtCall(backend: String, extras: Bundle?): Bundle {
    val state = PartyDebtState(helper.writableDatabase, backend)
    if (extras == null) return Bundle().apply { putLong(THROUGH, state.watermark()) }
    val streams = requireNotNull(extras.getBundle(STREAMS))
    val source = PartyDebtProjection(
        state,
        currencyContext,
        dynamicExchangeRatesDefault,
        streams.keySet().associateWith {
            SequenceNumber.parse(requireNotNull(streams.getString(it)))
        }
    )

    @Suppress("DEPRECATION")
    val file = requireNotNull(extras.getParcelable<ParcelFileDescriptor>(FILE))
    if (extras.getBoolean(APPLY)) {
        val confirmed = ParcelFileDescriptor.AutoCloseInputStream(file).use {
            Json.decodeFromStream<ConfirmedSnapshot>(it)
        }
        source.applySnapshot(confirmed.plan, confirmed.saved)
        dirty = true
        notifyChange(TransactionProvider.PAYEES_URI, false)
        notifyChange(TransactionProvider.DEBTS_URI, false)
        notifyChange(TransactionProvider.TRANSACTIONS_URI, false)
    } else {
        ParcelFileDescriptor.AutoCloseOutputStream(file).use {
            Json.encodeToStream(source.prepare(extras.getLong(THROUGH)), it)
        }
    }
    return Bundle().apply { putBoolean(SyncContract.KEY_RESULT, true) }
}
