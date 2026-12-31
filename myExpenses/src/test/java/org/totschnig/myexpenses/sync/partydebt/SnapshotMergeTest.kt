package org.totschnig.myexpenses.sync.partydebt

import com.google.common.truth.Truth.assertThat
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Test

class SnapshotMergeTest {
    private val base = example()
    private val remote = base.copy(revision = 2)
    private val debt = base.debts.first()
    private val deposit = base.debts.last()
    private val link = base.links.first()
    private val club = base.parties.first()
    private val member = base.parties.last()

    private fun PartyDebtSnapshot.edit(value: SharedDebt) =
        copy(debts = debts.map { if (it.uuid == value.uuid) value else it })

    private fun PartyDebtSnapshot.link(value: PaymentLink) =
        copy(links = links.map { if (it.key == value.key) value else it })

    private fun PartyDebtSnapshot.deleteDeposit() = copy(
        debts = debts - deposit,
        tombstones = listOf(Tombstone(RecordKind.DEBT, revision, deposit.uuid))
    )

    private fun expect(reason: ConflictReason, action: () -> Unit) {
        val conflict = assertThrows(SnapshotConflict::class.java) { action() }
        assertThat(conflict.reason).isEqualTo(reason)
    }

    @Test
    fun independentEditsConvergeFromEitherSideAndReplayDoesNotPublish() {
        val amount = debt.copy(amount = 12000)
        val label = debt.copy(label = "Changed", sealed = true)
        val left = reconcile(base, base.edit(amount), remote.edit(label))
        val right = reconcile(base, base.edit(label), remote.edit(amount))
        assertThat(left).isEqualTo(right)
        assertThat(left.needsWrite).isTrue()
        assertThat(left.snapshot.revision).isEqualTo(3L)
        assertThat(left.snapshot.debts.first()).isEqualTo(label.copy(amount = 12000))
        val persisted = PartyDebtCodec.decode(PartyDebtCodec.encode(left.snapshot))
        for (local in listOf(base.edit(label), base.edit(amount))) {
            val retry = reconcile(base, local, persisted)
            assertThat(retry).isEqualTo(ReconciledSnapshot(persisted, false))
        }
        assertThat(reconcile(persisted, persisted, persisted).needsWrite).isFalse()
    }

    @Test
    fun firstWriterChoosesIdentityAndConcurrentCreationsAreRetained() {
        val mine = base.copy(
            documentUuid = UUID.randomUUID().toString(),
            parties = listOf(club),
            debts = listOf(deposit),
            links = emptyList(),
            accounts = emptyList()
        )
        val theirs = base.copy(
            parties = listOf(member),
            debts = listOf(base.debts[1]),
            links = emptyList()
        )
        assertThat(reconcile(null, mine, null)).isEqualTo(ReconciledSnapshot(mine, true))
        val combined = reconcile(null, mine, theirs).snapshot
        assertThat(combined.documentUuid).isEqualTo(theirs.documentUuid)
        assertThat(combined.debts).containsExactly(deposit, base.debts[1])
        assertThat(combined.revision).isEqualTo(2L)
        assertThat(reconcile(null, mine, combined).needsWrite).isFalse()
        val duplicate = club.copy(uuid = UUID.randomUUID().toString())
        expect(ConflictReason.AMBIGUOUS_IDENTITY) {
            reconcile(null, mine, theirs.copy(parties = listOf(member, duplicate)))
        }
    }

    @Test
    fun reorderedSnapshotsAreIdenticalButRollbackOrReplacementNeedsRecovery() {
        val reordered = base.copy(links = base.links.reversed(), debts = base.debts.reversed())
        assertThat(reconcile(base, base, reordered)).isEqualTo(ReconciledSnapshot(base, false))
        expect(ConflictReason.STALE_REVISION) { reconcile(remote, remote, base) }
        expect(ConflictReason.STALE_REVISION) {
            reconcile(base, base, base.edit(debt.copy(amount = 1)))
        }
        expect(ConflictReason.MISSING_DOCUMENT) { reconcile(base, base, null) }
        expect(ConflictReason.REPLACED_DOCUMENT) {
            reconcile(base, base, remote.copy(documentUuid = UUID.randomUUID().toString()))
        }
    }

    @Test
    fun revisionOverflowCannotWrapAroundAndRepublishOldHistory() {
        val last = base.copy(revision = Long.MAX_VALUE)
        assertThat(reconcile(last, last, last).needsWrite).isFalse()
        expect(ConflictReason.STALE_REVISION) {
            reconcile(last, last.edit(debt.copy(sealed = true)), last)
        }
    }

