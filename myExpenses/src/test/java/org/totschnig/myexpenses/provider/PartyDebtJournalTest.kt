package org.totschnig.myexpenses.provider

import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.db2.createParty
import org.totschnig.myexpenses.db2.saveParty
import org.totschnig.myexpenses.model2.Party
import org.totschnig.myexpenses.viewmodel.data.Debt

@RunWith(RobolectricTestRunner::class)
class PartyDebtJournalTest : BaseTestWithRepository() {
    private val database
        get() = contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            (it.localContentProvider as TransactionProvider).openHelperForTest.writableDatabase
        }

    @Test
    fun freshDatabaseAssignsStableIdentitiesToRepositoryWrites() {
        val db = database
        val journal = PartyDebtJournal(db, "test")
        val party = repository.createParty(Party(name = "First"))!!
        assertThat(journal.pending()).isEmpty()
        journal.setEnabled(true)
        repository.saveParty(party.copy(name = "Second"))
        val debt = Debt(
            0L,
            "Test",
            "",
            party.id,
            10000L,
            currencyContext.homeCurrencyUnit,
            1234567890L
        )
        val debtId = repository.saveDebt(debt)
        val first = journal.pending()
        assertThat(first.map { it.kind }).containsExactly("party", "debt").inOrder()
        journal.setEnabled(true)
        repository.saveParty(party.copy(name = "Third"))
        repository.saveDebt(debt.copy(id = debtId, amount = 8000L))
        val second = journal.pending().drop(2)
        assertThat(second.map { it.uuid })
            .containsExactlyElementsIn(first.map { it.uuid }).inOrder()
        journal.setEnabled(false)
        repository.saveParty(party.copy(name = "Fourth"))
        assertThat(journal.pending()).hasSize(4)
    }

    @Test
    fun invalidAcknowledgementsPreservePendingEdits() {
        val journal = PartyDebtJournal(database, "one")
        val document = UUID.randomUUID().toString()
        journal.setEnabled(true)
        journal.acknowledge(document, 2, 0, emptySequence())
        repository.createParty(Party(name = "Pending"))
        val pending = journal.pending().single()

        fun expectRejection(uuid: String, revision: Long) {
            assertThrows(IllegalStateException::class.java) {
                journal.acknowledge(uuid, revision, pending.id, emptySequence())
            }
            assertThat(journal.pending()).containsExactly(pending)
        }

        expectRejection(document, 1)
        expectRejection(UUID.randomUUID().toString(), 3)
        journal.setEnabled(false)
        expectRejection(document, 3)
    }

    @Test
    fun acknowledgementIsAtomicAndKeepsLaterChanges() {
        val db = database
        val one = PartyDebtJournal(db, "one")
        val two = PartyDebtJournal(db, "two")
        one.setEnabled(true)
        two.setEnabled(true)
        val party = repository.createParty(Party(name = "Original"))!!
        val change = one.pending().single()
        val document = UUID.randomUUID().toString()
        val base = PartyDebtJournal.BaseRecord("party", change.uuid, "original")
        repository.saveParty(party.copy(name = "Later"))
        one.acknowledge(document, 1, change.id, sequenceOf(base))
        val later = one.pending().single()
        assertThat(later.id).isGreaterThan(change.id)
        assertThat(two.pending()).hasSize(2)
        val failed = runCatching {
            one.acknowledge(document, 2, later.id, sequenceOf(base, base))
        }
        assertThat(failed.isFailure).isTrue()
        assertThat(one.pending()).containsExactly(later)
        db.query(
            "SELECT revision, payload FROM party_debt_sync JOIN party_debt_base USING (backend)"
        ).use {
            assertThat(it.moveToFirst()).isTrue()
            assertThat(it.getLong(0)).isEqualTo(1L)
            assertThat(it.getString(1)).isEqualTo("original")
        }
    }
}
