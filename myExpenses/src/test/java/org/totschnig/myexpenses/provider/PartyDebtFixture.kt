package org.totschnig.myexpenses.provider

import org.junit.Before
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.MemoryStore
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.example
import org.totschnig.myexpenses.sync.partydebt.publish

internal abstract class PartyDebtFixture : BaseTestWithRepository() {
    protected val db by lazy {
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            (it.localContentProvider as TransactionProvider).openHelperForTest.writableDatabase
        }
    }
    protected val state by lazy { PartyDebtState(db, "shared") }
    protected val store = MemoryStore()
    protected val sample = example()
    protected val party = sample.parties.first()
    protected val debt = sample.debts.first().copy(
        currency = currencyContext.homeCurrencyString,
        fractionDigits = currencyContext.homeCurrencyUnit.fractionDigits
    )
    protected val account = sample.accounts.first()
    protected val payment = sample.links.first()
    protected var accountId = 0L
    protected val streams = mutableMapOf<String, SequenceNumber>()
    protected val projection by lazy { PartyDebtProjection(state, currencyContext, "1", streams) }

    @Before
    fun setup() {
        accountId = insertAccount("Shared", syncAccountName = "shared")
        db.execSQL(
            "UPDATE accounts SET uuid=? WHERE _id=?",
            arrayOf<Any>(account.accountUuid, accountId)
        )
        streams[account.accountUuid] = SequenceNumber(0, 1)
        state.journal.setEnabled(true)
    }

    protected fun scalar(sql: String) = db.query(sql).useAndMapToOne { it.getString(0) }

    protected fun addPayment(
        accountId: Long = this.accountId,
        uuid: String = payment.transactionUuid
    ) {
        db.execSQL(
            """INSERT INTO transactions(account_id,uuid,amount,date,value_date)
                VALUES (?, ?, 2500, 1767355200, 1767355200)""",
            arrayOf<Any>(accountId, uuid)
        )
    }

    protected fun incoming(sealed: Boolean = false) = sample.copy(
        accounts = listOf(account),
        debts = listOf(debt.copy(sealed = sealed)),
        links = listOf(payment)
    )

    protected fun sync(): PartyDebtSnapshot {
        val plan = projection.prepare(state.watermark())
        val saved = store.publish(plan.base, plan.local)
        projection.applySnapshot(plan, saved)
        return saved
    }

    protected fun balances() = contentResolver.query(
        TransactionProvider.DEBTS_URI,
        null,
        null,
        null,
        null
    )!!.useAndMapToList { it.getLong(KEY_AMOUNT) - it.getLong(KEY_SUM) }
}
