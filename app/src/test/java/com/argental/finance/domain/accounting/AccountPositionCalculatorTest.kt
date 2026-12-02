package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.domain.model.AccountType
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountPositionCalculatorTest {

    @Test
    fun `calculates liquid cash and subtracts positive liabilities for net worth`() {
        val accounts = listOf(
            sampleAccount("cash", AccountType.CASH, 20_000_00L),
            sampleAccount("bank", AccountType.BANK, 150_000_00L),
            sampleAccount("momo", AccountType.MOBILE_MONEY, 30_000_00L),
            sampleAccount("credit", AccountType.CREDIT, 45_000_00L),
            sampleAccount("loan", AccountType.DEBT_LIABILITY, 55_000_00L),
            sampleAccount("old", AccountType.BANK, 999_999_00L, isArchived = true)
        )

        val summary = AccountPositionCalculator.calculate(accounts)

        assertEquals(Money(200_000_00L), summary.liquidCash)
        assertEquals(Money(200_000_00L), summary.totalAssets)
        assertEquals(Money(100_000_00L), summary.totalLiabilities)
        assertEquals(Money(100_000_00L), summary.netWorth)
    }

    @Test
    fun `net worth can be negative when liabilities exceed assets`() {
        val accounts = listOf(
            sampleAccount("cash", AccountType.CASH, 10_000_00L),
            sampleAccount("loan", AccountType.DEBT_LIABILITY, 60_000_00L)
        )

        val summary = AccountPositionCalculator.calculate(accounts)

        assertEquals(Money(10_000_00L), summary.liquidCash)
        assertEquals(Money(60_000_00L), summary.totalLiabilities)
        assertEquals(Money(-50_000_00L), summary.netWorth)
    }

    private fun sampleAccount(
        id: String,
        type: AccountType,
        balanceMinorUnits: Long,
        isArchived: Boolean = false
    ): AccountEntity {
        return AccountEntity(
            id = id,
            name = id,
            type = type,
            currencyCode = "NGN",
            openingBalanceMinorUnits = balanceMinorUnits,
            currentBalanceMinorUnits = balanceMinorUnits,
            isArchived = isArchived,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )
    }
}
