package org.totschnig.myexpenses.activity

import android.app.Activity
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.StringRes
import androidx.core.os.BundleCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentResultListener
import androidx.lifecycle.lifecycleScope
import com.google.android.material.datepicker.MaterialDatePicker
import eltos.simpledialogfragment.form.AmountInput
import eltos.simpledialogfragment.form.AmountInputHostDialog
import java.math.BigDecimal
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.BaseActivity.Companion.PROGRESS_TAG
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.dialog.ProgressDialogFragment
import org.totschnig.myexpenses.dialog.RemapDialogFragment
import org.totschnig.myexpenses.dialog.select.SelectSingleAccountDialogFragment
import org.totschnig.myexpenses.dialog.select.SelectSingleMethodDialogFragment
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_CATID
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_METHODID
import org.totschnig.myexpenses.provider.KEY_PAYEEID
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.filter.NULL_ITEM_ID
import org.totschnig.myexpenses.util.epochMillis2LocalDate
import org.totschnig.myexpenses.util.formatMoney
import org.totschnig.myexpenses.util.getDateTimeFormatter
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.util.ui.preferredDatePickerBuilder
import org.totschnig.myexpenses.viewmodel.data.FullAccount

class RemapHandler(val activity: BaseMyExpenses<*>) : FragmentResultListener {

    init {
        for (requestKey in listOf(MAP_ACCOUNT_REQUEST, MAP_METHOD_REQUEST)) {
            activity.supportFragmentManager.setFragmentResultListener(requestKey, activity, this)
        }
        activity.supportFragmentManager.addFragmentOnAttachListener { _, fragment ->
            fragment.attachListenerForRemapDate()
        }
        activity.supportFragmentManager.findFragmentByTag(SELECT_DATE_TAG)
            ?.attachListenerForRemapDate()
    }

    private fun Fragment.attachListenerForRemapDate() {
        if (this is MaterialDatePicker<*>) {
            addOnPositiveButtonClickListener {
                val localDate = epochMillis2LocalDate(it as Long, ZoneId.of("UTC"))
                val dateFormatted =
                    getDateTimeFormatter(this@RemapHandler.activity).format(localDate)
                val persistedValue = ZonedDateTime.of(
                    localDate,
                    LocalTime.NOON,
                    ZoneId.systemDefault()
                ).toEpochSecond()
                val showValueDateOption =
                    this@RemapHandler.activity.prefHandler.getBoolean(
                        PrefKey.TRANSACTION_WITH_VALUE_DATE,
                        false
                    ) &&
                        hasNonCashAccountInSelection()
                showRemapConfirmationDialog(
                    message = getString(R.string.remap_date, dateFormatted),
                    column = KEY_DATE,
                    columnStringResId = R.string.date,
                    value = persistedValue,
                    showValueDateOption = showValueDateOption
                )
            }
        }
    }

    private val getPayee =
        activity.registerForActivityResult(PickObjectContract(MAP_PAYEE_REQUEST)) {}
    private val getCategory =
        activity.registerForActivityResult(PickObjectContract(MAP_CATEGORY_REQUEST)) {}

    private fun getString(@StringRes resId: Int, vararg formatArgs: Any?) =
        activity.getString(resId, *formatArgs)

    private fun parseResult(result: Bundle) =
        result.getLong(KEY_ROWID) to result.getString(KEY_LABEL)!!

    override fun onFragmentResult(requestKey: String, result: Bundle) {
        onResult(requestKey, parseResult(result))
    }

    fun onResult(requestKey: String, result: Pair<Long, String>) {
        val (rowId, label) = result
        val columnStringResId: Int
        val confirmationStringResId: Int
        val column: String
        when (requestKey) {
            MAP_CATEGORY_REQUEST -> {
                column = KEY_CATID
                columnStringResId = R.string.category
                confirmationStringResId = R.string.remap_category
            }

            MAP_PAYEE_REQUEST -> {
                column = KEY_PAYEEID
                columnStringResId = R.string.payer_or_payee
                confirmationStringResId =
                    if (rowId == NULL_ITEM_ID) R.string.remap_payee_null else R.string.remap_payee
            }

            MAP_METHOD_REQUEST -> {
                column = KEY_METHODID
                columnStringResId = R.string.method
                confirmationStringResId = R.string.remap_method
            }

            MAP_ACCOUNT_REQUEST -> {
                column = KEY_ACCOUNTID
                columnStringResId = R.string.account
                confirmationStringResId = R.string.remap_account
            }

            else -> throw IllegalStateException("Unexpected value: $requestKey")
        }
        showRemapConfirmationDialog(
            message = if (rowId == NULL_ITEM_ID) {
                getString(confirmationStringResId)
            } else {
                getString(
                    confirmationStringResId,
                    label
                )
            },
            column = column,
            columnStringResId = columnStringResId,
            value = rowId
        )
    }

