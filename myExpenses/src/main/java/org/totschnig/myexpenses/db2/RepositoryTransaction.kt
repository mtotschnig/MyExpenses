package org.totschnig.myexpenses.db2

import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import androidx.core.os.BundleCompat
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.db2.Repository.Companion.RECORD_SEPARATOR
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.dialog.ArchiveInfo
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model.sort.SortDirection
import org.totschnig.myexpenses.provider.DataBaseAccount
import org.totschnig.myexpenses.provider.DataBaseAccount.Companion.uriBuilderForTransactionList
import org.totschnig.myexpenses.provider.DatabaseConstants.WHERE_NOT_SPLIT_PART
import org.totschnig.myexpenses.provider.DatabaseConstants.WHERE_NOT_VOID
import org.totschnig.myexpenses.provider.DbUtils
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_CATID
import org.totschnig.myexpenses.provider.KEY_COMMENT
import org.totschnig.myexpenses.provider.KEY_CR_STATUS
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_DEBT_ID
import org.totschnig.myexpenses.provider.KEY_END
import org.totschnig.myexpenses.provider.KEY_EQUIVALENT_AMOUNT
import org.totschnig.myexpenses.provider.KEY_HAS_SEALED_ACCOUNT
import org.totschnig.myexpenses.provider.KEY_HAS_SEALED_ACCOUNT_WITH_TRANSFER
import org.totschnig.myexpenses.provider.KEY_HAS_SEALED_DEBT
import org.totschnig.myexpenses.provider.KEY_ICON
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_METHODID
import org.totschnig.myexpenses.provider.KEY_ORIGINAL_AMOUNT
import org.totschnig.myexpenses.provider.KEY_ORIGINAL_CURRENCY
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_PAYEEID
import org.totschnig.myexpenses.provider.KEY_REFERENCE_NUMBER
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_START
import org.totschnig.myexpenses.provider.KEY_STATUS
import org.totschnig.myexpenses.provider.KEY_TAGLIST
import org.totschnig.myexpenses.provider.KEY_TRANSACTIONID
import org.totschnig.myexpenses.provider.KEY_TRANSFER_ACCOUNT
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.KEY_VALUE_DATE
import org.totschnig.myexpenses.provider.PORTFOLIO_ASSET
import org.totschnig.myexpenses.provider.PORTFOLIO_CASH
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.provider.PORTFOLIO_NONE
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.STATUS_ARCHIVE
import org.totschnig.myexpenses.provider.TABLE_TRANSACTIONS
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.TransactionProvider.AUTHORITY
import org.totschnig.myexpenses.provider.TransactionProvider.EXTENDED_URI
import org.totschnig.myexpenses.provider.TransactionProvider.KEY_RESULT
import org.totschnig.myexpenses.provider.TransactionProvider.METHOD_ARCHIVE
import org.totschnig.myexpenses.provider.TransactionProvider.METHOD_CAN_BE_ARCHIVED
import org.totschnig.myexpenses.provider.TransactionProvider.QUERY_PARAMETER_DISTINCT
import org.totschnig.myexpenses.provider.TransactionProvider.QUERY_PARAMETER_GROUP_BY
import org.totschnig.myexpenses.provider.TransactionProvider.QUERY_PARAMETER_INCLUDE_ALL
import org.totschnig.myexpenses.provider.TransactionProvider.TRANSACTIONS_URI
import org.totschnig.myexpenses.provider.TransactionProvider.URI_SEGMENT_UNARCHIVE
import org.totschnig.myexpenses.provider.VIEW_EXTENDED
import org.totschnig.myexpenses.provider.filter.Criterion
import org.totschnig.myexpenses.provider.filter.FilterPersistence
import org.totschnig.myexpenses.provider.filter.Operation
import org.totschnig.myexpenses.provider.getBoolean
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.provider.getLongOrNull
import org.totschnig.myexpenses.provider.getString
import org.totschnig.myexpenses.provider.getStringOrNull
import org.totschnig.myexpenses.provider.useAndMapToList
import org.totschnig.myexpenses.provider.withLimit
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.enumValueOrDefault
import org.totschnig.myexpenses.util.epoch2ZonedDateTime
import org.totschnig.myexpenses.util.joinArrays
import org.totschnig.myexpenses.util.toEpoch
import org.totschnig.myexpenses.viewmodel.MyExpensesViewModel
import org.totschnig.myexpenses.viewmodel.data.CategoryRef
import org.totschnig.myexpenses.viewmodel.data.CostLeg
import org.totschnig.myexpenses.viewmodel.data.Tag
import org.totschnig.myexpenses.viewmodel.data.Trade
import org.totschnig.myexpenses.viewmodel.data.TradeType

fun Transaction.asContentValues(
    withUuid: Boolean = true,
    withCrStatus: Boolean = true
) = ContentValues().apply {
    put(KEY_COMMENT, comment)
    put(KEY_DATE, date)
    put(KEY_VALUE_DATE, valueDate)
    put(KEY_AMOUNT, amount)
    put(KEY_CATID, categoryId)
    put(KEY_ACCOUNTID, accountId)
    put(KEY_PAYEEID, payeeId?.takeIf { it > 0L })
    put(KEY_TRANSFER_ACCOUNT, transferAccountId?.takeIf { it > 0L })
    put(KEY_METHODID, methodId?.takeIf { it > 0L })
    parentId?.takeIf { it > 0L }?.let {
        put(KEY_PARENTID, it)
    }
    put(KEY_REFERENCE_NUMBER, referenceNumber)
    put(KEY_ORIGINAL_AMOUNT, originalAmount)
    put(KEY_ORIGINAL_CURRENCY, originalCurrency)
    put(KEY_EQUIVALENT_AMOUNT, equivalentAmount)
    put(KEY_DEBT_ID, debtId?.takeIf { it > 0L })
    if (withUuid) {
        require(uuid.isNotBlank())
        put(KEY_UUID, uuid)
    }
    if (withCrStatus) {
        put(KEY_CR_STATUS, crStatus.name)
    }
    put(KEY_TAGLIST, tagList.joinToString("$RECORD_SEPARATOR"))
}

data class RepositoryTransaction(
    val data: Transaction,
    val transferPeer: Transaction? = null,
    val splitParts: List<RepositoryTransaction>? = null,
    val tags: List<Tag>? = null
) {
    val id = data.id
    val isTransfer = transferPeer != null
    val isSplit = splitParts != null

    fun isDualSplitCandidate(): Long? {
        if (!isSplit || splitParts.isNullOrEmpty()) return null
        val firstTransferAccountId = splitParts[0].data.transferAccountId ?: return null
        if (splitParts.all { it.data.transferAccountId == firstTransferAccountId }) {
            return firstTransferAccountId
        }
        return null
    }

    fun toDualSplitSide2(targetAccountId: Long): RepositoryTransaction {
        val parent2 = data.copy(
            id = 0L,
            accountId = targetAccountId,
            amount = -data.amount,
            uuid = generateUuid(),
            transferAccountId = null
        )
        val parts2 = splitParts?.map { part1 ->
            val part2Data = part1.transferPeer?.copy(parentId = 0L)
                ?: part1.data.copy(
                    id = 0L,
                    accountId = targetAccountId,
                    amount = -part1.data.amount,
                    transferAccountId = data.accountId,
                    parentId = 0L,
                    uuid = part1.data.uuid
                )
            RepositoryTransaction(
                data = part2Data,
                transferPeer = part1.data
            )
        }
        return RepositoryTransaction(parent2, splitParts = parts2)
    }
}

