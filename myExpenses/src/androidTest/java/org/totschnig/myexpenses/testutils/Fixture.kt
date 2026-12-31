package org.totschnig.myexpenses.testutils

import android.annotation.SuppressLint
import android.app.Instrumentation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlinx.coroutines.runBlocking
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.db2.addAttachments
import org.totschnig.myexpenses.db2.createPlan
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.createTemplate
import org.totschnig.myexpenses.db2.deletePlan
import org.totschnig.myexpenses.db2.entities.Recurrence
import org.totschnig.myexpenses.db2.entities.Template
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.findCategory
import org.totschnig.myexpenses.db2.insertCurrency
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.requireParty
import org.totschnig.myexpenses.db2.saveTagsForTransaction
import org.totschnig.myexpenses.db2.setGrouping
import org.totschnig.myexpenses.db2.storeExchangeRate
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PREDEFINED_NAME_BANK
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model.PREDEFINED_NAME_INVESTMENT
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.myApplication
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.BaseTransactionProvider
import org.totschnig.myexpenses.provider.DatabaseConstants
import org.totschnig.myexpenses.provider.INVALID_CALENDAR_ID
import org.totschnig.myexpenses.provider.KEY_BUDGET
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ONE_TIME
import org.totschnig.myexpenses.provider.KEY_SECOND_GROUP
import org.totschnig.myexpenses.provider.KEY_YEAR
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.provider.PlannerUtils
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.test.R as RT
import org.totschnig.myexpenses.viewmodel.MyExpensesV2ViewModel
import org.totschnig.myexpenses.viewmodel.data.Budget
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.FundingSource
import org.totschnig.myexpenses.viewmodel.data.TradeIntent
import org.totschnig.myexpenses.viewmodel.data.TradeType
import timber.log.Timber

val debugAttachment: Uri = Uri.parse("file:///android_asset/screenshot.jpg")

fun Repository.addDebugAttachment(transactionId: Long) {
    addAttachments(
        transactionId,
        listOf(debugAttachment)
    )
}

@SuppressLint("InlinedApi")
class Fixture(inst: Instrumentation) {
    private val testContext: Context = inst.context
    private val appContext: MyApplication = inst.targetContext.myApplication
    lateinit var repository: Repository
    lateinit var account1: Account
        private set
    lateinit var account2: Account
        private set
    lateinit var account3: Account
        private set
    lateinit var portfolioAccount: Account
        private set
    private var budgetId: Long = 0L
    private var planId: Long = 0L

    val syncAccount1 by lazy {
        "Drive - " + appContext.getString(R.string.encrypted)
    }

    val syncAccount2 by lazy {
        "Dropbox - " + testContext.getString(RT.string.testData_sync_backend_2_name)
    }

    val syncAccount3 by lazy {
        "WebDAV - https://my.private.cloud/webdav/MyExpenses"
    }

    fun cleanup() {
        repository.deletePlan(planId)
    }

