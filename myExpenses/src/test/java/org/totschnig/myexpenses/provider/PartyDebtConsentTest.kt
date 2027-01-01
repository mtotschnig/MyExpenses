package org.totschnig.myexpenses.provider

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository

@RunWith(RobolectricTestRunner::class)
class PartyDebtConsentTest : BaseTestWithRepository() {
    private val db by lazy {
        contentResolver.acquireContentProviderClient(TransactionProvider.AUTHORITY)!!.use {
            (it.localContentProvider as TransactionProvider).helper.writableDatabase
        }
    }
    private val state by lazy { PartyDebtState(db, "shared") }

    @Test
    fun freshInstallAndUpgradeNeedConsentEvenIfTheOldJournalWasEnabled() {
        assertThat(state.settings(null).enabled).isFalse()
        state.journal.setEnabled(true)
        db.execSQL("DROP TABLE party_debt_consent")
        TransactionDatabase(application, prefHandler).onUpgrade(db, 198, 199)
        assertThat(state.watermark()).isEqualTo(-1)
        assertThat(state.settings(null).selected).isEmpty()
    }

    @Test
    fun sharingIncludesOnlyExplicitChoicesAndTheirDependencies() {
        insertAccount("Account", syncAccountName = "shared")
        db.execSQL("INSERT INTO payee (name) VALUES ('Parent'),('Private')")
        db.execSQL(
            "INSERT INTO payee (name,parent_id) SELECT 'Child',_id FROM payee WHERE name='Parent'"
        )
        db.execSQL(
            """INSERT INTO debts (label,payee_id,date,amount,currency)
                SELECT 'Loan',_id,1,100,'EUR' FROM payee WHERE name='Child'"""
        )
        val options = state.settings(null)
        val debt = options.records.single { it.debt }
        assertThat(options.withDependencies(setOf(debt.uuid))).hasSize(3)
        state.enableSharing("grant", options.withDependencies(setOf(debt.uuid)))
        assertThat(state.scope("debt")).containsExactly(debt.uuid)
        assertThat(state.scope("party")).hasSize(2)
        assertThat(state.settings("grant").enabled).isTrue()
        assertThat(PartyDebtState(db, "other").settings("grant").selected).isEmpty()
        assertThrows(IllegalArgumentException::class.java) {
            state.enableSharing("grant", setOf(debt.uuid))
        }
    }

    @Test
    fun replacingOrRemovingBackendCannotReuseApprovalOrPendingSelections() {
        insertAccount("Account", syncAccountName = "shared")
        db.execSQL("INSERT INTO payee (name) VALUES ('Selected')")
        val uuid = state.settings(null).records.single { it.label == "Selected" }.uuid
        state.enableSharing("first", setOf(uuid))
        assertThat(state.authorized("second")).isFalse()
        assertThat(state.settings("second").selected).isEmpty()
        state.disableSharing()
        assertThat(state.authorized("first")).isFalse()
        assertThat(state.settings("first").selected).contains(uuid)
        state.enableSharing("second", emptySet())
        assertThat(state.scope("party")).isEmpty()
        assertThat(state.authorized("second")).isTrue()
        assertThat(state.authorized("first")).isFalse()
    }

    @Test
    fun removingLastLinkedAccountPausesSharing() {
        val account = insertAccount("Account", syncAccountName = "shared")
        state.enableSharing("grant", emptySet())
        db.execSQL("UPDATE accounts SET sync_account_name=NULL WHERE _id=?", arrayOf(account))
        assertThat(state.watermark()).isEqualTo(-1)
        assertThrows(IllegalArgumentException::class.java) {
            state.enableSharing("grant", emptySet())
        }
    }

    @Test
    fun staleResultsCannotReplaceCurrentRecoveryStatus() {
        insertAccount("Account", syncAccountName = "shared")
        state.enableSharing("grant", emptySet())
        state.report("grant", SharingStatus.CONFLICT)
        assertThat(state.settings("grant").status).isEqualTo(SharingStatus.CONFLICT)
        state.enableSharing("grant", emptySet())
        assertThat(state.settings("grant").status).isEqualTo(SharingStatus.PENDING)
        state.report("grant", SharingStatus.COMPLETE)
        state.report("obsolete", SharingStatus.FAILED)
        assertThat(state.settings("grant").status).isEqualTo(SharingStatus.COMPLETE)
    }
}