fun Repository.createTransaction(repositoryTransaction: RepositoryTransaction):
    RepositoryTransaction {
    val dualSplitCandidate = repositoryTransaction.isDualSplitCandidate()
    return when {
        dualSplitCandidate != null -> {
            val repoTrans2 = repositoryTransaction.toDualSplitSide2(dualSplitCandidate)
            createDualSplitTransaction(
                repositoryTransaction.data,
                repositoryTransaction.splitParts!!.map { it.data to it.transferPeer },
                repoTrans2.data,
                repoTrans2.splitParts!!.map { it.data to it.transferPeer }
            ).first
        }

        repositoryTransaction.isTransfer -> createTransfer(
            repositoryTransaction.data,
            repositoryTransaction.transferPeer!!
        )

        repositoryTransaction.isSplit -> createSplitTransaction(
            repositoryTransaction.data,
            repositoryTransaction.splitParts!!.map { it.data to it.transferPeer }
        )

        else -> createTransaction(repositoryTransaction.data)
    }
}

fun Repository.updateTransaction(repositoryTransaction: RepositoryTransaction):
    Array<ContentProviderResult> {
    val targetAccountId = repositoryTransaction.isDualSplitCandidate()
    val existingSiblingParentId = findSiblingParentId(repositoryTransaction.id)

    return when {
        targetAccountId != null -> {
            val repoTrans2 = repositoryTransaction.toDualSplitSide2(targetAccountId).let {
                if (existingSiblingParentId != null) {
                    it.copy(data = it.data.copy(id = existingSiblingParentId))
                } else {
                    it
                }
            }
            updateDualSplitTransaction(repositoryTransaction, repoTrans2)
        }

        existingSiblingParentId != null -> {
            // Demotion: was dual split, now isn't.
            val operations = ArrayList<ContentProviderOperation>()
            // 1. Clear parent_id for parts of mirror parent, so they stay as independent transactions
            operations.add(
                ContentProviderOperation.newUpdate(TRANSACTIONS_URI)
                    .withValue(KEY_PARENTID, null)
                    .withSelection("$KEY_PARENTID = ?", arrayOf(existingSiblingParentId.toString()))
                    .build()
            )
            // 2. Delete sibling parent
            operations.add(
                ContentProviderOperation.newDelete(
                    ContentUris.withAppendedId(TRANSACTIONS_URI, existingSiblingParentId)
                ).build()
            )
            updateSplitTransaction(
                repositoryTransaction.copy(
                    splitParts = repositoryTransaction.splitParts?.map { transaction ->
                        transaction.copy(
                            transferPeer = transaction.transferPeer?.copy(
                                parentId = transaction.transferPeer.parentId.takeIf {
                                    it != existingSiblingParentId
                                }
                            )
                        )
                    }
                ),
                operations
            )
        }

        repositoryTransaction.isTransfer -> updateTransfer(
            repositoryTransaction.data,
            repositoryTransaction.transferPeer!!
        )

        repositoryTransaction.isSplit -> updateSplitTransaction(repositoryTransaction)

        else -> updateTransaction(repositoryTransaction.data)
    }
}

fun Repository.createTransaction(transaction: Transaction): RepositoryTransaction {
    require(transaction.id == 0L) { "Use updateTransaction for existing transactions" }
    require(transaction.transferAccountId == null) { "Use createTransfer instead" }
    require(transaction.categoryId != SPLIT_CATID) { "Use createSplitTransaction instead" }
    require((transaction.originalAmount != null) == (transaction.originalCurrency != null)) {
        "originalAmount and originalCurrency must be set together"
    }
    requireNotNull(transaction.uuid)
    val id = ContentUris.parseId(
        contentResolver.insert(
            TRANSACTIONS_URI,
            transaction.asContentValues()
        )!!
    )
    return RepositoryTransaction(
        transaction.copy(id = id)
    )
}

fun Repository.updateTransaction(
    transaction: Transaction
) = contentResolver.applyBatch(
    AUTHORITY,
    ArrayList<ContentProviderOperation>().apply {
        add(
            ContentProviderOperation.newUpdate(
                ContentUris.withAppendedId(TRANSACTIONS_URI, transaction.id)
            )
                .withValues(transaction.asContentValues(false))
                .build()
        )
    }
)

fun Repository.createTransfer(
    sourceTransaction: Transaction,
    destinationTransaction: Transaction
): RepositoryTransaction {
    require(sourceTransaction.date == destinationTransaction.date)
    requireNotNull(sourceTransaction.uuid)
    requireNotNull(sourceTransaction.uuid == destinationTransaction.uuid)
    val operations = ArrayList<ContentProviderOperation>()

    operations.addAll(
        getTransferOperations(
            sourceTransaction,
            destinationTransaction,
            0
        )
    )

    val results = contentResolver.applyBatch(AUTHORITY, operations)

    val first = ContentUris.parseId(results[0].uri!!)
    val second = ContentUris.parseId(results[1].uri!!)

    return RepositoryTransaction(
        sourceTransaction.copy(id = first, transferPeerId = second),
        destinationTransaction.copy(id = second, transferPeerId = first)
    )
}

fun Repository.updateTransfer(
    sourceTransaction: Transaction,
    destinationTransaction: Transaction
): Array<ContentProviderResult> {
    require(
        sourceTransaction.transferAccountId == destinationTransaction.accountId &&
            sourceTransaction.accountId == destinationTransaction.transferAccountId
    )
    require(
        sourceTransaction.transferPeerId == destinationTransaction.id &&
            sourceTransaction.id == destinationTransaction.transferPeerId
    )

    val operations = ArrayList<ContentProviderOperation>()
    val destinationUri = ContentUris.withAppendedId(TRANSACTIONS_URI, destinationTransaction.id)

    val destinationOriginalStatus = destinationTransaction.status
    val tempStatusValues = ContentValues(1).apply {
        put(KEY_STATUS, -1)
    }
    operations.add(
        ContentProviderOperation
            .newUpdate(destinationUri)
            .withValues(tempStatusValues)
            .build()
    )

    operations.add(
        ContentProviderOperation.newUpdate(
            ContentUris.withAppendedId(
                TRANSACTIONS_URI,
                sourceTransaction.id
            )
        )
            .withValues(sourceTransaction.asContentValues(false))
            .build()
    )

    operations.add(
        ContentProviderOperation.newUpdate(destinationUri)
            .withValues(
                destinationTransaction.asContentValues(
                    withUuid = false,
                    withCrStatus = false
                )
            )
            .build()
    )
    operations.add(
        ContentProviderOperation
            .newUpdate(destinationUri)
            .withValue(KEY_STATUS, destinationOriginalStatus)
            .build()
    )
    return contentResolver.applyBatch(AUTHORITY, operations)
}