    fun setup(
        withPicture: Boolean,
        repository: Repository,
        plannerUtils: PlannerUtils,
        defaultCurrency: CurrencyUnit
    ) {
        this.repository = repository
        val currencyContext = appContext.appComponent.currencyContext()
        val foreignCurrency =
            currencyContext[if (defaultCurrency.code == "GBP") "EUR" else "GBP"]
        // relative to EUR (in case of GBP) or GBP (in all other cases)
        val exchangeRate = when (defaultCurrency.code) {
            "USD" -> 1.33

            "EUR" -> 1.19

            "GBP" -> 0.84

            "SAR" -> 5.01

            "BRL" -> 6.73

            "PLN" -> 5.18

            "RUB" -> 111.87

            "CZK" -> 28.85

            "RON" -> 6.3

            "HUF" -> 430.95

            "ILS" -> 4.13

            "TRY" -> 65.51

            "TWD" -> 43.25

            "DKK" -> 8.86

            "JPY" -> 210.51

            "KHR" -> 5421.09

            "INR" -> 126.57

            "KRW" -> 1774.56

            "MYR" -> 5.44

            "LKR" -> 441.73

            "VND" -> 34514.50

            "CNY" -> 8.9

            "BYN" -> 4.02

            "BDT" -> 164.07

            "CAD" -> 1.88

            "SGD" -> 1.71

            "ZAR" -> 21.97

            "MXN" -> 24.6

            "IDR" -> 24061.04

            "HKD" -> 10.46

            "AUD" -> 1.92

            "SEK" -> 13.24

            "THB" -> 44.92

            "UAH" -> 60.13

            "PKR" -> 368.93

            "IRR" -> 2521924.84

            "MKD" -> 73.74

            "RSD" -> 140.34

            "BAM" -> 2.34

            "NOK" -> 12.72

            else -> throw IllegalArgumentException(
                "Exchange rate missing for: ${defaultCurrency.code}"
            )
        }
        val accountTypeCash = repository.findAccountType(PREDEFINED_NAME_CASH)!!
        val accountTypeBank = repository.findAccountType(PREDEFINED_NAME_BANK)!!
        account1 = Account(
            label = testContext.getString(RT.string.testData_account1Label),
            currency = defaultCurrency.code,
            openingBalance = 90000,
            description = testContext.getString(RT.string.testData_account1Description),
            type = accountTypeCash,
            syncAccountName = syncAccount1
        ).createIn(repository)
        repository.setGrouping(account1.id, Grouping.WEEK)
        val formatter = DateTimeFormatter.ofPattern("MMMM yyyy")
        account2 = Account(
            label = testContext.getString(RT.string.testData_account2Label),
            currency = foreignCurrency.code,
            openingBalance = 50000,
            description = formatter.format(LocalDate.now()),
            type = accountTypeCash,
            color = testContext.resources.getColor(RT.color.material_red),
            syncAccountName = syncAccount2
        ).createIn(repository)
        repository.storeExchangeRate(
            account2.id,
            exchangeRate,
            account2.currency,
            defaultCurrency.code
        )
        account3 = Account(
            label = testContext.getString(RT.string.testData_account3Label),
            currency = defaultCurrency.code,
            openingBalance = 200000,
            description = testContext.getString(RT.string.testData_account3Description),
            type = accountTypeBank,
            color = testContext.resources.getColor(RT.color.material_blue),
            grouping = Grouping.DAY,
            syncAccountName = syncAccount3
        ).createIn(repository)

        // Setup Portfolio Account with Gold, Bitcoin, and MSCI World ETF holdings
        val gold = currencyContext["XAU"]
        val btc = CurrencyUnit("BTC", "₿", 8, "Bitcoin", CommodityType.CRYPTO)
        val msci =
            CurrencyUnit("IWDA", "IWDA", 2, "iShares Core MSCI World ETF", CommodityType.SECURITY)

        runBlocking {
            repository.insertCurrency(
                gold.code,
                gold.symbol,
                gold.description,
                gold.fractionDigits,
                gold.commodityType
            )
            repository.insertCurrency(
                btc.code,
                btc.symbol,
                btc.description,
                btc.fractionDigits,
                btc.commodityType
            )
            repository.insertCurrency(
                msci.code,
                msci.symbol,
                msci.description,
                msci.fractionDigits,
                msci.commodityType
            )
        }

        val accountTypeInvestment = repository.findAccountType(PREDEFINED_NAME_INVESTMENT)!!
        portfolioAccount = Account(
            label = appContext.getString(R.string.Sub_2_1),
            currency = defaultCurrency.code,
            type = accountTypeInvestment,
            color = testContext.resources.getColor(RT.color.material_amber),
            portfolioRole = PORTFOLIO_CONTAINER
        ).createIn(repository)

        val portfolioFullAccount = FullAccount(
            id = portfolioAccount.id,
            label = portfolioAccount.label,
            currencyUnit = defaultCurrency,
            type = AccountType.INVESTMENT,
            portfolioRole = PORTFOLIO_CONTAINER
        )

        val viewModel = MyExpensesV2ViewModel(appContext, SavedStateHandle())
        appContext.appComponent.inject(viewModel)

        val currencyFactor = BigDecimal(
            when (defaultCurrency.code) {
                "JPY" -> 170.0
                "KRW" -> 1600.0
                "VND" -> 30000.0
                "HUF" -> 400.0
                "CZK" -> 25.0
                "INR" -> 100.0
                else -> 1.0
            }
        )

        val goldPrice =
            BigDecimal("2450.00").multiply(currencyFactor).setScale(2, RoundingMode.HALF_UP)
        val btcPrice =
            BigDecimal("62000.00").multiply(currencyFactor).setScale(2, RoundingMode.HALF_UP)
        val msciPrice =
            BigDecimal("92.40").multiply(currencyFactor).setScale(2, RoundingMode.HALF_UP)

        val goldQuantity = BigDecimal("5.00")
        val btcQuantity = BigDecimal("0.85")
        val msciQuantity = BigDecimal("350.00")

        val goldPrincipal = goldQuantity.multiply(goldPrice)
        val btcPrincipal = btcQuantity.multiply(btcPrice)
        val msciPrincipal = msciQuantity.multiply(msciPrice)

        val initialDeposit =
            BigDecimal("110000.00").multiply(currencyFactor).setScale(2, RoundingMode.HALF_UP)

        val now = LocalDateTime.now()

        val portfolioIntents = listOf(
            TradeIntent(
                targetAsset = defaultCurrency,
                type = TradeType.CashMovement.DEPOSIT,
                date = now.minusDays(30),
                quantity = Money.buildWithMajor(defaultCurrency, initialDeposit).getOrThrow(),
                price = BigDecimal.ONE,
                principal = Money.buildWithMajor(defaultCurrency, initialDeposit).getOrThrow(),
                fundingSource = FundingSource.EXTERNAL,
                peerAccountId = null,
                comment = "Initial Cash Deposit"
            ),
            TradeIntent(
                targetAsset = gold,
                type = TradeType.AssetTrade.BUY,
                date = now.minusDays(20),
                quantity = Money.buildWithMajor(gold, goldQuantity).getOrThrow(),
                price = goldPrice,
                principal = Money.buildWithMajor(defaultCurrency, goldPrincipal).getOrThrow(),
                fundingSource = FundingSource.PORTFOLIO,
                peerAccountId = null,
                comment = "Gold"
            ),
            TradeIntent(
                targetAsset = btc,
                type = TradeType.AssetTrade.BUY,
                date = now.minusDays(15),
                quantity = Money.buildWithMajor(btc, btcQuantity).getOrThrow(),
                price = btcPrice,
                principal = Money.buildWithMajor(defaultCurrency, btcPrincipal).getOrThrow(),
                fundingSource = FundingSource.PORTFOLIO,
                peerAccountId = null,
                comment = "Bitcoin"
            ),
            TradeIntent(
                targetAsset = msci,
                type = TradeType.AssetTrade.BUY,
                date = now.minusDays(10),
                quantity = Money.buildWithMajor(msci, msciQuantity).getOrThrow(),
                price = msciPrice,
                principal = Money.buildWithMajor(defaultCurrency, msciPrincipal).getOrThrow(),
                fundingSource = FundingSource.PORTFOLIO,
                peerAccountId = null,
                comment = "MSCI World ETF"
            )
        )

        runBlocking {
            viewModel.saveTrades(portfolioFullAccount, portfolioIntents)
        }

        val johnDoe = testContext.getString(RT.string.testData_templatePayee)

        // set up categories
        setUpCategories(appContext.contentResolver)
        // set up transactions
        val offset = LocalDateTime.now().minusMinutes(1)
        // are used twice
        val mainCat1 = findCat(
            testContext.getString(RT.string.testData_transaction1MainCat),
            null
        )
        val mainCat2 = findCat(
            testContext.getString(RT.string.testData_transaction2MainCat),
            null
        )
        val mainCat3 = findCat(
            testContext.getString(RT.string.testData_transaction3MainCat),
            null
        )
        val mainCat6 = findCat(
            testContext.getString(RT.string.testData_transaction6MainCat),
            null
        )
        repeat(14) {
            val offset = offset.minusDays(it.toLong())
            // Transaction 1
            val builder = TransactionBuilder()
                .accountId(account1.id)
                .amount(-random(12000))
                .catId(
                    findCat(
                        RT.string.testData_transaction1SubCat,
                        mainCat1
                    )
                )
                .date(offset)
            val transaction = builder.persist()
            if (withPicture) {
                repository.addDebugAttachment(transaction)
            }

            // Transaction 2
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-random(2200L))
                .catId(
                    findCat(
                        RT.string.testData_transaction2SubCat,
                        mainCat2
                    )
                )
                .date(offset.minusHours(3))
                .comment(testContext.getString(RT.string.testData_transaction2Comment))
                .persist()

            TransactionBuilder()
                .accountId(account1.id)
                .amount(-random(2500L))
                .catId(
                    findCat(
                        RT.string.testData_transaction3SubCat,
                        mainCat3
                    )
                )
                .date(offset.minusHours(6))
                .persist()

            TransactionBuilder()
                .accountId(account1.id)
                .amount(-random(5000L))
                .catId(
                    findCat(
                        RT.string.testData_transaction4SubCat,
                        mainCat2
                    )
                )
                .payee(testContext.getString(RT.string.testData_transaction4Payee))
                .date(offset.minusHours(9))
                .persist()

            TransactionBuilder()
                .accountId(account1.id)
                .amount(-random(10000L))
                .date(offset.minusHours(12))
                .payee(johnDoe)
                .persist()

            TransactionBuilder()
                .accountId(account1.id)
                .amount(-10000L)
                .catId(mainCat6)
                .date(offset.minusHours(15))
                .persist()

            // Salary
            TransactionBuilder()
                .accountId(account3.id)
                .amount(200000)
                .date(offset.minusHours(18))
                .persist()

            // Transfer
            repository.insertTransfer(
                accountId = account1.id,
                transferAccountId = account3.id,
                amount = 25000,
                date = offset
            )
        }

