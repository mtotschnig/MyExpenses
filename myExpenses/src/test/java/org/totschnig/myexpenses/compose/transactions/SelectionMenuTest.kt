package org.totschnig.myexpenses.compose.transactions

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.totschnig.myexpenses.compose.IMenuEntry
import org.totschnig.myexpenses.compose.SubMenuEntry
import org.totschnig.myexpenses.model.AccountFlag
import org.totschnig.myexpenses.model.AccountGrouping
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.viewmodel.MyExpensesViewModel.SelectionInfo
import org.totschnig.myexpenses.viewmodel.data.AggregateAccount
import org.totschnig.myexpenses.viewmodel.data.BaseAccount
import org.totschnig.myexpenses.viewmodel.data.FullAccount

class SelectionMenuTest {

    private val bankAccount = FullAccount(
        id = 1L,
        label = "Bank",
        currencyUnit = CurrencyUnit.DebugInstance,
        type = AccountType.BANK
    )

    private val cashAccount = FullAccount(
        id = 2L,
        label = "Cash",
        currencyUnit = CurrencyUnit.DebugInstance,
        type = AccountType.CASH
    )

    private val portfolioAccount = FullAccount(
        id = 3L,
        label = "Portfolio",
        currencyUnit = CurrencyUnit.DebugInstance,
        type = AccountType.BANK,
        portfolioRole = PORTFOLIO_CONTAINER
    )

    private val sealedBankAccount = bankAccount.copy(sealed = true)

    private val aggregateAccount = AggregateAccount(
        currencyUnit = CurrencyUnit.DebugInstance,
        type = AccountType.BANK,
        flag = AccountFlag.DEFAULT,
        isSingleCurrency = true,
        accountGrouping = AccountGrouping.CURRENCY
    )

    private fun selectionInfo(
        id: Long,
        crStatus: CrStatus = CrStatus.UNRECONCILED,
        transferAccount: Long? = null,
        isSplit: Boolean = false,
        isPortfolio: Boolean = false,
        currency: String = CurrencyUnit.DebugInstance.code,
        isSameCurrency: Boolean = true,
        amountMinor: Long = -100L,
        isTransferPeerRemappable: Boolean = true
    ) = SelectionInfo(
        id = id,
        accountId = 1L,
        amount = Money(CurrencyUnit.DebugInstance, amountMinor),
        transferAccount = transferAccount,
        isSplit = isSplit,
        crStatus = crStatus,
        accountType = 1L,
        isPortfolio = isPortfolio,
        currency = currency,
        isSameCurrency = isSameCurrency,
        isTransferPeerRemappable = isTransferPeerRemappable
    )

    private fun commands(
        selection: List<SelectionInfo>,
        account: BaseAccount = bankAccount,
        accountCount: Int = 2,
        canLink: Boolean = false
    ): List<String?> = selectionMenu(
        selectionState = selection,
        currentAccount = account,
        accountCount = accountCount,
        canLinkSelection = { canLink },
        onAction = {}
    ).map(IMenuEntry::command)

    private fun remapCommands(
        selection: List<SelectionInfo>,
        account: BaseAccount = bankAccount,
        accountCount: Int = 2
    ): List<String?> = selectionMenu(
        selectionState = selection,
        currentAccount = account,
        accountCount = accountCount,
        canLinkSelection = { false },
        onAction = {}
    ).filterIsInstance<SubMenuEntry>()
        .single { it.command == SelectionAction.REMAP_TEST_TAG }
        .subMenu
        .map(IMenuEntry::command)

    @Test
    fun allUnreconciledShowsOnlyMarkCleared() {
        val cmds = commands(
            listOf(
                selectionInfo(1L, CrStatus.UNRECONCILED),
                selectionInfo(2L, CrStatus.UNRECONCILED)
            )
        )
        assertThat(cmds).contains(SelectionAction.MarkCleared.testTag)
        assertThat(cmds).doesNotContain(SelectionAction.MarkUnreconciled.testTag)
    }

    @Test
    fun allClearedShowsOnlyMarkUnreconciled() {
        val cmds = commands(
            listOf(
                selectionInfo(1L, CrStatus.CLEARED),
                selectionInfo(2L, CrStatus.CLEARED)
            )
        )
        assertThat(cmds).doesNotContain(SelectionAction.MarkCleared.testTag)
        assertThat(cmds).contains(SelectionAction.MarkUnreconciled.testTag)
    }

    @Test
    fun mixedUnreconciledAndClearedShowsBoth() {
        val cmds = commands(
            listOf(
                selectionInfo(1L, CrStatus.UNRECONCILED),
                selectionInfo(2L, CrStatus.CLEARED)
            )
        )
        assertThat(cmds).contains(SelectionAction.MarkCleared.testTag)
        assertThat(cmds).contains(SelectionAction.MarkUnreconciled.testTag)
    }