    @Test
    fun deletionMarkersSurviveLostAcknowledgementAndBlockResurrection() {
        val mine = base.deleteDeposit()
        val deleted = reconcile(base, mine, remote).snapshot
        assertThat(deleted.tombstones.single().revision).isEqualTo(3L)
        assertThat(reconcile(base, mine, deleted).needsWrite).isFalse()
        assertThat(reconcile(base, base, deleted).snapshot).isEqualTo(deleted)
        expect(ConflictReason.EDIT_AFTER_DELETE) {
            reconcile(base, base.edit(deposit.copy(label = "Offline")), deleted)
        }
        expect(ConflictReason.EDIT_AFTER_DELETE) {
            reconcile(base, mine, remote.edit(deposit.copy(amount = 10)))
        }
        expect(ConflictReason.LOST_HISTORY) {
            reconcile(deleted, deleted, base.copy(revision = 4))
        }
        expect(ConflictReason.LOST_HISTORY) {
            reconcile(base, base, remote.copy(debts = remote.debts - deposit))
        }
    }

    @Test
    fun competingAmountsCurrencyAndOwnershipChangesRequireResolution() {
        expect(ConflictReason.COMPETING_EDIT) {
            reconcile(base, base.edit(debt.copy(amount = 1)), remote.edit(debt.copy(amount = 2)))
        }
        expect(ConflictReason.CURRENCY_CHANGE) {
            reconcile(base, base, remote.edit(deposit.copy(currency = "USD")))
        }
        expect(ConflictReason.OWNER_CHANGE) {
            reconcile(base, base.edit(debt.copy(partyUuid = member.uuid)), remote)
        }
        expect(ConflictReason.COMPETING_EDIT) {
            val changed = deposit.copy(equivalent = SharedAmount(1000, "PLN", 2))
            reconcile(base, base.edit(deposit.copy(amount = 1)), remote.edit(changed))
        }
    }

    @Test
    fun mergeRedirectsThePartyWithoutDroppingOtherDebtEdits() {
        val tickets = base.debts[1]
        val merged = remote.edit(tickets.copy(partyUuid = club.uuid)).copy(
            parties = listOf(club),
            links = remote.links.map {
                if (it.partyUuid is Reference.Set) {
                    it.copy(partyUuid = Reference.Set(club.uuid))
                } else {
                    it
                }
            },
            tombstones = listOf(Tombstone(RecordKind.PARTY, 2, member.uuid, club.uuid))
        )
        val result = reconcile(base, base.edit(tickets.copy(amount = -9000)), merged).snapshot
        assertThat(result.debts[1]).isEqualTo(tickets.copy(partyUuid = club.uuid, amount = -9000))
        assertThat(result.tombstones).isEqualTo(merged.tombstones)
        assertThat(PartyDebtCodec.decode(PartyDebtCodec.encode(result))).isEqualTo(result)
    }

    @Test
    fun competingLinksFailButThePayeeAndDebtAreIndependent() {
        val clear = link.copy(debtUuid = Reference.Clear)
        val other = link.copy(debtUuid = Reference.Set(deposit.uuid))
        expect(ConflictReason.COMPETING_EDIT) {
            reconcile(base, base.link(clear), remote.link(other))
        }
        expect(ConflictReason.LOST_HISTORY) {
            reconcile(base, base.link(link.copy(debtUuid = Reference.Unmanaged)), remote)
        }
        val party = Reference.Set(club.uuid)
        val result = reconcile(base, base.link(clear), remote.link(link.copy(partyUuid = party)))
        assertThat(result.snapshot.links.first()).isEqualTo(clear.copy(partyUuid = party))
    }

    @Test
    fun newerDependenciesWinNumericallyAndLinkRetirementKeepsTheRequiredSequence() {
        fun PartyDebtSnapshot.at(sequence: String) = copy(
            accounts = listOf(accounts.first().copy(sequence = sequence)) + accounts.last()
        )
        val retired = base.at("0_100").copy(
            links = base.links - link,
            tombstones = listOf(
                Tombstone(
                    RecordKind.LINK,
                    1,
                    accountUuid = link.accountUuid,
                    transactionUuid = link.transactionUuid
                )
            )
        )
        val result = reconcile(base, retired, remote.at("1_1")).snapshot
        assertThat(result.accounts.first().sequence).isEqualTo("1_1")
        assertThat(result.links).doesNotContain(link)
        assertThat(result.tombstones.single().key).isEqualTo(link.key)
        assertThat(reconcile(base, retired, result).needsWrite).isFalse()
        expect(ConflictReason.LOST_HISTORY) {
            reconcile(base.at("0_100"), base.at("0_100"), remote)
        }
    }

    @Test
    fun individuallyValidChangesCannotCreateCyclesOrDanglingReferences() {
        val left = base.copy(parties = listOf(club.copy(parentUuid = member.uuid), member))
        val right = remote.copy(parties = listOf(club, member.copy(parentUuid = club.uuid)))
        expect(ConflictReason.INCOMPATIBLE_REFERENCES) { reconcile(base, left, right) }
        val reassigned = link.copy(debtUuid = Reference.Set(deposit.uuid))
        expect(ConflictReason.INCOMPATIBLE_REFERENCES) {
            reconcile(base, base.link(reassigned), remote.deleteDeposit())
        }
    }
}
