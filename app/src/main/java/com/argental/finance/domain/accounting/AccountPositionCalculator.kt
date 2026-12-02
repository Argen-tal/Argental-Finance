package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity

object AccountPositionCalculator {

    fun calculate(accounts: List<AccountEntity>, includeArchived: Boolean = false): AccountPositionSummary {
        var liquidCashMinor = 0L
        var totalAssetsMinor = 0L
        var totalLiabilitiesMinor = 0L

        for (account in accounts) {
            if (!includeArchived && account.isArchived) continue
            val balance = account.currentBalanceMinorUnits
            if (account.type.isLiquidCash) {
                liquidCashMinor = java.lang.Math.addExact(liquidCashMinor, balance)
            }
            if (account.type.isAsset) {
                totalAssetsMinor = java.lang.Math.addExact(totalAssetsMinor, balance)
            } else {
                totalLiabilitiesMinor = java.lang.Math.addExact(totalLiabilitiesMinor, balance)
            }
        }

        val netWorthMinor = java.lang.Math.subtractExact(totalAssetsMinor, totalLiabilitiesMinor)
        return AccountPositionSummary(
            liquidCash = Money(liquidCashMinor),
            totalAssets = Money(totalAssetsMinor),
            totalLiabilities = Money(totalLiabilitiesMinor),
            netWorth = Money(netWorthMinor)
        )
    }
}