    private fun showRemapConfirmationDialog(
        message: String,
        column: String,
        columnStringResId: Int,
        value: Long,
        showValueDateOption: Boolean = true
    ) {
        val fullMessage = message + " " + getString(R.string.continue_confirmation)
        val titleString =
            getString(R.string.dialog_title_confirm_remap, getString(columnStringResId))
        val dialog = RemapDialogFragment.newInstance(
            titleString = titleString,
            message = fullMessage,
            column = column,
            value = value,
            showValueDateOption = showValueDateOption
        )
        dialog.show(activity.supportFragmentManager, "dialogRemap")
    }

    private fun hasNonCashAccountInSelection(): Boolean {
        val repository = activity.viewModel.repository
        val cashTypeId = repository.findAccountType(PREDEFINED_NAME_CASH)?.id ?: return true
        val account = activity.currentAccount
        val primaryAccountTypes = if (account == null || account.isAggregate) {
            activity.selectionState.mapNotNull { it.accountType }.distinct()
        } else {
            listOf((account as FullAccount).type.id)
        }
        return if (primaryAccountTypes.any { it != cashTypeId }) {
            true
        } else {
            val transferAccountIds = activity.selectionState
                .mapNotNull { it.transferAccount }
                .distinct()
            val transferAccountTypes = transferAccountIds.mapNotNull {
                repository.loadAccount(it)?.type?.id
            }
            transferAccountTypes.any { it != cashTypeId }
        }
    }

    fun remap(extras: Bundle, shouldClone: Boolean) {
        with(activity) {
            val checkedItemIds = selectionState.map { it.id }
            val column = extras.getString(KEY_COLUMN) ?: return
            val value = extras.getLong(column)
            val shouldUpdateValueDate = extras.getBoolean(KEY_UPDATE_VALUE_DATE, false)
            if (shouldClone) {
                val progressDialog = ProgressDialogFragment.newInstance(
                    getString(R.string.saving),
                    null,
                    ProgressDialog.STYLE_HORIZONTAL,
                    false
                )
                progressDialog.max = checkedItemIds.size
                supportFragmentManager
                    .beginTransaction()
                    .add(progressDialog, PROGRESS_TAG)
                    .commit()
                viewModel.cloneAndRemap(
                    checkedItemIds,
                    column,
                    value,
                    shouldUpdateValueDate
                )
            } else {
                viewModel.remap(checkedItemIds, column, value, shouldUpdateValueDate)
                    .observe(this) { result: Int ->
                        val message =
                            if (result >
                                0
                            ) {
                                getString(R.string.remapping_result)
                            } else {
                                "No transactions were mapped"
                            }
                        showSnackBar(message)
                    }
            }
        }
    }

    private inner class PickObjectContract(private val requestKey: String) :
        ActivityResultContract<Unit, Unit>() {
        override fun createIntent(context: Context, input: Unit) =
            Intent(
                context,
                when (requestKey) {
                    MAP_CATEGORY_REQUEST -> ManageCategories::class.java
                    MAP_PAYEE_REQUEST -> ManageParties::class.java
                    else -> throw java.lang.IllegalArgumentException()
                }
            ).apply {
                action = Action.SELECT_MAPPING.name
            }

        override fun parseResult(resultCode: Int, intent: Intent?) {
            if (resultCode == Activity.RESULT_OK) {
                intent?.extras?.let { onResult(requestKey, it) }
            }
        }
    }

    private fun onResult(requestKey: String, result: Bundle) {
        val rowId = result.getLong(KEY_ROWID)
        val label = result.getString(KEY_LABEL)
        if (rowId != 0L && label != null) {
            onResult(requestKey, rowId to label)
        }
    }

    fun remapAccount() {
        with(activity) {
            val itemIds = selectionState.map { it.id }
            lifecycleScope.launch {
                if (checkSealed(itemIds)) {
                    val splitIds = selectionState.filter { it.isSplit }.map { it.id }
                    val excludedFromSplit =
                        viewModel.checkTransferAccountOfSplitParts(splitIds).getOrElse {
                            showSnackBar(it.safeMessage)
                            return@launch
                        }
                    val transferAccountIds = selectionState.mapNotNull { it.transferAccount }
                    val currentId = currentAccount?.id ?: 0L
                    val excludedIds =
                        (transferAccountIds + currentId + excludedFromSplit).distinct()

                    SelectSingleAccountDialogFragment.newInstance(
                        R.string.menu_remap,
                        R.string.remap_empty_list,
                        excludedIds
                    ).show(supportFragmentManager, "REMAP_ACCOUNT")
                }
            }
        }
    }