@VisibleForTesting
fun Repository.createSplitTransaction(
    parentTransaction: Transaction,
    splitTransactions: List<Transaction>
): RepositoryTransaction = createSplitTransaction(
    parentTransaction,
    splitTransactions.map { it to null }
)

@VisibleForTesting
@JvmName("createSplitTransactionWithTransfers")
fun Repository.createSplitTransaction(
    parentTransaction: Transaction,
    splitParts: List<Pair<Transaction, Transaction?>>
): RepositoryTransaction {
    // --- Validation ---
    require(parentTransaction.isSplit) { "Parent transaction must be a split." }
    require(
        splitParts.sumOf {
            it.first.amount
        } == parentTransaction.amount
    ) { "Sum of splits must equal parent amount." }
    require(
        splitParts.all {
            it.first.date == parentTransaction.date &&
                (it.second == null || it.second!!.date == parentTransaction.date)
        }
    ) {
        "Split transactions date must match parent date."
    }
    require(
        splitParts.all {
            it.first.accountId == parentTransaction.accountId
        }
    ) { "All splits must be in the same account." }

    requireNotNull(parentTransaction.uuid)
    require(splitParts.all { it.second == null || it.second?.uuid == it.first.uuid })

    val operations = ArrayList<ContentProviderOperation>()

    // --- Operation 0: Insert the Parent Transaction ---
    operations.add(
        ContentProviderOperation.newInsert(TRANSACTIONS_URI)
            .withValues(parentTransaction.asContentValues())
            .build()
    )
    val parentBackRefIndex = 0

    // Prepare to build the complete return objects
    val finalSplitParts = mutableListOf<RepositoryTransaction>()

    // --- Process each split part ---
    splitParts.forEach { (splitPart, peer) ->
        if (peer == null) {
            // --- This is a REGULAR split part ---
            require(splitPart.transferAccountId == null)
            operations.add(
                ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                    .withValues(splitPart.asContentValues())
                    .withValueBackReference(KEY_PARENTID, parentBackRefIndex)
                    .build()
            )
            // Prepare the final object, ID will be filled in later
            finalSplitParts.add(RepositoryTransaction(splitPart))
        } else {
            // --- This is a TRANSFER split part ---
            operations.addAll(
                getTransferOperations(
                    splitPart,
                    peer,
                    offset = operations.size, // Pass the current absolute offset
                    parentBackRefIndex = parentBackRefIndex // Pass the parent's index
                )
            )
            // Prepare the final objects, IDs will be filled in later
            finalSplitParts.add(
                RepositoryTransaction(
                    splitPart,
                    peer
                )
            )
        }
    }

    // --- Atomically execute all operations ---
    val results = contentResolver.applyBatch(AUTHORITY, operations)

    // --- Construct the final return object ---
    val parentId = ContentUris.parseId(results[0].uri!!)
    val finalParent = parentTransaction.copy(id = parentId)

    var resultIndex = 1 // Start processing results after the parent
    val enrichedSplitParts = finalSplitParts.map { (splitPart, peer) ->
        if (peer == null) {
            // Regular split part
            val newId = ContentUris.parseId(results[resultIndex].uri!!)
            resultIndex++
            RepositoryTransaction(splitPart.copy(id = newId, parentId = parentId))
        } else {
            // Transfer split part
            val sourceId = ContentUris.parseId(results[resultIndex].uri!!)
            val peerId = ContentUris.parseId(results[resultIndex + 1].uri!!)
            resultIndex += 2
            RepositoryTransaction(
                splitPart.copy(
                    id = sourceId,
                    parentId = parentId,
                    transferPeerId = peerId
                ),
                peer.copy(
                    id = peerId,
                    transferPeerId = sourceId
                )
            )
        }
    }
    return RepositoryTransaction(finalParent, splitParts = enrichedSplitParts)
}

/**
 * Atomically creates two split transactions that are linked by one or more transfer peers.
 * Used for inter-depot transfers.
 */
fun Repository.createDualSplitTransaction(
    parent1: Transaction,
    parts1: List<Pair<Transaction, Transaction?>>,
    parent2: Transaction,
    parts2: List<Pair<Transaction, Transaction?>>
): Pair<RepositoryTransaction, RepositoryTransaction> {
    require(parent1.isSplit && parent2.isSplit)
    val operations = ArrayList<ContentProviderOperation>()

    // Op 0: Parent 1
    operations.add(
        ContentProviderOperation.newInsert(TRANSACTIONS_URI).withValues(parent1.asContentValues())
            .build()
    )
    val p1Idx = 0

    // Op 1: Parent 2
    operations.add(
        ContentProviderOperation.newInsert(TRANSACTIONS_URI).withValues(parent2.asContentValues())
            .build()
    )
    val p2Idx = 1

    val processedUuids = mutableSetOf<String>()
    val partsInfo1 = mutableListOf<Triple<String, Int, Int?>>() // UUID, Op index, Peer Op index
    val partsInfo2 = mutableListOf<Triple<String, Int, Int?>>()

    parts1.forEach { (part, externalPeer) ->
        val otherSide = parts2.find { it.first.uuid == part.uuid }
        val offset = operations.size
        if (otherSide != null) {
            // Hub-to-Hub link
            operations.addAll(
                getTransferOperations(
                    source = part,
                    destination = otherSide.first,
                    offset = offset,
                    parentBackRefIndex = p1Idx,
                    peerParentBackRefIndex = p2Idx
                )
            )
            partsInfo1.add(Triple(part.uuid, offset, offset + 1))
            partsInfo2.add(Triple(part.uuid, offset + 1, offset))
            processedUuids.add(part.uuid)
        } else if (externalPeer != null) {
            // Internal link (Spoke)
            operations.addAll(
                getTransferOperations(
                    source = part,
                    destination = externalPeer,
                    offset = offset,
                    parentBackRefIndex = p1Idx
                )
            )
            partsInfo1.add(Triple(part.uuid, offset, offset + 1))
        } else {
            // Regular part
            operations.add(
                ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                    .withValues(part.asContentValues())
                    .withValueBackReference(KEY_PARENTID, p1Idx)
                    .build()
            )
            partsInfo1.add(Triple(part.uuid, offset, null))
        }
    }

    parts2.forEach { (part, externalPeer) ->
        if (processedUuids.contains(part.uuid)) return@forEach

        val offset = operations.size
        if (externalPeer != null) {
            // Internal link (Spoke)
            operations.addAll(
                getTransferOperations(
                    source = part,
                    destination = externalPeer,
                    offset = offset,
                    parentBackRefIndex = p2Idx
                )
            )
            partsInfo2.add(Triple(part.uuid, offset, offset + 1))
        } else {
            // Regular part
            operations.add(
                ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                    .withValues(part.asContentValues())
                    .withValueBackReference(KEY_PARENTID, p2Idx)
                    .build()
            )
            partsInfo2.add(Triple(part.uuid, offset, null))
        }
    }

    val results = contentResolver.applyBatch(AUTHORITY, operations)

    val p1Id = ContentUris.parseId(results[p1Idx].uri!!)
    val p2Id = ContentUris.parseId(results[p2Idx].uri!!)

    val enrichedParts1 = partsInfo1.map { (uuid, opIdx, peerOpIdx) ->
        val id = ContentUris.parseId(results[opIdx].uri!!)
        val peer = peerOpIdx?.let {
            val peerId = ContentUris.parseId(results[it].uri!!)
            val originalPair = parts1.find { it.first.uuid == uuid }
            val peerBase = originalPair?.second ?: parts2.find { it.first.uuid == uuid }!!.first
            peerBase.copy(id = peerId, transferPeerId = id)
        }
        RepositoryTransaction(
            parts1.find { it.first.uuid == uuid }!!.first.copy(
                id = id,
                parentId = p1Id,
                transferPeerId = peer?.id
            ),
            peer
        )
    }

    val enrichedParts2 = partsInfo2.map { (uuid, opIdx, peerOpIdx) ->
        val id = ContentUris.parseId(results[opIdx].uri!!)
        val peer = peerOpIdx?.let {
            val peerId = ContentUris.parseId(results[it].uri!!)
            val originalPair = parts2.find { it.first.uuid == uuid }
            val peerBase = originalPair?.second ?: parts1.find { it.first.uuid == uuid }!!.first
            peerBase.copy(id = peerId, transferPeerId = id)
        }
        RepositoryTransaction(
            parts2.find { it.first.uuid == uuid }!!.first.copy(
                id = id,
                parentId = p2Id,
                transferPeerId = peer?.id
            ),
            peer
        )
    }

    return RepositoryTransaction(parent1.copy(id = p1Id), splitParts = enrichedParts1) to
        RepositoryTransaction(parent2.copy(id = p2Id), splitParts = enrichedParts2)
}

