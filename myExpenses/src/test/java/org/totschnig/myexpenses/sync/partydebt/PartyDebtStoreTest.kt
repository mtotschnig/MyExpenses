package org.totschnig.myexpenses.sync.partydebt

import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID
import org.junit.Assert.assertThrows
import org.junit.Test

internal class MemoryStore(
    private val files: MutableMap<String, ByteArray> = mutableMapOf(),
    private val path: String = "fixture"
) : PartyDebtStore {
    var tag = 0
    var writes = 0
    var beforePut: () -> Unit = {}
    var afterPut: () -> Unit = {}

    override fun read() = files[path]?.let { PartyDebtStore.Resource("\"$tag\"", it) }

    override fun write(expectedTag: String?, bytes: ByteArray): Boolean {
        writes++
        beforePut()
        if (expectedTag != read()?.etag) return false
        files[path] = bytes
        tag++
        afterPut()
        return true
    }
}

class PartyDebtStoreTest {
    private val base = example()
    private val files = mutableMapOf<String, ByteArray>()
    private val store = MemoryStore(files)
    private val changed = base.copy(debts = base.debts.map { it.copy(sealed = true) })

    @Test
    fun losingConsentAfterReadingTheRemoteFileAbortsTheWrite() {
        store.publish(null, base)
        assertThrows(IllegalStateException::class.java) {
            store.publish(base, changed) { error("Disabled") }
        }
        assertThat(store.writes).isEqualTo(1)
        assertThat(store.publish(base, base)).isEqualTo(base)
    }

    @Test
    fun concurrentCreationRefetchesAndMergesAgainstTheWinner() {
        val other = base.copy(
            documentUuid = UUID.randomUUID().toString(),
            parties = listOf(base.parties.first()),
            links = emptyList(),
            debts = emptyList()
        )
        store.beforePut = {
            store.beforePut = {}
            store.publish(null, other)
        }
        val saved = store.publish(null, base)
        assertThat(saved).isEqualTo(base.copy(documentUuid = other.documentUuid, revision = 2))
        assertThat(store.writes).isEqualTo(3)
        assertThat(store.publish(saved, saved)).isEqualTo(saved)
        assertThat(store.writes).isEqualTo(3)
    }

    @Test
    fun interleavedReplacementsRetainIndependentEdits() {
        store.publish(null, base)
        val renamed = base.copy(debts = base.debts.map { it.copy(label = "New") })
        store.beforePut = {
            store.beforePut = {}
            store.publish(base, renamed)
        }
        val saved = store.publish(base, changed)
        assertThat(saved.revision).isEqualTo(3L)
        assertThat(saved.debts).isEqualTo(renamed.debts.map { it.copy(sealed = true) })
        assertThat(store.publish(base, changed)).isEqualTo(saved)
        assertThat(store.writes).isEqualTo(4)
    }

    @Test
    fun concurrentConflictDoesNotOverwriteTheOtherWriter() {
        store.publish(null, base)
        val mine = base.copy(debts = base.debts.map { it.copy(amount = 1) })
        val other = base.copy(debts = base.debts.map { it.copy(amount = 2) })
        store.beforePut = {
            store.beforePut = {}
            store.publish(base, other)
        }
        assertThrows(SnapshotConflict::class.java) { store.publish(base, mine) }
        assertThat(store.publish(base, base)).isEqualTo(other.copy(revision = 2))
        assertThat(store.writes).isEqualTo(3)
    }

    @Test
    fun timeoutRequiresTheExactSavedSnapshot() {
        val timeout: () -> Unit = { throw SocketTimeoutException() }
        store.afterPut = timeout
        assertThat(store.publish(null, base)).isEqualTo(base)
        store.beforePut = timeout
        assertThrows(IOException::class.java) { store.publish(base, changed) }
        store.beforePut = {
            files["fixture"] = PartyDebtCodec.encode(base.copy(revision = 2))
            store.tag++
            timeout()
        }
        assertThrows(IOException::class.java) { store.publish(base, changed) }
        assertThat(store.writes).isEqualTo(3)
    }

    @Test
    fun missingReplacedOrMalformedDocumentsCannotBeRecreated() {
        assertThrows(SnapshotConflict::class.java) { store.publish(base, changed) }
        val replacement = base.copy(documentUuid = base.parties.first().uuid)
        files["fixture"] = PartyDebtCodec.encode(replacement)
        assertThrows(SnapshotConflict::class.java) { store.publish(base, changed) }
        files["fixture"] = "invalid".encodeToByteArray()
        assertThrows(IllegalArgumentException::class.java) { store.publish(base, changed) }
        assertThat(store.writes).isEqualTo(0)
    }

    @Test
    fun disappearanceDuringFirstJoinDoesNotTriggerAnotherCreate() {
        val other = base.copy(debts = emptyList(), links = emptyList())
        store.publish(null, other)
        store.beforePut = { files.clear() }
        assertThrows(SnapshotConflict::class.java) { store.publish(null, base) }
        assertThat(files).isEmpty()
        assertThat(store.writes).isEqualTo(2)
    }

    @Test
    fun replacementDuringFirstJoinDoesNotCopyEditsIntoADifferentDocument() {
        val other = base.copy(debts = emptyList(), links = emptyList())
        store.publish(null, other)
        val replacement = other.copy(documentUuid = UUID.randomUUID().toString())
        store.beforePut = {
            files["fixture"] = PartyDebtCodec.encode(replacement)
            store.tag++
        }
        val conflict = assertThrows(SnapshotConflict::class.java) { store.publish(null, base) }
        assertThat(conflict.reason).isEqualTo(ConflictReason.REPLACED_DOCUMENT)
        assertThat(store.writes).isEqualTo(2)
    }

    @Test
    fun contentionHasABoundedRetryBudget() {
        store.publish(null, base)
        store.beforePut = { store.tag++ }
        assertThrows(IOException::class.java) { store.publish(base, changed) }
        assertThat(store.writes).isEqualTo(4)
    }
}
