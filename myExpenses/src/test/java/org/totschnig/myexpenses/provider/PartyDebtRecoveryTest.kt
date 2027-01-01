package org.totschnig.myexpenses.provider

import android.content.ContentUris
import android.content.ContentValues
import android.content.SyncResult
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.Coverage
import org.totschnig.myexpenses.sync.partydebt.RecordKind
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.SnapshotConflict
import org.totschnig.myexpenses.sync.partydebt.Tombstone
import org.totschnig.myexpenses.sync.partydebt.publish

@RunWith(RobolectricTestRunner::class)
internal class PartyDebtRecoveryTest : PartyDebtFixture() {
    @Test
    fun removingOneOfTwoAccountsKeepsItsRemotePaymentAndStagesTheDebt() {
        insertAccount("Remaining", syncAccountName = "shared")
        addPayment()
        val original = incoming()
        store.publish(null, original)
        sync()
        db.execSQL("DELETE FROM accounts WHERE _id=?", arrayOf(accountId))
        streams.clear()
        assertThat(state.watermark()).isAtLeast(0)
        assertThat(sync()).isEqualTo(original.canonical())
        assertThat(state.scope("waiting")).contains(debt.uuid)
        assertThat(store.writes).isEqualTo(1)
    }

    @Test
    fun resumeWithNewApprovalRechecksEditsAndKeepsTheOriginalDocument() {
        state.enableSharing("grant", emptySet())
        addPayment()
        val original = incoming()
        store.publish(null, original)
        sync()
        state.disableSharing()
        db.execSQL("UPDATE debts SET amount=7000")
        db.execSQL("UPDATE transactions SET debt_id=NULL")
        assertThat(state.watermark()).isEqualTo(-1L)
        assertThat(state.journal.pending()).isEmpty()
        state.enableSharing("renewed", emptySet(), "grant")
        assertThat(state.authorized("grant")).isFalse()
        val saved = sync()
        assertThat(saved.documentUuid).isEqualTo(original.documentUuid)
        assertThat(saved.debts.single().amount).isEqualTo(7000)
        assertThat(saved.links.single().debtUuid).isEqualTo(Reference.Clear)
        assertThat(sync()).isEqualTo(saved)
    }

    @Test
    fun paymentDeletedByAnOlderClientRetiresItsLink() {
        addPayment()
        store.publish(null, incoming())
        sync()
        deleteIncoming(payment.transactionUuid)
        assertThat(state.journal.pending()).isEmpty()
        assertLinkRetired()
    }

    @Test
    fun splitDeletedByAnOlderClientRetiresTheLinkOfItsPart() {
        val parent = UUID.randomUUID().toString()
        addSplit(parent, payment.transactionUuid)
        store.publish(null, incoming())
        sync()
        deleteIncoming(parent)
        assertLinkRetired()
    }

