package com.argental.finance.data.repository

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.domain.accounting.AccountPositionCalculator
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.model.AccountType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AccountActionError {
    val message: String

    data object BlankName : AccountActionError {
        override val message: String = "Account name cannot be blank."
    }

    data class DuplicateName(val name: String) : AccountActionError {
        override val message: String = "An account named \"$name\" already exists."
    }

    data object NegativeOpeningBalance : AccountActionError {
        override val message: String = "Opening balance cannot be negative."
    }

    data class AccountNotFound(val accountId: String) : AccountActionError {
        override val message: String = "Account not found."
    }

    data class AccountHasHistory(val accountName: String) : AccountActionError {
        override val message: String =
            "\"$accountName\" has recorded transactions or ledger history and cannot be deleted. Archive it instead."
    }

    data object CurrencyLockedWithExistingAccounts : AccountActionError {
        override val message: String =
            "Primary currency cannot be changed after accounts have been created."
    }
}

sealed interface AccountActionResult<out T> {
    data class Success<T>(val value: T) : AccountActionResult<T>
    data class Failure(val error: AccountActionError) : AccountActionResult<Nothing>
}

@Singleton
class AccountRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val accountDao: AccountDao,
    private val transactionDao: TransactionDao,
    private val ledgerEntryDao: LedgerEntryDao,
    private val reconciliationDao: ReconciliationDao,
    private val primaryCurrencyStore: PrimaryCurrencyStore,
    private val timeProvider: TimeProvider
) {

    fun observePrimaryCurrency(): StateFlow<SupportedCurrency> =
        primaryCurrencyStore.primaryCurrency

    fun observeActiveAccounts(): Flow<List<AccountEntity>> =
        accountDao.observeActiveAccounts()

    fun observeAllAccounts(): Flow<List<AccountEntity>> =
        accountDao.observeAllAccounts()

    fun observeActivePositionSummary(): Flow<AccountPositionSummary> =
        accountDao.observeActiveAccounts().map { accounts ->
            AccountPositionCalculator.calculate(accounts, includeArchived = false)
        }

    suspend fun setPrimaryCurrency(currency: SupportedCurrency): AccountActionResult<SupportedCurrency> {
        return executeAtomic {
            if (accountDao.getAllAccounts().isNotEmpty()) {
                abort(AccountActionError.CurrencyLockedWithExistingAccounts)
            }
            primaryCurrencyStore.setPrimaryCurrency(currency)
            currency
        }
    }

    suspend fun createAccount(
        name: String,
        type: AccountType,
        openingBalanceMinorUnits: Long
    ): AccountActionResult<AccountEntity> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            return AccountActionResult.Failure(AccountActionError.BlankName)
        }
        if (openingBalanceMinorUnits < 0L) {
            return AccountActionResult.Failure(AccountActionError.NegativeOpeningBalance)
        }

        return executeAtomic {
            val existing = accountDao.getAllAccounts()
            if (existing.any { it.name.trim().equals(trimmedName, ignoreCase = true) }) {
                abort(AccountActionError.DuplicateName(trimmedName))
            }

            val now = timeProvider.currentTimeMillis()
            val currency = primaryCurrencyStore.primaryCurrency.value
            val account = AccountEntity(
                id = UUID.randomUUID().toString(),
                name = trimmedName,
                type = type,
                currencyCode = currency.code,
                openingBalanceMinorUnits = openingBalanceMinorUnits,
                currentBalanceMinorUnits = openingBalanceMinorUnits,
                lastReconciledAtEpochMillis = null,
                lastReconciledBalanceMinorUnits = null,
                isArchived = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now
            )
            accountDao.insertAccount(account)
            account
        }
    }

    suspend fun renameAccount(
        accountId: String,
        newName: String
    ): AccountActionResult<AccountEntity> {
        val trimmedName = newName.trim()
        if (trimmedName.isEmpty()) {
            return AccountActionResult.Failure(AccountActionError.BlankName)
        }

        return executeAtomic {
            val existingAccount = accountDao.getAccountById(accountId)
                ?: abort(AccountActionError.AccountNotFound(accountId))

            val allAccounts = accountDao.getAllAccounts()
            val duplicate = allAccounts.any {
                it.id != accountId && it.name.trim().equals(trimmedName, ignoreCase = true)
            }
            if (duplicate) {
                abort(AccountActionError.DuplicateName(trimmedName))
            }

            val now = timeProvider.currentTimeMillis()
            val updated = existingAccount.copy(
                name = trimmedName,
                updatedAtEpochMillis = now
            )
            accountDao.updateAccount(updated)
            updated
        }
    }

    suspend fun setArchived(
        accountId: String,
        isArchived: Boolean
    ): AccountActionResult<Unit> {
        return executeAtomic {
            accountDao.getAccountById(accountId)
                ?: abort(AccountActionError.AccountNotFound(accountId))
            val now = timeProvider.currentTimeMillis()
            accountDao.setArchived(accountId, isArchived, now)
        }
    }

    suspend fun deleteUnusedAccount(accountId: String): AccountActionResult<Unit> {
        return executeAtomic {
            val account = accountDao.getAccountById(accountId)
                ?: abort(AccountActionError.AccountNotFound(accountId))

            val hasTransactions = transactionDao.countTransactionsForAccount(accountId) > 0
            val hasLedgerEntries = ledgerEntryDao.getEntriesForAccount(accountId).isNotEmpty()
            val hasReconciliations = reconciliationDao.getLatestReconciliationForAccount(accountId) != null

            if (hasTransactions || hasLedgerEntries || hasReconciliations) {
                abort(AccountActionError.AccountHasHistory(account.name))
            }

            accountDao.deleteAccountById(accountId)
        }
    }

    private suspend inline fun <T> executeAtomic(
        crossinline block: suspend () -> T
    ): AccountActionResult<T> {
        return try {
            AccountActionResult.Success(transactionRunner.runInTransaction { block() })
        } catch (e: AccountAbortException) {
            AccountActionResult.Failure(e.error)
        }
    }

    private fun abort(error: AccountActionError): Nothing {
        throw AccountAbortException(error)
    }

    private class AccountAbortException(val error: AccountActionError) :
        RuntimeException(error.message)
}
