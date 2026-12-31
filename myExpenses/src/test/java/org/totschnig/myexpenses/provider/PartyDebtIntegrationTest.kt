package org.totschnig.myexpenses.provider

import android.content.ContentValues
import android.content.SyncResult
import android.database.sqlite.SQLiteException
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.Coverage
import org.totschnig.myexpenses.sync.partydebt.MemoryStore
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.RecordKind
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.Tombstone
import org.totschnig.myexpenses.sync.partydebt.example
import org.totschnig.myexpenses.sync.partydebt.publish

@RunWith(RobolectricTestRunner::class)
class PartyDebtIntegrationTest : BaseTestWithRepository() {
    private val db by lazy {
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            (it.localContentProvider as TransactionProvider).openHelperForTest.writableDatabase
        }
    }
    private val state by lazy { PartyDebtState(db, "shared") }
    private val store = MemoryStore()
    private val sample = example()
    private val party = sample.parties.first()
    private val debt = sample.debts.first().copy(
        currency = currencyContext.homeCurrencyString,
        fractionDigits = currencyContext.homeCurrencyUnit.fractionDigits
    )
    private val account = sample.accounts.first()
    private val payment = sample.links.first()
    private var accountId = 0L
    private val streams = mutableMapOf<String, SequenceNumber>()
    private val projection by lazy { PartyDebtProjection(state, currencyContext, "1", streams) }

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

    private fun scalar(sql: String) = db.query(sql).useAndMapToOne { it.getString(0) }

    private fun addPayment(
        accountId: Long = this.accountId,
        uuid: String = payment.transactionUuid
    ) {
        db.execSQL(
            """INSERT INTO transactions(account_id,uuid,amount,date,value_date)
                VALUES (?, ?, 2500, 1767355200, 1767355200)""",
            arrayOf<Any>(accountId, uuid)
        )
    }

    private fun incoming(sealed: Boolean = false) = sample.copy(
        accounts = listOf(account),
        debts = listOf(debt.copy(sealed = sealed)),
        links = listOf(payment)
    )

    private fun sync(): PartyDebtSnapshot {
        val plan = projection.prepare(state.watermark())
        val saved = store.publish(plan.base, plan.local)
        projection.applySnapshot(plan, saved)
        return saved
    }

    @Test
    fun selectedOpeningAndLinkOnlyEditsRoundTripWithoutEcho() {
        db.execSQL("INSERT INTO payee (name,iban) VALUES ('Owner','private')")
        db.execSQL("INSERT INTO payee (name) VALUES ('Unselected')")
        db.execSQL(
            """INSERT INTO debts(payee_id,date,label,amount,currency)
                SELECT _id,1767268800,'Equipment',10000,? FROM payee WHERE name='Owner'""",
            arrayOf(debt.currency)
        )
        state.include("party", scalar("SELECT party_uuid FROM payee WHERE name='Owner'")!!)
        state.include("debt", scalar("SELECT debt_uuid FROM debts")!!)
        val opening = sync()
        assertThat(opening.parties.single().name).isEqualTo("Owner")
        assertThat(opening.debts.single().amount).isEqualTo(10000L)
        assertThat(opening.links).isEmpty()
        addPayment()
        db.execSQL("UPDATE transactions SET debt_id=(SELECT _id FROM debts)")
        val linked = sync()
        assertThat(linked.links.single().transactionUuid).isEqualTo(payment.transactionUuid)
        assertThat(linked.accounts).containsExactly(account)
        assertThat(sync()).isEqualTo(linked)
        assertThat(store.writes).isEqualTo(2)
        db.execSQL("UPDATE transactions SET debt_id=NULL")
        assertThat(sync().links.single().debtUuid).isEqualTo(Reference.Clear)
        assertThat(scalar("SELECT iban FROM payee WHERE name='Owner'")).isEqualTo("private")
        assertThat(state.journal.pending()).isEmpty()
    }

    @Test
    fun missingAccountThenDelayedPaymentRestoresTheSealAndDoesNotDuplicate() {
        streams.clear()
        val remote = incoming(sealed = true)
        store.publish(null, remote)
        sync()
        assertThat(state.scope("waiting")).containsExactly(debt.uuid)
        assertThat(scalar("SELECT count(*) FROM debts")).isEqualTo("0")
        streams[account.accountUuid] = SequenceNumber(0, 1)
        sync()
        assertThat(state.scope("waiting")).containsExactly(debt.uuid)
        addPayment()
        assertThat(sync()).isEqualTo(remote)
        assertThat(state.scope("waiting")).isEmpty()
        assertThat(scalar("SELECT sealed FROM debts")).isEqualTo("1")
        assertThat(scalar("SELECT count(*) FROM transactions WHERE debt_id IS NOT NULL"))
            .isEqualTo("1")
        assertThrows(SQLiteException::class.java) {
            db.execSQL("UPDATE transactions SET amount=3000")
        }
        assertThat(sync()).isEqualTo(remote)
        assertThat(store.writes).isEqualTo(1)
        assertThat(state.journal.pending()).isEmpty()
    }

    @Test
    fun concurrentLocalEditSurvivesAConfirmedUpload() {
        addPayment()
        store.publish(null, incoming())
        sync()
        db.execSQL("UPDATE debts SET amount=9000")
        val plan = projection.prepare(state.watermark())
        val saved = store.publish(plan.base, plan.local)
        db.execSQL("UPDATE debts SET amount=8000")
        assertThrows(IllegalStateException::class.java) { projection.applySnapshot(plan, saved) }
        assertThat(state.base()?.revision).isEqualTo(1L)
        assertThat(scalar("SELECT amount FROM debts")).isEqualTo("8000")
        assertThat(state.journal.pending()).isNotEmpty()
    }

    @Test
    fun privatePaymentInvalidatesCoverageWithoutSharingItsKey() {
        addPayment()
        store.publish(null, incoming())
        sync()
        val hidden = insertAccount("Private")
        val privateKey = UUID.randomUUID().toString()
        addPayment(hidden, privateKey)
        db.execSQL(
            "UPDATE transactions SET debt_id=(SELECT _id FROM debts) WHERE account_id=$hidden"
        )
        val saved = sync()
        assertThat(saved.debts.single().coverage).isEqualTo(Coverage.INCOMPLETE)
        assertThat(saved.links).containsExactly(payment)
        assertThat(saved.accounts).containsExactly(account)
    }

    @Test
    fun remoteDeleteRollsBackWhenAChildWouldCascade() {
        addPayment()
        val original = incoming()
        store.publish(null, original)
        sync()
        db.execSQL(
            "INSERT INTO payee (name,parent_id) SELECT 'Private',_id FROM payee " +
                "WHERE name='Sample Club'"
        )
        val plan = projection.prepare(state.watermark())
        val removed = original.copy(
            revision = 2,
            parties = listOf(sample.parties.last()),
            debts = emptyList(),
            links = listOf(payment.copy(debtUuid = Reference.Clear)),
            tombstones = listOf(
                Tombstone(RecordKind.PARTY, 2, party.uuid),
                Tombstone(RecordKind.DEBT, 2, debt.uuid)
            )
        )
        assertThrows(IllegalStateException::class.java) { projection.applySnapshot(plan, removed) }
        assertThat(scalar("SELECT count(*) FROM payee WHERE name='Private'")).isEqualTo("1")
        assertThat(scalar("SELECT count(*) FROM transactions WHERE debt_id IS NOT NULL"))
            .isEqualTo("1")
        assertThat(state.base()).isEqualTo(original)
        assertThat(scalar("SELECT count(*) FROM _sync_state")).isEqualTo("0")
    }

    @Test
    fun localTransferRelinkRetiresOnlyTheOldAccountKeyAndKeepsTheDebt() {
        val peer = insertAccount("Peer", syncAccountName = "shared")
        val peerUuid = UUID.randomUUID().toString()
        val otherKey = UUID.randomUUID().toString()
        db.execSQL("UPDATE accounts SET uuid=? WHERE _id=$peer", arrayOf(peerUuid))
        streams[peerUuid] = SequenceNumber(0, 1)
        addPayment()
        addPayment(peer, otherKey)
        store.publish(null, incoming())
        sync()
        db.execSQL("UPDATE transactions SET debt_id=(SELECT _id FROM debts) WHERE account_id=$peer")
        sync()
        linkTransfers(db, payment.transactionUuid, otherKey, true)
        val saved = sync()
        assertThat(saved.links.map { it.accountUuid })
            .containsExactly(peerUuid, account.accountUuid)
        assertThat(saved.links.all { it.transactionUuid == payment.transactionUuid }).isTrue()
        assertThat(saved.tombstones.single().transactionUuid).isEqualTo(otherKey)
    }

    @Test
    fun legacyImportBeforeTheSharedFileResolvesTheSamePartyAndRestoresSeals() {
        addPayment()
        TransactionProvider.pauseChangeTrigger(db)
        db.withManagedDebts(accountId) {
            db.execSQL("INSERT INTO payee (name) VALUES ('Sample Member')")
            db.execSQL(
                "UPDATE transactions SET payee_id=(SELECT _id FROM payee WHERE name='Sample Member')"
            )
        }
        TransactionProvider.resumeChangeTrigger(db)
        store.publish(null, incoming(sealed = true))
        sync()
        assertThat(scalar("SELECT count(*) FROM payee WHERE name='Sample Member'")).isEqualTo("1")
        assertThat(scalar("SELECT party_uuid FROM payee WHERE name='Sample Member'"))
            .isEqualTo(sample.parties.last().uuid)
        TransactionProvider.pauseChangeTrigger(db)
        db.withManagedDebts(accountId) {
            db.execSQL("UPDATE transactions SET amount=4000")
        }
        TransactionProvider.resumeChangeTrigger(db)
        assertThat(scalar("SELECT sealed FROM debts")).isEqualTo("1")
        assertThat(state.journal.pending()).isEmpty()
    }

    @Test
    fun accountPauseDoesNotSuppressLocalEditsOrEndAnOuterRemoteApply() {
        addPayment()
        store.publish(null, incoming())
        sync()
        val outer = TransactionProvider.pauseChangeTrigger(db)
        val inner = TransactionProvider.pauseChangeTrigger(db, true)
        db.execSQL("UPDATE transactions SET amount=3000")
        TransactionProvider.resumeChangeTrigger(db, inner)
        db.execSQL("UPDATE transactions SET amount=3500")
        TransactionProvider.resumeChangeTrigger(db, outer)
        assertThat(state.journal.pending()).isEmpty()
        val local = TransactionProvider.pauseChangeTrigger(db, true)
        db.execSQL("UPDATE transactions SET amount=4000")
        TransactionProvider.resumeChangeTrigger(db, local)
        assertThat(state.journal.pending().map { it.kind }).contains("link")
    }

    @Test
    fun incompleteCoverageHidesAStaleBalanceUntilTheOtherClientRestoresIt() {
        fun visible() = contentResolver.query(
            TransactionProvider.DEBTS_URI,
            null,
            null,
            null,
            null
        )!!.use { it.count }

        addPayment()
        val original = incoming()
        store.publish(null, original)
        sync()
        assertThat(visible()).isEqualTo(1)
        val incomplete = original.copy(debts = listOf(debt.copy(coverage = Coverage.INCOMPLETE)))
        val saved = store.publish(original, incomplete)
        sync()
        assertThat(visible()).isEqualTo(0)
        store.publish(saved, saved.copy(debts = listOf(debt)))
        sync()
        assertThat(visible()).isEqualTo(1)
        assertThat(store.writes).isEqualTo(3)
    }

    @Test
    fun splitChildRemainsLinkedThroughUnsplitArchiveAndUnarchive() {
        val parent = UUID.randomUUID().toString()
        addPayment(uuid = parent)
        addPayment()
        val parentId = scalar("SELECT _id FROM transactions WHERE uuid='$parent'")!!.toLong()
        db.execSQL("UPDATE transactions SET cat_id=0 WHERE _id=$parentId")
        db.execSQL("UPDATE transactions SET parent_id=$parentId WHERE _id!=$parentId")
        store.publish(null, incoming())
        sync()
        val values = ContentValues().apply { put(KEY_ROWID, parentId) }
        val client = contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!
        client.use {
            (it.localContentProvider as TransactionProvider).run { db.unsplit(values, true) }
        }
        assertThat(sync().links.single().transactionUuid).isEqualTo(payment.transactionUuid)
        val archive = UUID.randomUUID().toString()
        addPayment(uuid = archive)
        val archiveId = scalar("SELECT _id FROM transactions WHERE uuid='$archive'")!!.toLong()
        db.execSQL("UPDATE transactions SET status=4 WHERE _id=$archiveId")
        db.execSQL(
            "UPDATE transactions SET status=5, parent_id=$archiveId WHERE _id!=$archiveId"
        )
        assertThat(sync().links.single().transactionUuid).isEqualTo(payment.transactionUuid)
        db.unarchive(ContentValues().apply { put(KEY_UUID, archive) }, true)
        assertThat(sync().links.single().transactionUuid).isEqualTo(payment.transactionUuid)
        assertThat(scalar("SELECT count(*) FROM transactions WHERE debt_id IS NOT NULL"))
            .isEqualTo("1")
    }

    @Test
    fun deleteClearsTheDebtButPreservesThePaymentAndItsIndependentParty() {
        addPayment()
        val original = incoming(sealed = true)
        store.publish(null, original)
        sync()
        val removed = original.copy(
            debts = emptyList(),
            links = listOf(payment.copy(debtUuid = Reference.Clear)),
            tombstones = listOf(Tombstone(RecordKind.DEBT, 1, debt.uuid))
        )
        store.publish(original, removed)
        sync()
        assertThat(scalar("SELECT count(*) FROM debts")).isEqualTo("0")
        assertThat(scalar("SELECT amount FROM transactions WHERE debt_id IS NULL"))
            .isEqualTo("2500")
        assertThat(scalar("SELECT party_uuid FROM payee JOIN transactions ON payee._id=payee_id"))
            .isEqualTo(sample.parties.last().uuid)
        assertThat(state.journal.pending()).isEmpty()
    }

    @Test
    fun upgradeFrom197KeepsIdentitiesAndThePendingJournal() {
        db.execSQL("INSERT INTO payee (name) VALUES ('Before upgrade')")
        val uuid = scalar("SELECT party_uuid FROM payee WHERE name='Before upgrade'")
        val pending = state.journal.pending()
        db.execSQL("DROP TRIGGER keep_edited_legacy_party")
        db.execSQL("DROP TABLE party_debt_scope")
        TransactionDatabase(application, prefHandler).onUpgrade(db, 197, 198)
        assertThat(state.scope("waiting")).isEmpty()
        assertThat(state.journal.pending()).isEqualTo(pending)
        assertThat(scalar("SELECT party_uuid FROM payee WHERE name='Before upgrade'"))
            .isEqualTo(uuid)
        db.execSQL("UPDATE payee SET name='After upgrade' WHERE name='Before upgrade'")
        assertThat(state.journal.pending().last().uuid).isEqualTo(uuid)
        assertThat(state.journal.pending()).hasSize(pending.size + 1)
    }

    @Test
    fun nativeBalancesStaySignedWhenAPaymentMovesBetweenAccounts() {
        val second = sample.links[1]
        addPayment()
        addPayment(uuid = second.transactionUuid)
        db.execSQL(
            "UPDATE transactions SET amount=-2500 WHERE uuid=?",
            arrayOf(second.transactionUuid)
        )
        val negative = sample.debts[1].copy(
            currency = debt.currency,
            fractionDigits = debt.fractionDigits
        )
        val original = incoming().copy(
            debts = listOf(debt, negative),
            links = listOf(payment, second)
        )
        store.publish(null, original)
        sync()
        assertThat(balances()).containsExactly(7500L, -7500L)
        val other = insertAccount("Other", syncAccountName = "shared")
        val uuid = UUID.randomUUID().toString()
        db.execSQL("UPDATE accounts SET uuid=? WHERE _id=$other", arrayOf(uuid))
        streams[uuid] = SequenceNumber(0, 2)
        db.execSQL(
            "UPDATE transactions SET account_id=$other WHERE uuid=?",
            arrayOf(payment.transactionUuid)
        )
        val moved = sync()
        assertThat(moved.links).containsExactly(payment.copy(accountUuid = uuid), second)
        assertThat(moved.tombstones.single().accountUuid).isEqualTo(account.accountUuid)
        assertThat(balances()).containsExactly(7500L, -7500L)
        assertThat(sync()).isEqualTo(moved)
    }

    private fun balances() = contentResolver.query(
        TransactionProvider.DEBTS_URI,
        null,
        null,
        null,
        null
    )!!.useAndMapToList { it.getLong(KEY_AMOUNT) - it.getLong(KEY_SUM) }

    @Test
    fun disabledUnsupportedAndPartialAccountRunsNeverWrite() {
        val provider = contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!
        provider.use { client ->
            assertThat(PartyDebtPass.start("other", store, client)).isNull()
            assertThat(PartyDebtPass.start("shared", null, client)).isNull()
            val pass = requireNotNull(PartyDebtPass.start("shared", store, client))
            pass.completed(account.accountUuid, SequenceNumber(0, 1))
            pass.finish(2, application.cacheDir, SyncResult())
            assertThat(store.writes).isEqualTo(0)
        }
    }
}
