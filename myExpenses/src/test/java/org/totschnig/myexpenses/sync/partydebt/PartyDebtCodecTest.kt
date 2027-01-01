package org.totschnig.myexpenses.sync.partydebt

import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertThrows
import org.junit.Test
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.json.Utils

private fun fixture(name: String) = File("../doc/party-debt-sync/$name.json").readBytes()

internal fun example() = PartyDebtCodec.decode(fixture("parties-debts-v1"))

class PartyDebtCodecTest {
    private val source = example()
    private val debt = source.debts.first()
    private val first = source.links.first()
    private val last = source.links.last()

    @Test
    fun proposedFileRoundTripsWithoutChangingTheLegacyAccountReader() {
        val bytes = PartyDebtCodec.encode(source)
        assertThat(PartyDebtCodec.decode(bytes)).isEqualTo(source)
        assertThat(source.debts.map { it.amount }).containsExactly(10000L, -10000L, 900L)
        val streams = Json.parseToJsonElement(fixture("accounts").decodeToString()).jsonArray
        val changes = streams.flatMap {
            Utils.getChanges(it.jsonObject.getValue("changes").toString())
        }
        assertThat(changes.first().uuid).isEqualTo(first.transactionUuid)
        assertThat(changes.last().splitParts!!.first().uuid).isEqualTo(last.transactionUuid)
        assertThat(last.deduction).isEqualTo(SharedAmount(1000L, "PLN", 2))
    }

    @Test
    fun explicitUnlinkAndUnmanagedReferencesStayDistinct() {
        val clear = last.copy(debtUuid = Reference.Clear, deduction = null)
        val edited = source.copy(links = listOf(clear))
        val bytes = PartyDebtCodec.encode(edited)
        val link = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            .getValue("links").jsonArray.single().jsonObject
        assertThat(link.containsKey("partyUuid")).isFalse()
        assertThat(link.getValue("debtUuid").toString()).isEqualTo("null")
        assertThat(PartyDebtCodec.decode(bytes)).isEqualTo(edited)
    }

    @Test
    fun invalidOrFutureInputFailsWithoutLeakingData() {
        val text = PartyDebtCodec.encode(source).decodeToString()
        val version = "\"version\":1"
        assertThrows(UnsupportedSnapshotVersion::class.java) {
            PartyDebtCodec.decode(text.replace(version, "\"version\":2").encodeToByteArray())
        }
        listOf(
            text.replace("10000,", "9223372036854775808,"),
            text.replace("10000,", "1e4,"),
            text.replace("10000,", "\"10000\","),
            text.replace(version, "$version,$version"),
            text.replace("\"shortName\"", "\"iban\""),
            text.dropLast(1)
        ).forEach {
            val error = assertThrows(IllegalArgumentException::class.java) {
                PartyDebtCodec.decode(it.encodeToByteArray())
            }
            assertThat(error.message).doesNotContain("Equipment")
            assertThat(error.cause).isNull()
        }
        assertThrows(IllegalArgumentException::class.java) {
            PartyDebtCodec.decode(ByteArray(PartyDebtCodec.MAX_BYTES + 1))
        }
    }

    @Test
    fun signedAmountsRoundTripWithoutFloatingPointConversion() {
        val debts = listOf(debt.copy(amount = Long.MIN_VALUE)) +
            source.debts[1].copy(amount = Long.MAX_VALUE) + source.debts.last()
        val edited = source.copy(debts = debts)
        assertThat(PartyDebtCodec.decode(PartyDebtCodec.encode(edited))).isEqualTo(edited)
    }

    @Test
    fun partyMergeHistoryCannotPointToItselfOrAnUnknownSurvivor() {
        val deleted = "20000000-0000-4000-8000-000000000003"
        val other = "20000000-0000-4000-8000-000000000004"
        val first = Tombstone(RecordKind.PARTY, 1, deleted, other)
        val second = Tombstone(RecordKind.PARTY, 1, other, deleted)
        for (history in listOf(listOf(first), listOf(first, second))) {
            assertThrows(IllegalArgumentException::class.java) {
                PartyDebtCodec.encode(source.copy(tombstones = history))
            }
        }
    }

    @Test
    fun invalidReferencesAndRangesCannotBePublished() {
        val party = source.parties.first()
        val member = source.parties.last()
        listOf(
            source.copy(revision = 0),
            source.copy(documentUuid = "1-1-1-1-1"),
            source.copy(accounts = listOf(source.accounts.first().copy(sequence = "1_101"))),
            source.copy(links = source.links + first),
            source.copy(links = listOf(last.copy(deduction = SharedAmount(1, "EUR", 2)))),
            source.copy(parties = source.parties + party),
            source.copy(parties = listOf(party)),
            source.copy(
                parties = listOf(
                    party.copy(parentUuid = member.uuid),
                    member.copy(parentUuid = party.uuid)
                )
            ),
            source.copy(debts = source.debts.drop(1)),
            source.copy(debts = listOf(debt.copy(fractionDigits = 3)) + source.debts.drop(1)),
            source.copy(debts = listOf(debt.copy(date = Long.MAX_VALUE)) + source.debts.drop(1)),
            source.copy(tombstones = listOf(Tombstone(RecordKind.DEBT, 1, debt.uuid)))
        ).forEach {
            assertThrows(IllegalArgumentException::class.java) { PartyDebtCodec.encode(it) }
        }
    }

    @Test
    fun missingOrNewerStreamsRequireVerificationBeforeShowingATotal() {
        val scales = mapOf("EUR" to 2, "PLN" to 2)
        val streams = mutableMapOf(first.accountUuid to SequenceNumber(0, 1))
        val waiting = source.pendingDependencies(streams, scales, "PLN") { true }
        assertThat(waiting.debts).containsExactly(debt.uuid)
        assertThat(waiting.links).containsExactly(last.key)
        streams[last.accountUuid] = SequenceNumber(1, 1)
        val mismatch = source.pendingDependencies(streams, scales, "PLN") { it != last }
        assertThat(mismatch.debts).containsExactly(debt.uuid)
        val ready = source.pendingDependencies(streams, scales, "PLN") { true }
        assertThat(ready.debts).isEmpty()
        assertThat(ready.accounts).isEmpty()
        assertThat(ready.links).isEmpty()
    }

    @Test
    fun privatePaymentsAndIncompatibleScalesWithholdOnlyAffectedDebts() {
        val streams = source.accounts.associate { it.accountUuid to it.number() }
        val scales = mapOf("EUR" to 2, "PLN" to 2)
        val edited = source.copy(
            debts = listOf(debt.copy(coverage = Coverage.INCOMPLETE)) + source.debts.drop(1)
        )
        val privatePayment = edited.pendingDependencies(streams, scales, "PLN") { true }
        assertThat(privatePayment.debts).containsExactly(debt.uuid)
        val otherHome = source.pendingDependencies(streams, scales, "USD") { true }
        assertThat(otherHome.debts).containsExactly(debt.uuid, source.debts.last().uuid)
        val otherScale = source.pendingDependencies(streams, scales + ("PLN" to 3), "PLN") { true }
        assertThat(otherScale.debts).hasSize(3)
    }
}
