package org.totschnig.myexpenses.dialog

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.provider.PartyMatch
import org.totschnig.myexpenses.provider.SharingRecord
import org.totschnig.myexpenses.provider.SharingSettings
import org.totschnig.myexpenses.provider.SharingStatus
import org.totschnig.myexpenses.viewmodel.SharingBackend

@RunWith(AndroidJUnit4::class)
class PartyDebtSyncDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Application get() = ApplicationProvider.getApplicationContext()
    private val saves = mutableListOf<Set<String>?>()
    private val settings = SharingSettings(
        false,
        SharingStatus.OFF,
        null,
        1,
        listOf(
            SharingRecord("loan", "Loan", "owner", true),
            SharingRecord("owner", "Owner", null, false),
            SharingRecord("private", "Private", null, false)
        ),
        emptySet(),
        emptySet()
    )

    private fun show(options: SharingSettings, encrypted: Boolean = false) {
        val backend = SharingBackend("WebDAV", encrypted, options, null, "example.invalid", null)
        compose.setContent {
            Column {
                SharingOptions(backend, true, false, false, {}) { saves.add(it) }
            }
        }
    }

    private fun row(text: String) = compose.run {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        onNodeWithText(text)
    }

    @Test
    fun firstJoinShowsReadableWarningAndRequiresApprovalForOwnerAndLoan() {
        show(settings)
        compose.onNodeWithText(context.getString(R.string.sharing_readable)).assertExists()
        val loan = context.getString(R.string.sharing_debt, "Loan", "Owner")
        row(loan).assertIsOff().performClick()
        row(context.getString(R.string.sharing_party, "Owner")).assertIsOn().assertIsNotEnabled()
        row(context.getString(R.string.sharing_party, "Private")).assertIsOff()
        assertThat(saves).isEmpty()
        compose.onNodeWithText(context.getString(R.string.sharing_enable)).performClick()
        assertThat(saves.single()).containsExactly("owner", "loan")
    }

    @Test
    fun encryptedBackendShowsRecoveryAndAllowsRetryOrOptOut() {
        show(settings.copy(enabled = true, status = SharingStatus.INCOMPLETE), encrypted = true)
        compose.onNodeWithText(context.getString(R.string.sharing_encrypted)).assertExists()
        compose.onNodeWithText(context.getString(R.string.sharing_incomplete)).assertExists()
        compose.onNodeWithText(context.getString(R.string.sharing_retry)).performClick()
        compose.onNodeWithText(context.getString(R.string.sharing_disable)).performClick()
        assertThat(saves).containsExactly(emptySet<String>(), null).inOrder()
    }

    @Test
    fun matchingARecordRequiresExplicitConfirmation() {
        val match = PartyMatch("document", "owner", "remote", "Owner", "Club")
        val options = settings.copy(
            enabled = true,
            status = SharingStatus.IDENTITY,
            matches = setOf(match)
        )
        show(options)
        val save = compose.onNodeWithText(context.getString(R.string.sharing_retry))
        save.assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.sharing_confirm_matches)).performClick()
        save.performClick()
        assertThat(saves).hasSize(1)
    }

    @Test
    fun noLinkedAccountsCannotEnableSharing() {
        show(settings.copy(linkedAccounts = 0))
        compose.onNodeWithText(context.getString(R.string.sharing_enable)).assertIsNotEnabled()
    }
}
