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

    object Trade {
        const val QUANTITY = "TRADE_QUANTITY"
        const val PRICE = "TRADE_PRICE"
        const val PRINCIPAL = "TRADE_PRINCIPAL"
        const val TOTAL = "TRADE_TOTAL"
        const val COST_AMOUNT = "TRADE_COST_AMOUNT"
        const val AVAILABLE_BALANCE = "TRADE_AVAILABLE_BALANCE"
        const val COMMENT = "TRADE_COMMENT"
        const val DATE_FIELD = "TRADE_DATE_FIELD"
        const val TIME_FIELD = "TRADE_TIME_FIELD"
    }
}