fun Repository.updateDualSplitTransaction(
    repoTrans1: RepositoryTransaction,
    repoTrans2: RepositoryTransaction
): Array<ContentProviderResult> {
    val operations = ArrayList<ContentProviderOperation>()
    val processedPeerIds = mutableSetOf<Long>()
    val peerBackRefs = mutableMapOf<String, Int>()

    fun addOps(repoTrans: RepositoryTransaction) {
        val parent = repoTrans.data
        val splitParts = repoTrans.splitParts!!

        val parentBackRefIdx: Int?
        if (parent.id != 0L) {
            parentBackRefIdx = null
            // Handle Deletions (similar to updateSplitTransaction)
            val keepIds = splitParts.mapNotNull { if (it.id != 0L) it.id else null }
            val placeholders = List(keepIds.size) { "?" }.joinToString(",")
            val deleteSubquery =
                "SELECT $KEY_ROWID FROM $TABLE_TRANSACTIONS WHERE $KEY_PARENTID = ? AND $KEY_ROWID NOT IN ($placeholders)"
            val selection =
                "$KEY_ROWID IN ($deleteSubquery) OR $KEY_TRANSFER_PEER IN ($deleteSubquery)"
            val baseArgs = arrayOf(parent.id.toString())
            val keepArgs = keepIds.map { it.toString() }.toTypedArray()
            operations.add(
                ContentProviderOperation.newDelete(TRANSACTIONS_URI)
                    .withSelection(selection, baseArgs + keepArgs + baseArgs + keepArgs).build()
            )

            // Update Parent
            operations.add(
                ContentProviderOperation.newUpdate(
                    ContentUris.withAppendedId(
                        TRANSACTIONS_URI,
                        parent.id
                    )
                )
                    .withValues(parent.asContentValues(false)).build()
            )
        } else {
            parentBackRefIdx = operations.size
            operations.add(
                ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                    .withValues(parent.asContentValues()).build()
            )
        }

        for (transaction in splitParts) {
            if (transaction.id == 0L) {
                val values = transaction.data.asContentValues()
                if (parentBackRefIdx == null) {
                    values.put(KEY_PARENTID, parent.id)
                }

                val builder = ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                    .withValues(values)

                if (parentBackRefIdx != null) {
                    builder.withValueBackReference(KEY_PARENTID, parentBackRefIdx)
                }

                val uuid = transaction.data.uuid
                if (peerBackRefs.containsKey(uuid)) {
                    builder.withValueBackReference(KEY_TRANSFER_PEER, peerBackRefs[uuid]!!)
                } else if (transaction.transferPeer?.id != null &&
                    transaction.transferPeer.id != 0L
                ) {
                    builder.withValue(KEY_TRANSFER_PEER, transaction.transferPeer.id)
                }

                peerBackRefs[uuid] = operations.size
                operations.add(builder.build())
            } else {
                val values = transaction.data.asContentValues(false)
                if (parentBackRefIdx == null) {
                    values.put(KEY_PARENTID, parent.id)
                }
                val builder = ContentProviderOperation.newUpdate(
                    ContentUris.withAppendedId(TRANSACTIONS_URI, transaction.id)
                )
                    .withValues(values)
                if (parentBackRefIdx != null) {
                    builder.withValueBackReference(KEY_PARENTID, parentBackRefIdx)
                }
                operations.add(builder.build())

                transaction.transferPeer?.let { peer ->
                    if (peer.id != 0L && !processedPeerIds.contains(peer.id)) {
                        operations.add(
                            ContentProviderOperation.newUpdate(
                                ContentUris.withAppendedId(TRANSACTIONS_URI, peer.id)
                            )
                                .withValues(peer.asContentValues(false)).build()
                        )
                        processedPeerIds.add(peer.id)
                    }
                }
            }
        }
    }

    addOps(repoTrans1)
    addOps(repoTrans2)

    return contentResolver.applyBatch(AUTHORITY, operations)
}