    @Test
    fun reconciledOrVoidInSelectionHidesBothStatusActions() {
        val withReconciled = commands(
            listOf(
                selectionInfo(1L, CrStatus.UNRECONCILED),
                selectionInfo(2L, CrStatus.RECONCILED)
            )
        )
        assertThat(withReconciled).doesNotContain(SelectionAction.MarkCleared.testTag)
        assertThat(withReconciled).doesNotContain(SelectionAction.MarkUnreconciled.testTag)

        val withVoid = commands(
            listOf(
                selectionInfo(1L, CrStatus.CLEARED),
                selectionInfo(2L, CrStatus.VOID)
            )
        )
        assertThat(withVoid).doesNotContain(SelectionAction.MarkCleared.testTag)
        assertThat(withVoid).doesNotContain(SelectionAction.MarkUnreconciled.testTag)
        assertThat(withVoid).contains(SelectionAction.UnDelete.testTag)
        assertThat(withVoid).doesNotContain(SelectionAction.Split.testTag)
    }

    @Test
    fun statusActionsHiddenForCashAggregateSealedAndPortfolioAccounts() {
        val selection = listOf(selectionInfo(1L, CrStatus.UNRECONCILED))
        for (account in listOf(
            cashAccount,
            aggregateAccount,
            sealedBankAccount,
            portfolioAccount
        )) {
            val cmds = commands(selection, account = account)
            assertThat(cmds).doesNotContain(SelectionAction.MarkCleared.testTag)
            assertThat(cmds).doesNotContain(SelectionAction.MarkUnreconciled.testTag)
        }
    }

    private fun assertRemapAmount(
        vararg selection: SelectionInfo,
        account: BaseAccount = bankAccount,
        visible: Boolean
    ) {
        val commands = remapCommands(selection.toList(), account = account)
        if (visible) {
            assertThat(commands).contains(SelectionAction.RemapAmount.testTag)
        } else {
            assertThat(commands).doesNotContain(SelectionAction.RemapAmount.testTag)
        }
    }

    @Test
    fun remapSubmenuRespectsSelectionAndAccountCount() {
        assertThat(remapCommands(listOf(selectionInfo(1L)), accountCount = 2)).containsExactly(
            SelectionAction.RemapCategory.testTag,
            SelectionAction.RemapPayee.testTag,
            SelectionAction.RemapMethod.testTag,
            SelectionAction.RemapAccount.testTag,
            SelectionAction.RemapDate.testTag,
            SelectionAction.RemapAmount.testTag
        ).inOrder()

        assertThat(remapCommands(listOf(selectionInfo(1L)), accountCount = 1))
            .doesNotContain(SelectionAction.RemapAccount.testTag)

        val splitRemap = remapCommands(listOf(selectionInfo(1L, isSplit = true)))
        assertThat(splitRemap).doesNotContain(SelectionAction.RemapCategory.testTag)
        assertThat(splitRemap).doesNotContain(SelectionAction.RemapAmount.testTag)

        val tradeRemap = remapCommands(listOf(selectionInfo(1L, isPortfolio = true)))
        assertThat(tradeRemap).doesNotContain(SelectionAction.RemapAmount.testTag)

        val sameCurrencyTransferRemap = remapCommands(
            listOf(selectionInfo(1L, transferAccount = 2L, isSameCurrency = true))
        )
        assertThat(sameCurrencyTransferRemap).doesNotContain(SelectionAction.RemapPayee.testTag)
        assertThat(sameCurrencyTransferRemap).doesNotContain(SelectionAction.RemapMethod.testTag)
        assertThat(sameCurrencyTransferRemap).contains(SelectionAction.RemapCategory.testTag)
        assertThat(sameCurrencyTransferRemap).contains(SelectionAction.RemapAmount.testTag)
    }

    @Test
    fun remapAmountRespectsTransferCurrencyAndSignRules() {
        assertRemapAmount(
            selectionInfo(1L, transferAccount = 2L, isSameCurrency = false),
            visible = false
        )
        assertRemapAmount(
            selectionInfo(1L, transferAccount = 2L, isTransferPeerRemappable = false),
            visible = false
        )
        assertRemapAmount(
            selectionInfo(1L, transferAccount = 2L, isSameCurrency = true),
            account = aggregateAccount,
            visible = false
        )
        assertRemapAmount(
            selectionInfo(1L, currency = "EUR"),
            selectionInfo(2L, currency = "EUR"),
            account = aggregateAccount,
            visible = true
        )
        assertRemapAmount(
            selectionInfo(1L, currency = "EUR"),
            selectionInfo(2L, currency = "USD"),
            account = aggregateAccount,
            visible = false
        )

        // Sign homogeneity: allow 0 alongside expenses or incomes, or all 0; hide when mixing + and -
        assertRemapAmount(
            selectionInfo(1L, amountMinor = -100L),
            selectionInfo(2L, amountMinor = 0L),
            visible = true
        )
        assertRemapAmount(
            selectionInfo(1L, amountMinor = 100L),
            selectionInfo(2L, amountMinor = 0L),
            visible = true
        )
        assertRemapAmount(
            selectionInfo(1L, amountMinor = 0L),
            selectionInfo(2L, amountMinor = 0L),
            visible = true
        )
        assertRemapAmount(
            selectionInfo(1L, amountMinor = -100L),
            selectionInfo(2L, amountMinor = 100L),
            visible = false
        )
    }

    @Test
    fun linkTransferFollowsCanLinkSelection() {
        val two = listOf(selectionInfo(1L), selectionInfo(2L))
        assertThat(commands(two, canLink = true)).contains(SelectionAction.LinkTransfer.testTag)
        assertThat(commands(two, canLink = false))
            .doesNotContain(SelectionAction.LinkTransfer.testTag)
    }
}
