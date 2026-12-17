package org.totschnig.myexpenses.compose

object TestTags {
    // Common / Generic
    const val PAGER = "PAGER"
    const val LIST = "LIST"
    const val ROW = "ROW"
    const val HEADER = "HEADER"
    const val EDIT_TEXT = "EDIT_TEXT"
    const val POSITIVE_BUTTON = "POSITIVE_BUTTON"
    const val CAB = "CONTEXTUAL_ACTION_BAR"
    const val CONTEXT_MENU = "CONTEXT_MENU"
    const val OVERFLOW_MENU = "OVERFLOW_MENU"

    object Accounts {
        const val ROOT = "ACCOUNTS"
        const val LABEL = "ACCOUNT_LABEL"
        const val BALANCE_HEADER = "BALANCE_HEADER"
        const val BALANCE_AMOUNT = "BALANCE_AMOUNT"
        const val EDIT = "EDIT_ACCOUNT"
        const val DELETE = "DELETE_ACCOUNT"
        const val FAB = "FLOATING_ACTION_BUTTON_ACCOUNTS"
        const val NAV = "NAVIGATION_ACCOUNTS"
    }

    object Budget {
        const val ROOT = "BUDGET_ROOT"
        const val BUDGET = "BUDGET_BUDGET"
        const val ALLOCATION = "BUDGET_ALLOCATION"
        const val SPENT = "BUDGET_SPENT"
    }

    object Transactions {
        const val OVERFLOW_MENU = "OVERFLOW_MENU_TRANSACTIONS"
        const val FAB = "FLOATING_ACTION_BUTTON_TRANSACTIONS"
        const val NAV = "NAVIGATION_TRANSACTIONS"
        const val GROUP_SUMMARY = "GROUP_SUMMARY"
        const val GROUP_SUMS = "GROUP_SUMS"
        const val PART_LIST = "PART_LIST"
    }

    object Nav {
        const val ACCOUNTS = Accounts.NAV
        const val TRANSACTIONS = Transactions.NAV
        const val OVERFLOW = "NAVIGATION_OVERFLOW"
    }

    object Dialog {
        const val ROOT = "DIALOG_ROOT"
        const val DIALOG = "DIALOG"
        const val SELECT = "SELECT_DIALOG"
        const val FILTER_CARD = "FILTER_CARD"
    }

    object Onboarding {
        const val START_FRESH = "START_FRESH"
        const val PATH_MENU = "PATH_MENU"
        const val SAFEGUARDS_NEXT = "SAFEGUARDS_NEXT"
        const val GET_STARTED = "GET_STARTED"
    }
}

