package org.totschnig.myexpenses.sync.partydebt

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.totschnig.myexpenses.sync.SequenceNumber

@Serializable
internal data class PartyDebtSnapshot(
    val version: Int,
    val documentUuid: String,
    val revision: Long,
    val accounts: List<AccountDependency>,
    val parties: List<SharedParty>,
    val debts: List<SharedDebt>,
    val links: List<PaymentLink>,
    val tombstones: List<Tombstone>
) {
    fun canonical() = copy(
        accounts = accounts.sortedBy { it.accountUuid },
        parties = parties.sortedBy { it.uuid },
        debts = debts.sortedBy { it.uuid },
        links = links.sortedWith(compareBy({ it.accountUuid }, { it.transactionUuid })),
        tombstones = tombstones.sortedWith(
            compareBy({ it.kind }, { it.uuid }, { it.accountUuid }, { it.transactionUuid })
        )
    )
}

@Serializable
internal data class AccountDependency(
    val accountUuid: String,
    val sequence: String,
    val generation: Long = 0
) {
    fun precedes(other: AccountDependency): Boolean = if (generation == other.generation) {
        SequenceNumber.max(number(), other.number()) != number()
    } else {
        generation < other.generation
    }
}

@Serializable
internal data class SharedParty(
    val uuid: String,
    val name: String,
    val shortName: String?,
    val parentUuid: String?
)

@Serializable
internal data class SharedDebt(
    val uuid: String,
    val partyUuid: String,
    val label: String,
    val description: String,
    val date: Long,
    val amount: Long,
    val currency: String,
    val fractionDigits: Int,
    val equivalent: SharedAmount?,
    val sealed: Boolean,
    val coverage: Coverage
)

@Serializable
internal enum class Coverage {
    @SerialName("complete")
    COMPLETE,

    @SerialName("incomplete")
    INCOMPLETE
}

@Serializable
internal data class SharedAmount(val amount: Long, val currency: String, val fractionDigits: Int)

@Serializable
internal data class PaymentLink(
    val accountUuid: String,
    val transactionUuid: String,
    val partyUuid: Reference = Reference.Unmanaged,
    val debtUuid: Reference = Reference.Unmanaged,
    val deduction: SharedAmount? = null
)

// A missing field is unmanaged. JSON null is a durable, explicit unlink.
@Serializable(with = ReferenceSerializer::class)
internal sealed interface Reference {
    data object Unmanaged : Reference

    data object Clear : Reference

    data class Set(val uuid: String) : Reference
}

internal object ReferenceSerializer : KSerializer<Reference> {
    override val descriptor = PrimitiveSerialDescriptor("Reference", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Reference {
        val value = (decoder as JsonDecoder).decodeJsonElement().jsonPrimitive
        return when {
            value === JsonNull -> Reference.Clear
            value.isString -> Reference.Set(value.content)
            else -> throw IllegalArgumentException("Invalid association")
        }
    }

    override fun serialize(encoder: Encoder, value: Reference) {
        val element = when (value) {
            Reference.Clear -> JsonNull
            is Reference.Set -> JsonPrimitive(value.uuid)
            Reference.Unmanaged -> error("Unmanaged references must be omitted")
        }
        (encoder as JsonEncoder).encodeJsonElement(element)
    }
}

internal data class RecordKey(val kind: RecordKind, val uuid: String, val account: String? = null)

@Serializable
internal enum class RecordKind {
    @SerialName("party")
    PARTY,

    @SerialName("debt")
    DEBT,

    @SerialName("link")
    LINK
}

@Serializable
internal data class Tombstone(
    val kind: RecordKind,
    val revision: Long,
    val uuid: String? = null,
    val mergedIntoUuid: String? = null,
    val accountUuid: String? = null,
    val transactionUuid: String? = null
)