fun Repository.updateSplitTransaction(
    repositoryTransaction: RepositoryTransaction,
    operationsIn: ArrayList<ContentProviderOperation>? = null
): Array<ContentProviderResult> {
    // --- Validation ---
    val parentTransaction = repositoryTransaction.data
    require(parentTransaction.isSplit) { "Parent transaction must be a split." }
    val splitParts = repositoryTransaction.splitParts!!
    require(
        splitParts.sumOf {
            it.data.amount
        } == parentTransaction.amount
    ) { "Sum of splits must equal parent amount." }
    require(splitParts.all { it.data.date == parentTransaction.date }) {
        "Split transactions date must match parent date."
    }
    require(
        splitParts.all {
            it.data.accountId == parentTransaction.accountId
        }
    ) { "All splits must be in the same account." }

    val operations = operationsIn ?: ArrayList()

    // --- 1. Handle Deletions ---
    // Get IDs of parts that have a non-zero ID (i.e., they already exist in the DB).
    val keepIds = splitParts.mapNotNull { if (it.id != 0L) it.id else null }
    val placeholders = List(keepIds.size) { "?" }.joinToString(",")

    val deleteSubquery =
        "SELECT $KEY_ROWID FROM $TABLE_TRANSACTIONS WHERE $KEY_PARENTID = ? AND $KEY_ROWID NOT IN ($placeholders)"

    val selection = "$KEY_ROWID IN ($deleteSubquery) OR $KEY_TRANSFER_PEER IN ($deleteSubquery)"

    // The selection arguments need to be duplicated because the subquery appears twice.
    val baseArgs = arrayOf(parentTransaction.id.toString())
    val keepArgs = keepIds.map { it.toString() }.toTypedArray()
    val selectionArgs = baseArgs + keepArgs + baseArgs + keepArgs

    operations.add(
        ContentProviderOperation.newDelete(TRANSACTIONS_URI)
            .withSelection(selection, selectionArgs)
            .build()
    )

    // --- 2. Update Parent Transaction ---
    operations.add(
        ContentProviderOperation.newUpdate(
            ContentUris.withAppendedId(TRANSACTIONS_URI, parentTransaction.id)
        )
            .withValues(parentTransaction.asContentValues(false))
            .build()
    )

    for (transaction in splitParts) {
        if (transaction.id == 0L) {
            if (transaction.isTransfer) {
                operations.addAll(
                    getTransferOperations(
                        source = transaction.data,
                        destination = transaction.transferPeer!!,
                        offset = operations.size,
                        parentId = parentTransaction.id
                    )
                )
            } else {
                operations.add(
                    ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                        .withValues(
                            transaction.data.asContentValues()
                                .apply {
                                    put(KEY_PARENTID, parentTransaction.id)
                                }
                        )
                        .build()
                )
            }
        } else {
            val values = transaction.data.asContentValues(false)
            values.put(KEY_PARENTID, parentTransaction.id)
            operations.add(
                ContentProviderOperation.newUpdate(
                    ContentUris.withAppendedId(TRANSACTIONS_URI, transaction.id)
                )
                    .withValues(values).build()
            )
            transaction.transferPeer?.let {
                operations.add(
                    ContentProviderOperation.newUpdate(
                        ContentUris.withAppendedId(TRANSACTIONS_URI, it.id)
                    )
                        .withValues(it.asContentValues(false)).build()
                )
            }
        }
    }

    return contentResolver.applyBatch(AUTHORITY, operations)
}

suspend fun Repository.loadTransactions(
    accountId: Long,
    limit: Int? = 200,
    withTags: Boolean = false
): List<Transaction> {
    val filter = FilterPersistence(
        dataStore = dataStore,
        prefKey = MyExpensesViewModel.prefNameForCriteria(accountId)
    ).getValue()?.let {
        it.getSelectionForParents() to it.getSelectionArgs(false)
    }
    //noinspection Recycle
    return contentResolver.query(
        uriBuilderForTransactionList(accountId = accountId)
            .build()
            .let { if (limit != null) it.withLimit(limit) else it },
        Transaction.projection.let { if (withTags) it + KEY_TAGLIST else it },
        "$KEY_PARENTID IS NULL" + (filter?.first?.takeIf { it != "" }?.let { " AND $it" } ?: ""),
        filter?.second,
        null
    )!!.useAndMapToList { cursor -> Transaction.fromCursor(cursor) }
}

fun Repository.loadTransaction(
    transactionId: Long,
    withTransfer: Boolean = true,
    withTags: Boolean = false,
    extended: Boolean = false
): RepositoryTransaction = contentResolver.query(
    ContentUris.withAppendedId(if (extended) EXTENDED_URI else TRANSACTIONS_URI, transactionId),
    if (extended) Transaction.projectionExtended else Transaction.projection,
    null,
    null,
    null
)!!.use { cursor ->
    if (cursor.moveToFirst()) {
        Transaction.fromCursor(cursor).let {
            RepositoryTransaction(
                data = it,
                transferPeer = if (withTransfer && it.transferPeerId != null) {
                    loadTransaction(
                        it.transferPeerId,
                        false
                    ).data
                } else {
                    null
                },
                splitParts = if (it.isSplit) {
                    loadSplitParts(it.id).map { split ->
                        RepositoryTransaction(
                            split,
                            transferPeer = if (withTransfer &&
                                split.transferPeerId != null
                            ) {
                                loadTransaction(
                                    split.transferPeerId,
                                    false
                                ).data
                            } else {
                                null
                            },
                            tags = if (withTags) loadTagsForTransaction(split.id) else null
                        )
                    }
                } else {
                    null
                },
                tags = if (withTags) loadTagsForTransaction(transactionId) else null
            )
        }
    } else {
        throw IllegalArgumentException("Transaction not found")
    }
}

fun Repository.loadSplitParts(transactionId: Long): List<Transaction> =
    contentResolver.query(
        TRANSACTIONS_URI.buildUpon().appendQueryParameter(
            KEY_PARENTID,
            transactionId.toString()
        ).build(),
        Transaction.projection,
        null,
        null,
        null
    )!!.useAndMapToList {
        Transaction.fromCursor(it)
    }

fun Repository.findSiblingParentId(parentId: Long): Long? {
    val parts = loadSplitParts(parentId)
    // Find a part that is a transfer to another split transaction
    for (part in parts) {
        if (part.transferPeerId != null) {
            val peer = loadTransaction(part.transferPeerId).data
            if (peer.parentId != null) {
                return peer.parentId
            }
        }
    }
    return null
}

@VisibleForTesting
fun Repository.transactionExists(transactionId: Long) = contentResolver.query(
    ContentUris.withAppendedId(TRANSACTIONS_URI, transactionId),
    null,
    null,
    null,
    null
)!!.use {
    it.count == 1
}

fun Repository.getTransactionSum(account: DataBaseAccount, filter: Criterion? = null) =
    getTransactionSum(account.id, account.currency, filter)

fun Repository.getTransactionSum(
    id: Long,
    currency: String? = null,
    filter: Criterion? = null
): Long {
    var selection =
        "$KEY_ACCOUNTID = ? AND $WHERE_NOT_SPLIT_PART AND $WHERE_NOT_VOID"
    var selectionArgs: Array<String>? = arrayOf(id.toString())
    if (filter != null) {
        selection += " AND " + filter.getSelectionForParents(forExport = true)
        selectionArgs = joinArrays(selectionArgs, filter.getSelectionArgs(false))
    }
    return contentResolver.query(
        uriBuilderForTransactionList(id, currency, extended = false).build(),
        arrayOf("${DbUtils.aggregateFunction(prefHandler)}($KEY_AMOUNT)"),
        selection,
        selectionArgs,
        null
    )!!.use {
        it.moveToFirst()
        it.getLong(0)
    }
}