// Top-level aliases for backward compatibility across existing call sites
@Deprecated(
    "Use TestTags.PAGER instead",
    ReplaceWith("TestTags.PAGER", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_PAGER = TestTags.PAGER

@Deprecated(
    "Use TestTags.LIST instead",
    ReplaceWith("TestTags.LIST", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_LIST = TestTags.LIST

@Deprecated(
    "Use TestTags.ROW instead",
    ReplaceWith("TestTags.ROW", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_ROW = TestTags.ROW

@Deprecated(
    "Use TestTags.HEADER instead",
    ReplaceWith("TestTags.HEADER", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_HEADER = TestTags.HEADER

@Deprecated(
    "Use TestTags.Accounts.ROOT instead",
    ReplaceWith("TestTags.Accounts.ROOT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_ACCOUNTS = TestTags.Accounts.ROOT

@Deprecated(
    "Use TestTags.EDIT_TEXT instead",
    ReplaceWith("TestTags.EDIT_TEXT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_EDIT_TEXT = TestTags.EDIT_TEXT

@Deprecated(
    "Use TestTags.POSITIVE_BUTTON instead",
    ReplaceWith("TestTags.POSITIVE_BUTTON", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_POSITIVE_BUTTON = TestTags.POSITIVE_BUTTON

@Deprecated(
    "Use TestTags.Dialog.SELECT instead",
    ReplaceWith("TestTags.Dialog.SELECT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_SELECT_DIALOG = TestTags.Dialog.SELECT

@Deprecated(
    "Use TestTags.CONTEXT_MENU instead",
    ReplaceWith("TestTags.CONTEXT_MENU", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_CONTEXT_MENU = TestTags.CONTEXT_MENU

@Deprecated(
    "Use TestTags.Budget.ROOT instead",
    ReplaceWith("TestTags.Budget.ROOT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BUDGET_ROOT = TestTags.Budget.ROOT

@Deprecated(
    "Use TestTags.Budget.BUDGET instead",
    ReplaceWith("TestTags.Budget.BUDGET", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BUDGET_BUDGET = TestTags.Budget.BUDGET

@Deprecated(
    "Use TestTags.Budget.ALLOCATION instead",
    ReplaceWith("TestTags.Budget.ALLOCATION", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BUDGET_ALLOCATION = TestTags.Budget.ALLOCATION

@Deprecated(
    "Use TestTags.Budget.SPENT instead",
    ReplaceWith("TestTags.Budget.SPENT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BUDGET_SPENT = TestTags.Budget.SPENT

@Deprecated(
    "Use TestTags.Transactions.GROUP_SUMMARY instead",
    ReplaceWith("TestTags.Transactions.GROUP_SUMMARY", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_GROUP_SUMMARY = TestTags.Transactions.GROUP_SUMMARY

@Deprecated(
    "Use TestTags.Transactions.GROUP_SUMS instead",
    ReplaceWith("TestTags.Transactions.GROUP_SUMS", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_GROUP_SUMS = TestTags.Transactions.GROUP_SUMS

@Deprecated(
    "Use TestTags.Dialog.FILTER_CARD instead",
    ReplaceWith("TestTags.Dialog.FILTER_CARD", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_FILTER_CARD = TestTags.Dialog.FILTER_CARD

@Deprecated(
    "Use TestTags.Dialog.ROOT instead",
    ReplaceWith("TestTags.Dialog.ROOT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_DIALOG_ROOT = TestTags.Dialog.ROOT

@Deprecated(
    "Use TestTags.Transactions.PART_LIST instead",
    ReplaceWith("TestTags.Transactions.PART_LIST", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_PART_LIST = TestTags.Transactions.PART_LIST

@Deprecated(
    "Use TestTags.Dialog.DIALOG instead",
    ReplaceWith("TestTags.Dialog.DIALOG", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_DIALOG = TestTags.Dialog.DIALOG

@Deprecated(
    "Use TestTags.Accounts.LABEL instead",
    ReplaceWith("TestTags.Accounts.LABEL", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_ACCOUNT_LABEL = TestTags.Accounts.LABEL

@Deprecated(
    "Use TestTags.CAB instead",
    ReplaceWith("TestTags.CAB", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_CAB = TestTags.CAB

@Deprecated(
    "Use TestTags.OVERFLOW_MENU instead",
    ReplaceWith("TestTags.OVERFLOW_MENU", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_OVERFLOW_MENU = TestTags.OVERFLOW_MENU

@Deprecated(
    "Use TestTags.Transactions.OVERFLOW_MENU instead",
    ReplaceWith("TestTags.Transactions.OVERFLOW_MENU", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_OVERFLOW_MENU_TRANSACTIONS = TestTags.Transactions.OVERFLOW_MENU

@Deprecated(
    "Use TestTags.Accounts.FAB instead",
    ReplaceWith("TestTags.Accounts.FAB", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_FAB_ACCOUNTS = TestTags.Accounts.FAB

@Deprecated(
    "Use TestTags.Transactions.FAB instead",
    ReplaceWith("TestTags.Transactions.FAB", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_FAB_TRANSACTIONS = TestTags.Transactions.FAB

@Deprecated(
    "Use TestTags.Nav.ACCOUNTS instead",
    ReplaceWith("TestTags.Nav.ACCOUNTS", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_NAV_ACCOUNTS = TestTags.Nav.ACCOUNTS

@Deprecated(
    "Use TestTags.Nav.TRANSACTIONS instead",
    ReplaceWith("TestTags.Nav.TRANSACTIONS", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_NAV_TRANSACTIONS = TestTags.Nav.TRANSACTIONS

@Deprecated(
    "Use TestTags.Accounts.BALANCE_HEADER instead",
    ReplaceWith("TestTags.Accounts.BALANCE_HEADER", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BALANCE_HEADER = TestTags.Accounts.BALANCE_HEADER

@Deprecated(
    "Use TestTags.Nav.OVERFLOW instead",
    ReplaceWith("TestTags.Nav.OVERFLOW", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_NAV_OVERFLOW = TestTags.Nav.OVERFLOW

@Deprecated(
    "Use TestTags.Accounts.BALANCE_AMOUNT instead",
    ReplaceWith("TestTags.Accounts.BALANCE_AMOUNT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_BALANCE_AMOUNT = TestTags.Accounts.BALANCE_AMOUNT

@Deprecated(
    "Use TestTags.Accounts.EDIT instead",
    ReplaceWith("TestTags.Accounts.EDIT", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_EDIT_ACCOUNT = TestTags.Accounts.EDIT

@Deprecated(
    "Use TestTags.Accounts.DELETE instead",
    ReplaceWith("TestTags.Accounts.DELETE", "org.totschnig.myexpenses.compose.TestTags")
)
const val TEST_TAG_DELETE_ACCOUNT = TestTags.Accounts.DELETE