    @Test
    fun splitUndoneByAnOlderClientRetiresTheLinkOfItsParent() {
        addSplit(payment.transactionUuid, UUID.randomUUID().toString())
        store.publish(null, incoming())
        sync()
        val change = ContentValues().apply {
            put(KEY_UUID, payment.transactionUuid)
            put(KEY_ACCOUNTID, accountId)
        }
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            val provider = it.localContentProvider as TransactionProvider
            importChange { provider.run { db.unsplit(change, false) } }
        }
        assertLinkRetired()
    }

    @Test
    fun paymentDeletedWhileSharingWasOffRetiresItsLinkAfterResuming() {
        state.enableSharing("grant", emptySet())
        addPayment()
        store.publish(null, incoming())
        sync()
        state.disableSharing()
        contentResolver.delete(transactionUri(payment.transactionUuid), null, null)
        state.enableSharing("renewed", emptySet(), "grant")
        assertLinkRetired()
    }

    @Test
    fun splitPartRemovedWhileSharingWasOffRetiresItsLinkAfterResuming() {
        state.enableSharing("grant", emptySet())
        val parent = UUID.randomUUID().toString()
        addSplit(parent, payment.transactionUuid)
        store.publish(null, incoming())
        sync()
        state.disableSharing()
        contentResolver.delete(
            TransactionProvider.TRANSACTIONS_URI,
            "$KEY_PARENTID = ?",
            arrayOf(ContentUris.parseId(transactionUri(parent)).toString())
        )
        state.enableSharing("renewed", emptySet(), "grant")
        assertLinkRetired()
    }

    private fun addSplit(parent: String, part: String) {
        addPayment(uuid = parent)
        addPayment(uuid = part)
        db.execSQL(
            """UPDATE transactions SET parent_id=(SELECT _id FROM transactions WHERE uuid=?)
                WHERE uuid=?""",
            arrayOf(parent, part)
        )
    }

    private fun transactionUri(uuid: String) = ContentUris.withAppendedId(
        TransactionProvider.TRANSACTIONS_URI,
        scalar("SELECT _id FROM transactions WHERE uuid='$uuid'")!!.toLong()
    )

    private fun deleteIncoming(uuid: String) {
        val uri = transactionUri(uuid).fromSyncAdapter()
        importChange { contentResolver.delete(uri, null, null) }
    }

    private fun importChange(change: () -> Unit) {
        TransactionProvider.pauseChangeTrigger(db)
        db.withManagedDebts(accountId, change)
        TransactionProvider.resumeChangeTrigger(db)
        streams[account.accountUuid] = SequenceNumber(0, 2)
    }

    private fun assertLinkRetired() {
        val saved = sync()
        assertThat(saved.links).isEmpty()
        assertThat(saved.tombstones.single().transactionUuid).isEqualTo(payment.transactionUuid)
        assertThat(saved.accounts.single().sequence)
            .isEqualTo(streams.getValue(account.accountUuid).toString())
        assertThat(state.scope("waiting")).isEmpty()
        assertThat(balances()).containsExactly(debt.amount)
        assertThat(sync()).isEqualTo(saved)
        assertThat(store.writes).isEqualTo(2)
    }

    @Test
    fun conflictCanBeReviewedAndRetriedWithoutLosingTheOriginalBase() {
        state.enableSharing("grant", emptySet())
        addPayment()
        val original = store.publish(null, incoming())
        sync()
        db.execSQL("UPDATE debts SET amount=7000")
        val remote = store.publish(
            original,
            original.copy(debts = listOf(debt.copy(amount = 8000)))
        )
        val conflict = assertThrows(SnapshotConflict::class.java) { sync() }
        state.report("grant", conflict.status(), conflict.key?.uuid)
        val options = state.settings("grant")
        assertThat(options.status).isEqualTo(SharingStatus.CONFLICT)
        assertThat(options.conflict).isEqualTo(debt.uuid)
        assertThat(state.base()).isEqualTo(original)
        assertThat(scalar("SELECT amount FROM debts")).isEqualTo("7000")
        db.execSQL("UPDATE debts SET amount=8000")
        state.enableSharing("retry", options.acknowledged, "grant")
        assertThat(sync()).isEqualTo(remote)
        assertThat(state.settings("retry").conflict).isNull()
        assertThat(state.journal.pending()).isEmpty()
    }

    @Test
    fun localPrivatePayeeSurvivesSharingAndAnUnlinkedPayment() {
        addPayment()
        store.publish(null, incoming())
        sync()
        db.execSQL("INSERT INTO payee (name) VALUES ('Private')")
        val assign = "UPDATE transactions SET payee_id=(SELECT _id FROM payee WHERE name='Private')"
        val current = "SELECT name FROM transactions JOIN payee ON payee_id=payee._id"
        db.execSQL(assign)
        assertThat(sync().links.single().partyUuid).isEqualTo(Reference.Clear)
        assertThat(scalar(current)).isEqualTo("Private")
        db.execSQL("UPDATE transactions SET debt_id=NULL")
        sync()
        assertThat(scalar(current)).isEqualTo("Private")
    }

    @Test
    fun changingPayeeAfterUnlinkDoesNotRestoreThePreviousParty() {
        addPayment()
        store.publish(null, incoming())
        sync()
        db.execSQL("UPDATE transactions SET debt_id=NULL")
        sync()
        db.execSQL("INSERT INTO payee (name) VALUES ('Private')")
        db.execSQL("UPDATE transactions SET payee_id=(SELECT _id FROM payee WHERE name='Private')")
        sync()
        assertThat(scalar("SELECT name FROM transactions JOIN payee ON payee_id=payee._id"))
            .isEqualTo("Private")
    }

    @Test
    fun editingSharedPaymentCannotClearRemoteIncompleteCoverage() {
        state.enableSharing("grant", emptySet())
        addPayment()
        val original = store.publish(null, incoming())
        sync()
        val partial = debt.copy(coverage = Coverage.INCOMPLETE)
        store.publish(original, original.copy(debts = listOf(partial)))
        sync()
        db.execSQL("UPDATE transactions SET amount=3000")
        assertThat(sync().debts.single().coverage).isEqualTo(Coverage.INCOMPLETE)
        assertThat(state.settings("grant").incompleteDebts).containsExactly(debt.label)
    }

    @Test
    fun replayWithoutChangesDoesNotRewriteAcknowledgedRecords() {
        addPayment()
        store.publish(null, incoming())
        sync()
        val before = scalar("SELECT total_changes()")
        sync()
        assertThat(scalar("SELECT total_changes()")).isEqualTo(before)
    }

    @Test
    fun joiningAfterAccountImportRequiresConfirmationEvenForTheSameName() {
        confirmLocalMatch(sample.parties.last().name)
    }

    @Test
    fun sharedTransactionIdentifiesALocalPartyWithAnotherName() {
        confirmLocalMatch("Local spelling")
    }

    private fun confirmLocalMatch(name: String) {
        state.disableSharing()
        addPayment()
        db.execSQL("INSERT INTO payee (name,iban) VALUES (?,'synthetic')", arrayOf(name))
        db.execSQL(
            "UPDATE transactions SET payee_id=(SELECT _id FROM payee WHERE name=?)",
            arrayOf(name)
        )
        val old = scalar("SELECT party_uuid FROM payee WHERE iban='synthetic'")
        val remote = store.publish(null, incoming())
        state.enableSharing("grant", emptySet())
        assertThat(projection.reviewJoin(remote)).isEqualTo(SharingStatus.IDENTITY)
        val options = state.settings("grant")
        val match = options.matches.single()
        assertThat(match.local).isEqualTo(old)
        assertThat(match.remoteName).isEqualTo(sample.parties.last().name)
        assertThat(scalar("SELECT party_uuid FROM payee WHERE iban='synthetic'")).isEqualTo(old)
        assertThrows(IllegalArgumentException::class.java) {
            state.enableSharing("retry", emptySet(), "grant")
        }
        state.enableSharing("retry", emptySet(), "grant", options.matches)
        assertThat(projection.reviewJoin(remote)).isEqualTo(SharingStatus.PENDING)
        assertThat(scalar("SELECT party_uuid FROM payee WHERE iban='synthetic'"))
            .isEqualTo(match.remote)
        assertThat(sync()).isEqualTo(remote)
        assertThat(balances()).hasSize(1)
        assertThat(state.pendingMatches()).isEmpty()
        assertThat(store.writes).isEqualTo(1)
    }

    @Test
    fun changedUrlResumesOnlyTheOriginalDocumentAfterConsent() {
        addPayment()
        val remote = store.publish(null, incoming())
        sync()
        db.execSQL("UPDATE accounts SET sync_account_name='renamed'")
        val moved = PartyDebtState(db, "renamed")
        moved.enableSharing("new", emptySet())
        val source = PartyDebtProjection(moved, currencyContext, "1", streams)
        assertThat(source.reviewJoin(remote)).isEqualTo(SharingStatus.PENDING)
        assertThat(moved.base()).isEqualTo(remote)
        assertThat(state.watermark()).isEqualTo(-1)
        assertThat(balances()).hasSize(1)
    }

    @Test
    fun explicitRemoteResetCanRestartTheAccountSequence() {
        state.enableSharing("grant", emptySet())
        addPayment()
        streams[account.accountUuid] = SequenceNumber(0, 5)
        store.publish(null, incoming().copy(accounts = listOf(account.copy(sequence = "0_5"))))
        sync()
        streams[account.accountUuid] = SequenceNumber(0, 1)
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            PartyDebtPass.streamReset(it, "shared", "grant", account.accountUuid)
        }
        val saved = sync()
        assertThat(saved.accounts.single().sequence).isEqualTo("0_1")
        assertThat(saved.accounts.single().generation).isEqualTo(1L)
        assertThat(balances()).hasSize(1)
        assertThat(sync()).isEqualTo(saved)
        assertThat(state.scope("reset")).isEmpty()
    }

    @Test
    fun confirmedPartyMergeRedirectsPrivatePaymentsWithoutPublishingThem() {
        addPayment()
        val base = store.publish(null, incoming())
        sync()
        val privateAccount = insertAccount("Private")
        val uuid = UUID.randomUUID().toString()
        addPayment(privateAccount, uuid)
        val retired = sample.parties.last()
        db.execSQL(
            """UPDATE transactions SET payee_id=(SELECT _id FROM payee WHERE party_uuid=?)
                WHERE uuid=?""",
            arrayOf(retired.uuid, uuid)
        )
        val marker = Tombstone(RecordKind.PARTY, 1, retired.uuid, party.uuid)
        val merged = base.copy(
            parties = listOf(party),
            links = listOf(payment.copy(partyUuid = Reference.Set(party.uuid))),
            tombstones = listOf(marker)
        )
        val remote = store.publish(base, merged)
        assertThat(sync()).isEqualTo(remote)
        assertThat(
            scalar(
                """SELECT party_uuid FROM transactions JOIN payee ON payee_id=payee._id
                    WHERE uuid='$uuid'"""
            )
        ).isEqualTo(party.uuid)
    }

    @Test
    fun rateEditRefreshesTheHomeCurrencyPayment() {
        val home = currencyContext.homeCurrencyString
        val code = if (home == "USD") "EUR" else "USD"
        val foreign = insertAccount("Foreign", currency = code, syncAccountName = "shared")
        val uuid = UUID.randomUUID().toString()
        db.execSQL("UPDATE accounts SET uuid=? WHERE _id=$foreign", arrayOf(uuid))
        db.execSQL(
            """INSERT OR REPLACE INTO account_exchangerates
                (account_id,currency_self,currency_other,exchange_rate)
                VALUES ($foreign,'$code','$home',4.0)"""
        )
        streams[uuid] = SequenceNumber(0, 1)
        db.execSQL("INSERT INTO payee (name) VALUES ('Owner')")
        db.execSQL(
            """INSERT INTO debts(payee_id,date,label,amount,currency,description)
                SELECT _id,1767268800,'Loan',100000,?,'' FROM payee WHERE name='Owner'""",
            arrayOf(home)
        )
        state.include("party", scalar("SELECT party_uuid FROM payee WHERE name='Owner'")!!)
        state.include("debt", scalar("SELECT debt_uuid FROM debts")!!)
        addPayment(foreign, UUID.randomUUID().toString())
        db.execSQL("UPDATE transactions SET debt_id=(SELECT _id FROM debts)")
        assertThat(sync().links.single().deduction?.amount).isEqualTo(10000L)
        db.execSQL("UPDATE account_exchangerates SET exchange_rate=4.2 WHERE account_id=$foreign")
        assertThat(sync().links.single().deduction?.amount).isEqualTo(10500L)
        assertThat(balances()).hasSize(1)
    }

    @Test
    fun disabledUnsupportedAndPartialAccountRunsNeverWrite() {
        val provider = contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!
        provider.use { client ->
            state.enableSharing("grant", emptySet())
            assertThat(PartyDebtPass.start("other", store, client, "grant")).isNull()
            assertThat(PartyDebtPass.start("shared", store, client, null)).isNull()
            val scoped = PartyDebtPass.start("shared", store, client, "grant", account.accountUuid)
            assertThat(scoped).isNull()
            assertThat(PartyDebtPass.start("shared", null, client, "grant")).isNull()
            assertThat(state.settings("grant").status).isEqualTo(SharingStatus.UNSUPPORTED)
            val pass = requireNotNull(PartyDebtPass.start("shared", store, client, "grant"))
            pass.completed(account.accountUuid, SequenceNumber(0, 1))
            pass.finish(2, application.cacheDir, SyncResult())
            assertThat(state.settings("grant").status).isEqualTo(SharingStatus.FAILED)
            assertThat(store.writes).isEqualTo(0)
        }
    }
}