    fun remapMethod() {
        with(activity) {
            val itemIds = selectionState.map { it.id }
            lifecycleScope.launch {
                if (checkSealed(itemIds)) {
                    val hasExpense = selectionState.any { it.amount.amountMinor < 0 }
                    val hasIncome = selectionState.any { it.amount.amountMinor > 0 }
                    currentAccount?.let { account ->
                        val accountTypes = if (account.isAggregate) {
                            selectionState.mapNotNull { it.accountType }.distinct().toLongArray()
                        } else {
                            longArrayOf((account as FullAccount).type.id)
                        }
                        val type = when {
                            hasExpense && !hasIncome -> -1
                            hasIncome && !hasExpense -> 1
                            else -> 0
                        }
                        val dialogFragment = SelectSingleMethodDialogFragment.newInstance(
                            R.string.menu_remap,
                            R.string.remap_empty_list,
                            accountTypes,
                            type
                        )
                        dialogFragment.show(supportFragmentManager, "REMAP_METHOD")
                    }
                }
            }
        }
    }

    fun remapPayee() {
        with(activity) {
            lifecycleScope.launch {
                if (checkSealed(selectionState.map { it.id })) {
                    getPayee.launch(Unit)
                }
            }
        }
    }

    fun remapCategory() {
        with(activity) {
            lifecycleScope.launch {
                if (checkSealed(selectionState.map { it.id })) {
                    getCategory.launch(Unit)
                }
            }
        }
    }

    fun remapDate() {
        with(activity) {
            lifecycleScope.launch {
                if (checkSealed(selectionState.map { it.id })) {
                    preferredDatePickerBuilder(activity)
                        .setSelection(MaterialDatePicker.todayInUtcMilliseconds())
                        .build()
                        .show(supportFragmentManager, SELECT_DATE_TAG)
                }
            }
        }
    }

    fun remapAmount() {
        with(activity) {
            val selection = selectionState
            if (selection.isEmpty()) return
            val currencyUnit = currencyContext[selection.first().currency]
            val hasPositive = selection.any { it.amount.amountMinor > 0 }
            val hasNegative = selection.any { it.amount.amountMinor < 0 }
            val sign = when {
                hasPositive -> 1
                hasNegative -> -1
                else -> 0
            }
            lifecycleScope.launch {
                if (checkSealed(selection.map { it.id })) {
                    AmountInputHostDialog.build()
                        .title(R.string.dialog_title_remap_amount)
                        .neg()
                        .extra(
                            Bundle(2).apply {
                                putParcelable(KEY_CURRENCY, currencyUnit)
                                putInt(KEY_AMOUNT_SIGN, sign)
                            }
                        )
                        .fields(
                            AmountInput.plain(KEY_AMOUNT)
                                .label(R.string.amount)
                                .fractionDigits(currencyUnit.fractionDigits)
                                .required()
                                .apply {
                                    if (sign == 0) {
                                        withTypeSwitch(false)
                                    }
                                }
                        )
                        .show(activity, DIALOG_TAG_REMAP_AMOUNT)
                }
            }
        }
    }

    fun onAmountResult(extras: Bundle) {
        val currencyUnit = BundleCompat.getParcelable(
            extras,
            KEY_CURRENCY,
            CurrencyUnit::class.java
        ) ?: return
        val amountMajor = BundleCompat.getSerializable(
            extras,
            KEY_AMOUNT,
            BigDecimal::class.java
        ) ?: return
        val signedAmount = when (extras.getInt(KEY_AMOUNT_SIGN, 0)) {
            1 -> amountMajor.abs()
            -1 -> amountMajor.abs().negate()
            else -> amountMajor
        }
        Money.buildWithMajor(currencyUnit, signedAmount).onSuccess { money ->
            showRemapConfirmationDialog(
                message = getString(
                    R.string.remap_amount,
                    activity.currencyFormatter.formatMoney(money)
                ),
                column = KEY_AMOUNT,
                columnStringResId = R.string.amount,
                value = money.amountMinor
            )
        }
    }

    companion object {
        const val KEY_COLUMN = "column"
        const val KEY_UPDATE_VALUE_DATE = "updateValueDate"
        const val KEY_AMOUNT_SIGN = "amountSign"
        const val MAP_CATEGORY_REQUEST = "mapCategory"
        const val MAP_PAYEE_REQUEST = "mapPayee"
        const val MAP_METHOD_REQUEST = "mapMethod"
        const val MAP_ACCOUNT_REQUEST = "mapAccount"
        const val SELECT_DATE_TAG = "mapDate"
        const val DIALOG_TAG_REMAP_AMOUNT = "mapAmount"
    }
}