fun Repository.archive(
    accountId: Long,
    range: Pair<LocalDate, LocalDate>
) = contentResolver.call(
    TransactionProvider.DUAL_URI,
    METHOD_ARCHIVE,
    null,
    Bundle().apply {
        putLong(KEY_ACCOUNTID, accountId)
        putSerializable(KEY_START, range.first)
        putSerializable(KEY_END, range.second)
    }
)!!.getLong(KEY_TRANSACTIONID)

fun Repository.unarchive(id: Long) {
    val ops = ArrayList<ContentProviderOperation>().apply {
        add(
            ContentProviderOperation.newAssertQuery(
                ContentUris.withAppendedId(TRANSACTIONS_URI, id)
            )
                .withSelection("$KEY_STATUS = $STATUS_ARCHIVE", null)
                .withExpectedCount(1).build()
        )
        add(
            ContentProviderOperation.newUpdate(
                TRANSACTIONS_URI.buildUpon().appendPath(URI_SEGMENT_UNARCHIVE).build()
            )
                .withValue(KEY_ROWID, id)
                .build()
        )
    }
    val result = contentResolver.applyBatch(AUTHORITY, ops)
    val affectedRows = result[1].count
    if (affectedRows != 1) {
        CrashHandler.report(Exception("Unarchive returned $affectedRows affected rows"))
    }
}

fun Repository.canBeArchived(
    accountId: Long,
    range: Pair<LocalDate, LocalDate>
) = BundleCompat.getParcelable(
    contentResolver.call(
        TransactionProvider.DUAL_URI,
        METHOD_CAN_BE_ARCHIVED,
        null,
        Bundle().apply {
            putLong(KEY_ACCOUNTID, accountId)
            putSerializable(KEY_START, range.first)
            putSerializable(KEY_END, range.second)
        }
    )!!,
    KEY_RESULT,
    ArchiveInfo::class.java
)!!

fun Repository.countTransactionsPerAccount(
    accountId: Long
) = count(
    TRANSACTIONS_URI,
    "$KEY_ACCOUNTID = ? AND $KEY_PARENTID is null",
    arrayOf(accountId.toString())
)

fun ContentResolver.findByAccountAndUuid(accountId: Long, uuid: String) = findBySelection(
    "$KEY_UUID = ? AND $KEY_ACCOUNTID = ?",
    arrayOf(uuid, accountId.toString()),
    KEY_ROWID
)

fun Repository.getPayeeForTransaction(id: Long) = contentResolver.findBySelection(
    "$KEY_ROWID = ?",
    arrayOf(id.toString()),
    KEY_PAYEEID
)

private fun ContentResolver.findBySelection(
    selection: String,
    selectionArgs: Array<String>,
    column: String
) =
    query(
        TRANSACTIONS_URI
            .buildUpon()
            .appendQueryParameter(QUERY_PARAMETER_INCLUDE_ALL, "1")
            .build(),
        arrayOf(column),
        selection,
        selectionArgs,
        null
    )?.use {
        if (it.moveToFirst()) it.getLong(0) else null
    } ?: -1

fun Repository.calculateSplitSummary(id: Long): List<Pair<String, String?>>? =
    contentResolver.query(
        TransactionProvider.CATEGORIES_URI.buildUpon()
            .appendQueryParameter(KEY_TRANSACTIONID, id.toString()).build(),
        arrayOf(KEY_LABEL, KEY_ICON),
        null,
        null,
        null
    )
        ?.useAndMapToList {
            it.getString(KEY_LABEL) to it.getStringOrNull(KEY_ICON)
        }?.takeIf { it.isNotEmpty() }

fun Repository.loadTrade(transactionId: Long): Trade? =
    loadTrades(listOf(transactionId)).firstOrNull()

fun Repository.loadTrades(
    transactionIds: List<Long>,
    sortOrder: Pair<String, SortDirection>? = null
): List<Trade> {
    if (transactionIds.isEmpty()) return emptyList()

    val parents = contentResolver.query(
        TRANSACTIONS_URI.buildUpon()
            .appendQueryParameter(KEY_TRANSACTIONID, transactionIds.joinToString()).build(),
        Transaction.projection,
        null,
        null,
        sortOrder?.takeIf { it.first == KEY_DATE }?.let {
            DataBaseAccount.sortOrder(it.first, it.second)
        }
    )!!.useAndMapToList { Transaction.fromCursor(it) }

    val splits = contentResolver.query(
        EXTENDED_URI.buildUpon().appendQueryParameter(KEY_PARENTID, transactionIds.joinToString())
            .build(),
        Transaction.projectionExtended,
        null,
        null,
        null
    )!!.useAndMapToList { Transaction.fromCursor(it) }

    val splitMap = splits.groupBy { it.parentId }

    return parents.mapNotNull { parent ->
        val parts = splitMap[parent.id] ?: return@mapNotNull null
        val parentCurrency = parent.currency ?: return@mapNotNull null

        var assetPart: Pair<Transaction, Transaction>?
        var cashPart: Pair<Transaction, Transaction>? = null
        var fundingPart: Pair<Transaction, Transaction?>

        val untransferredParts =
            parts.filter { it.transferPeerId == null && it.transferAccountId == null }
                .sortedBy { it.id }

        // Load all transfer peers once to identify roles
        val transferPeers = parts.filter { it.transferPeerId != null }
            .associateWith { loadTransaction(it.transferPeerId!!, false, extended = true).data }
            .toList()

        assetPart = transferPeers.find { it.second.portfolioRole == PORTFOLIO_ASSET }

        fundingPart = if (assetPart == null) {
            cashPart = transferPeers.find { it.second.portfolioRole == PORTFOLIO_CASH }
            transferPeers.find { it.second.portfolioRole == PORTFOLIO_NONE }
        } else {
            transferPeers.find { it.second.portfolioRole != PORTFOLIO_ASSET }
        } ?: ((untransferredParts.firstOrNull() ?: return@mapNotNull null) to null)

        // Identify additional cost parts (negative amount, no transfer account)
        val costParts =
            untransferredParts.filter {
                it != fundingPart.first && it.transferAccountId == null &&
                    it.amount < 0
            }
                .sortedBy { it.id }
        val additionalCosts = costParts.map { costPart ->
            CostLeg(
                amount = Money(currencyContext[parentCurrency], costPart.amount).absolute(),
                category = costPart.categoryId?.let { catId ->
                    CategoryRef(catId, costPart.categoryPath ?: "")
                }
            )
        }
        val totalFee = if (additionalCosts.isNotEmpty()) {
            additionalCosts.fold(
                Money(
                    currencyContext[parentCurrency],
                    0L
                )
            ) { acc, leg -> acc + leg.amount }
        } else {
            null
        }

        if (assetPart != null) {
            // --- Buy/Sell/Transfer Trade ---
            val peerTransaction = assetPart.second
            val quantity = Money(
                currencyContext[peerTransaction.currency!!],
                peerTransaction.amount
            ).absolute()

            val isTransfer = fundingPart.second?.portfolioRole == PORTFOLIO_CONTAINER

            val isIncoming = peerTransaction.amount > 0
            val tradeType = if (isTransfer) {
                TradeType.Transfer(isIncoming)
            } else {
                if (isIncoming) TradeType.AssetTrade.BUY else TradeType.AssetTrade.SELL
            }

            val principal =
                Money(currencyContext[parentCurrency], assetPart.first.amount).absolute()
            val price = if (quantity.amountMajor > BigDecimal.ZERO) {
                principal.amountMajor.divide(quantity.amountMajor, 8, RoundingMode.HALF_UP)
            } else {
                BigDecimal.ZERO
            }

            Trade(
                id = parent.id,
                type = tradeType,
                date = epoch2ZonedDateTime(parent.date),
                quantity = quantity,
                principal = principal,
                fee = totalFee,
                additionalCosts = additionalCosts,
                assetSymbol = peerTransaction.currency,
                comment = parent.comment,
                price = price,
                peerAccount = fundingPart.second?.let { it.accountId to it.accountLabel!! },
                currency = parentCurrency,
                portfolioId = parent.accountId
            )
        } else if (cashPart != null) {
            // --- Cash Movement (Deposit/Withdrawal) ---
            val isDeposit = cashPart.first.amount < 0
            val tradeType =
                if (isDeposit) TradeType.CashMovement.DEPOSIT else TradeType.CashMovement.WITHDRAW

            val principal =
                Money(currencyContext[parentCurrency], cashPart.first.amount).absolute()

            Trade(
                id = parent.id,
                type = tradeType,
                date = epoch2ZonedDateTime(parent.date),
                quantity = principal,
                principal = principal,
                fee = totalFee,
                additionalCosts = additionalCosts,
                assetSymbol = parentCurrency,
                comment = parent.comment,
                price = BigDecimal.ONE,
                peerAccount = fundingPart.second?.let { it.accountId to it.accountLabel!! },
                currency = parentCurrency,
                portfolioId = parent.accountId
            )
        } else {
            null
        }
    }.let { trades ->
        if (sortOrder?.first == KEY_AMOUNT) {
            if (sortOrder.second == SortDirection.DESC) {
                trades.sortedByDescending { it.principal.amountMinor.absoluteValue }
            } else {
                trades.sortedBy { it.principal.amountMinor.absoluteValue }
            }
        } else {
            trades
        }
    }
}