        // Second account foreign Currency
        TransactionBuilder()
            .accountId(account2.id)
            .amount(-random(34567))
            .date(offset)
            .persist()

        // Transaction 8: Split
        val split = repository.createSplitTransaction(
            Transaction(
                accountId = account1.id,
                amount = -8967L,
                categoryId = SPLIT_CATID,
                uuid = generateUuid()
            ),
            listOf(
                Transaction(
                    accountId = account1.id,
                    categoryId = mainCat2,
                    amount = -4523L,
                    uuid = generateUuid()
                ),
                Transaction(
                    accountId = account1.id,
                    categoryId = mainCat6,
                    amount = -4444L,
                    uuid = generateUuid()
                )
            )
        )
        val label = testContext.getString(RT.string.testData_tag_project)
        repository.saveTagsForTransaction(listOf(saveTag(label)), split.id)

        // Template
        Truth.assertWithMessage("Unable to create planner").that(
            plannerUtils.createPlanner(true)
        ).isNotEqualTo(INVALID_CALENDAR_ID)

        // createPlanner sets up a new plan, mPlannerCalendarId is only set in onSharedPreferenceChanged
        // if it has not been called yet, when we save our plan, saving fails.
        try {
            Thread.sleep(1000)
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
        val templateSubCat = testContext.getString(RT.string.testData_templateSubCat)
        val template = Template(
            accountId = account3.id,
            title = templateSubCat,
            amount = -90000L,
            payeeId = repository.requireParty(johnDoe),
            categoryId = findCat(
                templateSubCat,
                findCat(
                    testContext.getString(RT.string.testData_templateMainCat),
                    null
                )
            ),
            uuid = generateUuid()
        )

        planId = repository.createPlan(
            template.title,
            description = "Description",
            date = LocalDate.now(),
            recurrence = Recurrence.WEEKLY
        ).id
        repository.createTemplate(
            template.copy(planId = planId)
        )
        val budget = Budget(
            0L,
            account1.id,
            testContext.getString(RT.string.testData_account1Description),
            "DESCRIPTION",
            defaultCurrency.code,
            Grouping.MONTH,
            -1,
            null as LocalDate?,
            null as LocalDate?,
            account1.label,
            true
        )
        budgetId = ContentUris.parseId(
            appContext.contentResolver.insert(
                TransactionProvider.BUDGETS_URI,
                budget.toContentValues(200000L)
            )!!
        )
        setCategoryBudget(budgetId, mainCat1, 50000)
        setCategoryBudget(budgetId, mainCat2, 40000)
        setCategoryBudget(budgetId, mainCat3, 30000)
        setCategoryBudget(budgetId, mainCat6, 20000)
    }

