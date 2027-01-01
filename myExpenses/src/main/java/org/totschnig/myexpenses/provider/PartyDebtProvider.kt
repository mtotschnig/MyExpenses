package org.totschnig.myexpenses.provider

import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.sqlite.db.transaction
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot

internal const val THROUGH = "through"
internal const val REVIEW = "review"
internal const val RESET_STREAM = "reset_stream"
internal const val APPLY = "apply"
internal const val FILE = "file"
internal const val STREAMS = "streams"
internal const val GRANT = "grant"
internal const val STATUS = "status"
internal const val CONFLICT = "conflict"
internal const val COMPLETE = "complete"

@Serializable
internal data class ConfirmedSnapshot(val plan: PartyDebtPlan, val saved: PartyDebtSnapshot)

internal fun BaseTransactionProvider.partyDebtCall(backend: String, extras: Bundle?): Bundle {
    val state = PartyDebtState(helper.writableDatabase, backend)
    val grant = extras?.getString(GRANT) ?: return Bundle.EMPTY
    val status = extras.getString(STATUS)
    return when {
        !state.authorized(grant) -> Bundle.EMPTY

        extras.containsKey(RESET_STREAM) -> {
            state.include("reset", requireNotNull(extras.getString(RESET_STREAM)))
            Bundle.EMPTY
        }

        status != null -> {
            state.report(grant, SharingStatus.valueOf(status), extras.getString(CONFLICT))
            Bundle.EMPTY
        }

        extras.containsKey(FILE) -> exchangeSnapshot(state, grant, extras)

        else -> Bundle().apply { putLong(THROUGH, state.watermark()) }
    }
}

@OptIn(ExperimentalSerializationApi::class)
private fun BaseTransactionProvider.exchangeSnapshot(
    state: PartyDebtState,
    grant: String,
    extras: Bundle
): Bundle {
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
    if (extras.getBoolean(REVIEW)) return reviewJoin(source, file, grant, extras)
    var complete = false
    if (extras.getBoolean(APPLY)) {
        val confirmed = ParcelFileDescriptor.AutoCloseInputStream(file).use {
            Json.decodeFromStream<ConfirmedSnapshot>(it)
        }
        var changed = false
        complete = state.db.transaction {
            check(state.authorized(grant))
            source.applySnapshot(confirmed.plan, confirmed.saved) { changed = true }
        }
        if (changed) notifySharedChanges()
    } else {
        ParcelFileDescriptor.AutoCloseOutputStream(file).use {
            Json.encodeToStream(source.prepare(extras.getLong(THROUGH)), it)
        }
    }
    return Bundle().apply {
        putBoolean(SyncContract.KEY_RESULT, true)
        putBoolean(COMPLETE, complete)
    }
}

@OptIn(ExperimentalSerializationApi::class)
private fun BaseTransactionProvider.reviewJoin(
    source: PartyDebtProjection,
    file: ParcelFileDescriptor,
    grant: String,
    extras: Bundle
): Bundle {
    val remote = ParcelFileDescriptor.AutoCloseInputStream(file).use {
        Json.decodeFromStream<PartyDebtSnapshot>(it)
    }
    val state = source.state
    val reply = state.db.transaction {
        check(state.authorized(grant) && state.watermark() == extras.getLong(THROUGH))
        val status = source.reviewJoin(remote)
        Bundle().apply {
            putBoolean(SyncContract.KEY_RESULT, true)
            putLong(THROUGH, state.watermark())
            putString(STATUS, status?.name)
        }
    }
    if (reply.getString(STATUS) == SharingStatus.PENDING.name) notifySharedChanges()
    return reply
}

private fun BaseTransactionProvider.notifySharedChanges() {
    dirty = true
    notifyChange(TransactionProvider.PAYEES_URI, false)
    notifyChange(TransactionProvider.DEBTS_URI, false)
    notifyChange(TransactionProvider.TRANSACTIONS_URI, false)
}