fun Repository.insertTransaction(
    accountId: Long,
    amount: Long,
    parentId: Long? = null,
    categoryId: Long? = null,
    crStatus: CrStatus = CrStatus.UNRECONCILED,
    date: LocalDateTime = LocalDateTime.now(),
    equivalentAmount: Long? = null,
    originalAmount: Long? = null,
    originalCurrency: String? = null,
    payeeId: Long? = null,
    comment: String? = null,
    methodId: Long? = null,
    referenceNumber: String? = null,
    debtId: Long? = null
): RepositoryTransaction = createTransaction(
    Transaction(
        accountId = accountId,
        amount = amount,
        categoryId = categoryId,
        crStatus = crStatus,
        parentId = parentId,
        date = date.toEpoch(),
        equivalentAmount = equivalentAmount,
        payeeId = payeeId,
        originalAmount = originalAmount,
        originalCurrency = originalCurrency,
        comment = comment,
        methodId = methodId,
        referenceNumber = referenceNumber,
        debtId = debtId,
        uuid = generateUuid()
    )
)

fun Repository.insertTransfer(
    accountId: Long,
    transferAccountId: Long,
    amount: Long,
    transferAmount: Long = -amount,
    parentId: Long? = null,
    categoryId: Long? = prefHandler.defaultTransferCategory,
    crStatus: CrStatus = CrStatus.UNRECONCILED,
    date: LocalDateTime = LocalDateTime.now(),
    payeeId: Long? = null,
    comment: String? = null,
    uuid: String = generateUuid()
): RepositoryTransaction = createTransfer(
    Transaction(
        accountId = accountId,
        transferAccountId = transferAccountId,
        amount = amount,
        categoryId = categoryId,
        crStatus = crStatus,
        parentId = parentId,
        date = date.toEpoch(),
        payeeId = payeeId,
        comment = comment,
        uuid = uuid
    ),
    Transaction(
        accountId = transferAccountId,
        transferAccountId = accountId,
        amount = transferAmount,
        categoryId = categoryId,
        crStatus = crStatus,
        parentId = parentId,
        date = date.toEpoch(),
        payeeId = payeeId,
        comment = comment,
        uuid = uuid
    )
)

/**
 * Generates the three ContentProviderOperations needed to atomically create a linked transfer.
 *
 * @param source The outgoing part of the transfer.
 * @param destination The incoming part of the transfer.
 * @param offset The starting index where these operations will be placed in the final batch list.
 * @param parentBackRefIndex If the transfer is part of a split, this is the back-reference index to the parent transaction.
 * @param parentId The ID of the parent transaction, if already known.
 * @param peerParentBackRefIndex If the peer transaction is part of a split, this is the back-reference index to its parent.
 * @param peerParentId The ID of the peer's parent transaction, if already known.
 * @return A list of three operations for creating the transfer.
 */
private fun getTransferOperations(
    source: Transaction,
    destination: Transaction,
    offset: Int,
    parentBackRefIndex: Int? = null,
    parentId: Long? = null,
    peerParentBackRefIndex: Int? = null,
    peerParentId: Long? = null
): List<ContentProviderOperation> {
    // The builder for the source transaction, which may or may not be linked to a parent.
    require(
        source.transferAccountId == destination.accountId &&
            source.accountId == destination.transferAccountId
    ) { "Account IDs must match." }
    require(source.date == destination.date)

    return listOf(
        // Operation at index (offset + 0): Insert the source transaction.
        ContentProviderOperation.newInsert(TRANSACTIONS_URI)
            .withValues(source.asContentValues())
            .apply {
                if (parentBackRefIndex != null) {
                    withValueBackReference(KEY_PARENTID, parentBackRefIndex)
                }
                if (parentId != null) {
                    withValue(KEY_PARENTID, parentId)
                }
            }.build(),

        // Operation at index (offset + 1): Insert the destination, linking to the source.
        ContentProviderOperation.newInsert(TRANSACTIONS_URI)
            .withValues(destination.asContentValues())
            .withValueBackReference(KEY_TRANSFER_PEER, offset)
            .apply {
                if (peerParentBackRefIndex != null) {
                    withValueBackReference(KEY_PARENTID, peerParentBackRefIndex)
                }
                if (peerParentId != null) {
                    withValue(KEY_PARENTID, peerParentId)
                }
            }
            .build()

        // the source is updated by trigger TRANSFER_PEER_TRIGGER
    )
}

fun Repository.undeleteTransaction(id: Long): Int {
    val uri = ContentUris.appendId(TRANSACTIONS_URI.buildUpon(), id)
        .appendPath(TransactionProvider.URI_SEGMENT_UNDELETE)
        .build()
    return contentResolver.update(uri, null, null, null)
}