    @Suppress("ktlint:standard:property-naming")
    fun setupWeekNumberingYearTurnFixture(
        repository: Repository,
        defaultCurrency: CurrencyUnit
    ) {
        this.repository = repository
        if (!::account1.isInitialized) {
            val accountTypeCash = repository.findAccountType(PREDEFINED_NAME_CASH)!!
            account1 = Account(
                label = testContext.getString(RT.string.testData_account1Label),
                currency = defaultCurrency.code,
                openingBalance = 90000,
                description = testContext.getString(RT.string.testData_account1Description),
                type = accountTypeCash,
                syncAccountName = syncAccount1
            ).createIn(repository)
            repository.setGrouping(account1.id, Grouping.WEEK)
            setUpCategories(appContext.contentResolver)
        }

        val currentYear = LocalDate.now().year
        val lastYear = currentYear - 1

        val mainCat1 = findCat(testContext.getString(RT.string.testData_transaction1MainCat), null)
        val mainCat2 = findCat(testContext.getString(RT.string.testData_transaction2MainCat), null)
        val mainCat3 = findCat(testContext.getString(RT.string.testData_transaction3MainCat), null)
        val mainCat6 = findCat(testContext.getString(RT.string.testData_transaction6MainCat), null)

        // Last year - Week 51
        val dateW51_1 = LocalDateTime.of(lastYear, 12, 19, 10, 15)
        val dateW51_2 = LocalDateTime.of(lastYear, 12, 22, 14, 30)

        // Last year - Week 52 / Holiday Season
        val dateW52_1 = LocalDateTime.of(lastYear, 12, 25, 11, 0)
        val dateW52_2 = LocalDateTime.of(lastYear, 12, 28, 18, 45)
        val dateW52_3 = LocalDateTime.of(lastYear, 12, 31, 21, 30)

        // Current year - Week 1 / New Year
        val dateW1_1 = LocalDateTime.of(currentYear, 1, 1, 12, 0)
        val dateW1_2 = LocalDateTime.of(currentYear, 1, 4, 15, 20)
        val dateW1_3 = LocalDateTime.of(currentYear, 1, 6, 9, 45)

        // Current year - Week 2
        val dateW2_1 = LocalDateTime.of(currentYear, 1, 9, 13, 10)
        val dateW2_2 = LocalDateTime.of(currentYear, 1, 12, 17, 0)

        listOf(
            // Week 51 (Last Year)
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-4500L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(dateW51_1)
                .comment(testContext.getString(RT.string.testData_transaction2Comment)),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-3200L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(dateW51_2),

            // Week 52 (Last Year)
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-12500L)
                .catId(mainCat6)
                .date(dateW52_1)
                .payee("Santa's Workshop")
                .comment("Holiday Gifts"),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-6800L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(dateW52_2),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-8900L)
                .catId(findCat(RT.string.testData_transaction4SubCat, mainCat2))
                .date(dateW52_3)
                .comment("New Year's Eve Party"),