fun Repository.groupToSplitTransaction(ids: LongArray): Result<Boolean> {
    val count = ids.size
    val projection = arrayOf(
        KEY_ACCOUNTID,
        KEY_CURRENCY,
        KEY_PAYEEID,
        KEY_CR_STATUS,
        "avg($KEY_DATE) AS $KEY_DATE",
        "sum($KEY_AMOUNT) AS $KEY_AMOUNT",
        "sum($KEY_EQUIVALENT_AMOUNT) AS $KEY_EQUIVALENT_AMOUNT"
    )

    val groupBy = String.format(
        Locale.ROOT,
        "%s, %s, %s, %s",
        "$VIEW_EXTENDED.$KEY_ACCOUNTID",
        "$VIEW_EXTENDED.$KEY_CURRENCY",
        KEY_PAYEEID,
        KEY_CR_STATUS
    )
    return contentResolver.query(
        EXTENDED_URI.buildUpon()
            .appendQueryParameter(KEY_TRANSACTIONID, ids.joinToString())
            .appendQueryParameter(QUERY_PARAMETER_GROUP_BY, groupBy)
            .appendQueryParameter(QUERY_PARAMETER_DISTINCT, "1")
            .build(),
        projection,
        null,
        null,
        null
    )!!.use { cursor ->

        when (cursor.count) {
            1 -> {
                cursor.moveToFirst()
                val accountId = cursor.getLong(KEY_ACCOUNTID)
                val currencyUnit = currencyContext[cursor.getString(KEY_CURRENCY)]
                val amount = Money(
                    currencyUnit,
                    cursor.getLong(KEY_AMOUNT)
                )
                val equivalentAmount = cursor.getLongOrNull(KEY_EQUIVALENT_AMOUNT)?.let {
                    Money(
                        currencyContext.homeCurrencyUnit,
                        it
                    )
                }
                val payeeId = cursor.getLongOrNull(KEY_PAYEEID)
                val date = cursor.getLong(KEY_DATE)
                val crStatus =
                    enumValueOrDefault(
                        cursor.getString(KEY_CR_STATUS),
                        CrStatus.UNRECONCILED
                    )
                val parent = Transaction(
                    accountId = accountId,
                    amount = amount.amountMinor,
                    categoryId = SPLIT_CATID,
                    date = date,
                    uuid = generateUuid(),
                    payeeId = payeeId,
                    crStatus = crStatus,
                    equivalentAmount = equivalentAmount?.amountMinor
                )
                val operations = ArrayList<ContentProviderOperation>()
                operations.add(
                    ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                        .withValues(parent.asContentValues())
                        .build()
                )
                val where = KEY_ROWID + " " + Operation.IN.getOp(count)
                val selectionArgs = ids.map { it.toString() }.toTypedArray()

                operations.add(
                    ContentProviderOperation.newUpdate(TRANSACTIONS_URI)
                        .withValues(
                            ContentValues().apply {
                                put(KEY_CR_STATUS, CrStatus.UNRECONCILED.name)
                                put(KEY_DATE, parent.date)
                                putNull(KEY_PAYEEID)
                            }
                        )
                        .withValueBackReference(KEY_PARENTID, 0)
                        .withSelection(where, selectionArgs)
                        .withExpectedCount(count)
                        .build()
                )
                contentResolver.applyBatch(AUTHORITY, operations)
                Result.success(true)
            }

            0 -> Result.failure(
                IllegalStateException(
                    "Transactions (${ids.joinToString()}) not found"
                ).also {
                    CrashHandler.report(it)
                }
            )

            else -> Result.success(false)
        }
    }
}

suspend fun Repository.checkSealedStatus(
    itemIds: List<Long>,
    withTransfer: Boolean
) = if (itemIds.isEmpty()) {
    CrashHandler.throwOrReport("Called with empty list")
    Result.success(
        SealedCheckResult(hasSealedAccount = false, hasSealedDebt = false)
    )
} else {
    performSealedCheck(
        selection = "$KEY_ROWID IN (${itemIds.joinToString(",") { "?" }})",
        args = itemIds.map { it.toString() }.toTypedArray(),
        withTransfer = withTransfer
    )
}

suspend fun Repository.checkSealedStatus(
    accountId: Long
) = performSealedCheck(
    selection = "$KEY_ACCOUNTID = ?",
    args = arrayOf(accountId.toString()),
    withTransfer = true
)

data class SealedCheckResult(
    val hasSealedAccount: Boolean,
    val hasSealedDebt: Boolean
)

private suspend fun Repository.performSealedCheck(
    selection: String,
    args: Array<String>,
    withTransfer: Boolean
): Result<SealedCheckResult> = withContext(Dispatchers.IO) {
    val projection = arrayOf(
        if (withTransfer) KEY_HAS_SEALED_ACCOUNT_WITH_TRANSFER else KEY_HAS_SEALED_ACCOUNT,
        KEY_HAS_SEALED_DEBT
    )
    try {
        contentResolver.query(
            TRANSACTIONS_URI.buildUpon().appendQueryParameter(QUERY_PARAMETER_INCLUDE_ALL, "1")
                .build(),
            projection,
            selection,
            args,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val hasSealedAccount = cursor.getBoolean(0)
                val hasSealedDebt = cursor.getBoolean(1)
                Result.success(
                    SealedCheckResult(
                        hasSealedAccount = hasSealedAccount,
                        hasSealedDebt = hasSealedDebt
                    )
                )
            } else {
                Result.failure(Exception("Cursor returned 0 rows"))
            }
        } ?: Result.failure(Exception("Cursor was null"))
    } catch (e: Exception) {
        CrashHandler.report(e)
        Result.failure(e)
    }
}

/**
 * @param itemIds list of split transaction IDs
 * @return Result containing a list of all transfer account IDs linked to the parts of those splits
 */
suspend fun Repository.checkTransferAccountOfSplitParts(
    itemIds: List<Long>
): Result<List<Long>> = withContext(Dispatchers.IO) {
    if (itemIds.isEmpty()) {
        return@withContext Result.success(emptyList())
    }

    val projection = arrayOf("DISTINCT $KEY_TRANSFER_ACCOUNT")
    val selection =
        "$KEY_TRANSFER_ACCOUNT IS NOT NULL AND $KEY_PARENTID IN (${
            itemIds.joinToString(",") {
                "?"
            }
        })"
    val args = itemIds.map { it.toString() }.toTypedArray()

    try {
        contentResolver.query(
            TRANSACTIONS_URI,
            projection,
            selection,
            args,
            null
        )?.use { cursor ->
            val ids = mutableListOf<Long>()
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
            Result.success(ids)
        }
            ?: Result.failure(
                Exception("Error while checking transfer account of split parts: Cursor null")
            )
    } catch (e: Exception) {
        CrashHandler.report(e)
        Result.failure(e)
    }
}