            // Week 1 (Current Year)
            TransactionBuilder()
                .accountId(account1.id)
                .amount(250000L)
                .date(dateW1_1)
                .payee(testContext.getString(RT.string.testData_templatePayee))
                .comment("New Year Bonus"),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-5200L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(dateW1_2),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-1800L)
                .catId(findCat(RT.string.testData_transaction1SubCat, mainCat1))
                .date(dateW1_3),

            // Week 2 (Current Year)
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-7400L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(dateW2_1),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-4100L)
                .catId(findCat(RT.string.testData_transaction4SubCat, mainCat2))
                .date(dateW2_2)
        ).forEach { it.persist() }
    }

    @Suppress("ktlint:standard:property-naming")
    fun setupYearStartFixture(
        repository: Repository,
        defaultCurrency: CurrencyUnit,
        prefHandler: PrefHandler
    ) {
        this.repository = repository
        prefHandler.putString(PrefKey.GROUP_YEAR_STARTS, "04-01")
        DatabaseConstants.buildLocalized(Locale.getDefault(), appContext, prefHandler)

        if (!::account1.isInitialized) {
            val accountTypeCash = repository.findAccountType(PREDEFINED_NAME_CASH)!!
            account1 = Account(
                label = testContext.getString(RT.string.testData_account1Label),
                currency = defaultCurrency.code,
                openingBalance = 90000,
                description = testContext.getString(RT.string.testData_account1Description),
                type = accountTypeCash,
                syncAccountName = syncAccount1
            ).createIn(repository)
            setUpCategories(appContext.contentResolver)
        }
        repository.setGrouping(account1.id, Grouping.YEAR)

        val currentYear = LocalDate.now().year
        val lastYear = currentYear - 1

        val mainCat1 = findCat(testContext.getString(RT.string.testData_transaction1MainCat), null)
        val mainCat2 = findCat(testContext.getString(RT.string.testData_transaction2MainCat), null)
        val mainCat3 = findCat(testContext.getString(RT.string.testData_transaction3MainCat), null)

        // Fiscal Year 1: April 1 (lastYear - 1) to March 31 (lastYear)
        val dateFY1_1 = LocalDateTime.of(lastYear - 1, 4, 15, 10, 15)
        val dateFY1_2 = LocalDateTime.of(lastYear - 1, 8, 20, 14, 30)
        val dateFY1_3 = LocalDateTime.of(lastYear, 3, 15, 11, 0)

        // Fiscal Year 2: April 1 (lastYear) to March 31 (currentYear)
        val dateFY2_1 = LocalDateTime.of(lastYear, 4, 2, 12, 0)
        val dateFY2_2 = LocalDateTime.of(lastYear, 7, 15, 15, 20)
        val dateFY2_3 = LocalDateTime.of(lastYear, 10, 10, 9, 45)
        val dateFY2_4 = LocalDateTime.of(currentYear, 3, 1, 13, 10)

        listOf(
            // Fiscal Year 1
            TransactionBuilder()
                .accountId(account1.id)
                .amount(150000L)
                .catId(mainCat1)
                .date(dateFY1_1)
                .comment("Fiscal Year Refund"),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-3500L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(dateFY1_2),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-2000L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(dateFY1_3),

            // Fiscal Year 2
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-1200L)
                .catId(findCat(RT.string.testData_transaction1SubCat, mainCat1))
                .date(dateFY2_1)
                .comment("Annual Subscription"),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(250000L)
                .catId(mainCat1)
                .date(dateFY2_2)
                .payee("Consulting Client")
                .comment("Consulting Fee"),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-2500L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(dateFY2_3),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-9500L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(dateFY2_4)
                .comment("Year-end Expense")
        ).forEach { it.persist() }
    }

    fun setupBulkStatusFixture(
        repository: Repository,
        defaultCurrency: CurrencyUnit
    ) {
        this.repository = repository
        if (!::account1.isInitialized) {
            val accountTypeBank = repository.findAccountType(PREDEFINED_NAME_BANK)!!
            account1 = Account(
                label = testContext.getString(RT.string.testData_account3Label),
                currency = defaultCurrency.code,
                openingBalance = 250000,
                description = testContext.getString(RT.string.testData_account3Description),
                type = accountTypeBank,
                color = testContext.resources.getColor(RT.color.material_blue),
                grouping = Grouping.MONTH
            ).createIn(repository)
            setUpCategories(appContext.contentResolver)
        }

        val now = LocalDateTime.now()
        val mainCat1 = findCat(testContext.getString(RT.string.testData_transaction1MainCat), null)
        val mainCat2 = findCat(testContext.getString(RT.string.testData_transaction2MainCat), null)
        val mainCat3 = findCat(testContext.getString(RT.string.testData_transaction3MainCat), null)
        val mainCat6 = findCat(testContext.getString(RT.string.testData_transaction6MainCat), null)

        listOf(
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-4250L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(now.minusDays(1))
                .crStatus(CrStatus.UNRECONCILED)
                .comment(testContext.getString(RT.string.testData_transaction2Comment)),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-2850L)
                .catId(findCat(RT.string.testData_transaction4SubCat, mainCat2))
                .date(now.minusDays(2))
                .crStatus(CrStatus.UNRECONCILED)
                .payee(testContext.getString(RT.string.testData_transaction4Payee)),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-6500L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(now.minusDays(3))
                .crStatus(CrStatus.UNRECONCILED),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-3500L)
                .catId(findCat(RT.string.testData_transaction1SubCat, mainCat1))
                .date(now.minusDays(4))
                .crStatus(CrStatus.UNRECONCILED),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-5490L)
                .catId(findCat(RT.string.testData_transaction2SubCat, mainCat2))
                .date(now.minusDays(5))
                .crStatus(CrStatus.UNRECONCILED),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-8900L)
                .catId(mainCat6)
                .date(now.minusDays(6))
                .crStatus(CrStatus.UNRECONCILED),
            TransactionBuilder()
                .accountId(account1.id)
                .amount(-4100L)
                .catId(findCat(RT.string.testData_transaction3SubCat, mainCat3))
                .date(now.minusDays(7))
                .crStatus(CrStatus.UNRECONCILED)
        ).forEach { it.persist() }
    }

    fun setupBulkRemapAmountFixture(
        repository: Repository,
        defaultCurrency: CurrencyUnit
    ) {
        this.repository = repository
        if (!::account1.isInitialized) {
            val accountTypeBank = repository.findAccountType(PREDEFINED_NAME_BANK)!!
            account1 = Account(
                label = "Savings account",
                currency = defaultCurrency.code,
                openingBalance = 1500000,
                description = appContext.getString(R.string.Main_2),
                type = accountTypeBank,
                color = testContext.resources.getColor(RT.color.material_cyan),
                grouping = Grouping.NONE
            ).createIn(repository)
            setUpCategories(appContext.contentResolver)
        }

        val retirementCat = findCat(appContext.getString(R.string.Main_2), null)
        val pensionCat = findCat(appContext.getString(R.string.Sub_2_2), retirementCat)
        val startYear = LocalDate.now().year + 1

        (0 until 10).forEach { offset ->
            TransactionBuilder()
                .accountId(account1.id)
                .amount(120000L)
                .catId(pensionCat)
                .date(LocalDateTime.of(startYear + offset, 1, 15, 9, 0))
                .payee(appContext.getString(R.string.Sub_2_1))
                .persist()
        }
    }

    private fun setCategoryBudget(budgetId: Long, categoryId: Long, amount: Long) {
        val result = appContext.contentResolver.update(
            BaseTransactionProvider.budgetAllocationUri(budgetId, categoryId),
            ContentValues().apply {
                put(KEY_BUDGET, amount)
                put(KEY_YEAR, LocalDate.now().year)
                put(KEY_SECOND_GROUP, 0)
                put(KEY_ONE_TIME, 0)
            },
            null,
            null
        )
        Timber.d("Insert category budget: %d", result)
    }

    private fun findCat(resId: Int, parent: Long): Long = findCat(
        testContext.getString(resId),
        parent
    )

    private fun findCat(label: String, parent: Long?): Long {
        val result = repository.findCategory(label, parent)
        if (result == -1L) {
            throw RuntimeException("Could not find category")
        }
        return result
    }

    private fun random(n: Long): Long = ThreadLocalRandom.current().nextLong(n)

    private inner class TransactionBuilder {
        private var accountId: Long = 0
        private var parentId: Long? = null
        private var amount: Long = 0
        private var catId: Long? = null
        private var date: LocalDateTime? = null
        private var crStatus: CrStatus? = null
        private var comment: String? = null
        private var payee: String? = null

        fun accountId(accountId: Long): TransactionBuilder {
            this.accountId = accountId
            return this
        }

        fun amount(amountMinor: Long): TransactionBuilder {
            amount = amountMinor
            return this
        }

        fun catId(catId: Long): TransactionBuilder {
            this.catId = catId
            return this
        }

        fun date(date: LocalDateTime): TransactionBuilder {
            this.date = date
            return this
        }

        fun crStatus(crStatus: CrStatus): TransactionBuilder {
            this.crStatus = crStatus
            return this
        }

        fun payee(payee: String): TransactionBuilder {
            this.payee = payee
            return this
        }

        fun comment(comment: String): TransactionBuilder {
            this.comment = comment
            return this
        }

        fun persist() = repository.insertTransaction(
            accountId = accountId,
            amount = amount,
            categoryId = catId,
            date = date ?: LocalDateTime.now(),
            crStatus = crStatus ?: CrStatus.UNRECONCILED,
            payeeId = payee?.let { repository.requireParty(it) },
            comment = comment,
            parentId = parentId
        ).id
    }

    private fun saveTag(label: String?): Long {
        val values = ContentValues()
        values.put(KEY_LABEL, label)
        val uri = appContext.contentResolver.insert(TransactionProvider.TAGS_URI, values)
        return ContentUris.parseId(uri!!)
    }

    companion object {
        fun setUpCategories(contentResolver: ContentResolver) {
            val integerIntegerPair = contentResolver
                .call(
                    TransactionProvider.DUAL_URI,
                    TransactionProvider.METHOD_SETUP_CATEGORIES,
                    null,
                    null
                )!!.getSerializable(TransactionProvider.KEY_RESULT) as Pair<Int, Int>?
            Timber.d("Set up %d categories", integerIntegerPair!!.first)
        }
    }
}
