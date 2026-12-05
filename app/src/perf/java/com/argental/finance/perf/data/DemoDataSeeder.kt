package com.argental.finance.perf.data

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.AccountActionResult
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryActionResult
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DemoSeederInspection {
    val existingAccountCount: Int
    val existingTransactionCount: Int
    val primaryCurrency: SupportedCurrency

    data class NotLoaded(
        override val existingAccountCount: Int,
        override val existingTransactionCount: Int,
        override val primaryCurrency: SupportedCurrency
    ) : DemoSeederInspection

    data class Loaded(
        val manifest: DemoSeederManifest,
        override val existingAccountCount: Int,
        override val existingTransactionCount: Int,
        override val primaryCurrency: SupportedCurrency,
        val userAccountCount: Int,
        val userTransactionCount: Int
    ) : DemoSeederInspection

    data class PartiallyModified(
        val manifest: DemoSeederManifest,
        val missingDemoAccounts: Int,
        val missingDemoTransactions: Int,
        override val existingAccountCount: Int,
        override val existingTransactionCount: Int,
        override val primaryCurrency: SupportedCurrency
    ) : DemoSeederInspection

    data class IncompatibleData(
        val reason: String,
        override val existingAccountCount: Int,
        override val existingTransactionCount: Int,
        override val primaryCurrency: SupportedCurrency
    ) : DemoSeederInspection
}

sealed interface DemoSeedActionResult {
    data class Success(
        val manifest: DemoSeederManifest,
        val plan: DemoDatasetPlan
    ) : DemoSeedActionResult

    data class AlreadyLoaded(
        val manifest: DemoSeederManifest
    ) : DemoSeedActionResult

    data class Failure(
        val message: String
    ) : DemoSeedActionResult
}

sealed interface DemoResetActionResult {
    data class Success(
        val removedTransactions: Int,
        val removedAccounts: Int,
        val removedCategories: Int
    ) : DemoResetActionResult

    data object NothingToReset : DemoResetActionResult

    data class Failure(
        val message: String
    ) : DemoResetActionResult
}

@Singleton
class DemoDataSeeder @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val ledgerEntryDao: LedgerEntryDao,
    private val reconciliationDao: ReconciliationDao,
    private val recurringScheduleDao: RecurringScheduleDao,
    private val primaryCurrencyStore: PrimaryCurrencyStore,
    private val categorySeedTracker: CategorySeedTracker,
    private val financialCyclePreferencesStore: FinancialCyclePreferencesStore,
    private val stateStore: DemoSeederStateStore,
    private val reconciliationCleanup: PerfReconciliationCleanup,
    private val timeProvider: TimeProvider
) {

    suspend fun inspectStatus(): DemoSeederInspection {
        val plan = DemoDatasetSpec.build()
        val accounts = accountDao.getAllAccounts()
        val transactions = transactionDao.getAllTransactions()
        val currency = primaryCurrencyStore.primaryCurrency.value
        val manifest = stateStore.readManifest()

        if (manifest != null) {
            val existingAccountIds = accounts.mapTo(HashSet()) { it.id }
            val existingTxIds = transactions.mapTo(HashSet()) { it.id }
            val expectedTxIds = manifest.createdTransactionIds + manifest.createdReconciliationTransactionIds

            val missingAccounts = manifest.createdAccountIds.count { it !in existingAccountIds }
            val missingTxs = expectedTxIds.count { it !in existingTxIds }

            if (missingAccounts == 0 && missingTxs == 0) {
                val trackedAccountSet = manifest.createdAccountIds.toHashSet()
                val trackedTxSet = expectedTxIds.toHashSet()
                return DemoSeederInspection.Loaded(
                    manifest = manifest,
                    existingAccountCount = accounts.size,
                    existingTransactionCount = transactions.size,
                    primaryCurrency = currency,
                    userAccountCount = accounts.count { it.id !in trackedAccountSet },
                    userTransactionCount = transactions.count { it.id !in trackedTxSet }
                )
            }

            return DemoSeederInspection.PartiallyModified(
                manifest = manifest,
                missingDemoAccounts = missingAccounts,
                missingDemoTransactions = missingTxs,
                existingAccountCount = accounts.size,
                existingTransactionCount = transactions.size,
                primaryCurrency = currency
            )
        }

        if (accounts.isNotEmpty() && currency != plan.currency) {
            return DemoSeederInspection.IncompatibleData(
                reason = "Argental Perf already has ${accounts.size} account(s) in ${currency.code}. " +
                    "The demo dataset uses ${plan.currency.code} (${plan.currency.displayName}) and " +
                    "primary currency is locked once accounts exist. Clear Argental Perf's app data " +
                    "in Android Settings (your main Argental installation is unaffected) to test with NGN.",
                existingAccountCount = accounts.size,
                existingTransactionCount = transactions.size,
                primaryCurrency = currency
            )
        }

        val demoNames = plan.accounts.map { it.name.trim().lowercase() }.toSet()
        val colliding = accounts.filter { it.name.trim().lowercase() in demoNames }
        if (colliding.isNotEmpty()) {
            val names = colliding.joinToString(", ") { "\"${it.name}\"" }
            return DemoSeederInspection.IncompatibleData(
                reason = "Account name conflict detected ($names). Rename or remove those accounts " +
                    "before loading so existing records are never overwritten or confused with demo data.",
                existingAccountCount = accounts.size,
                existingTransactionCount = transactions.size,
                primaryCurrency = currency
            )
        }

        return DemoSeederInspection.NotLoaded(
            existingAccountCount = accounts.size,
            existingTransactionCount = transactions.size,
            primaryCurrency = currency
        )
    }

    suspend fun loadDemoDataset(): DemoSeedActionResult {
        val plan = DemoDatasetSpec.build()
        when (val preflight = inspectStatus()) {
            is DemoSeederInspection.Loaded -> {
                return DemoSeedActionResult.AlreadyLoaded(preflight.manifest)
            }
            is DemoSeederInspection.PartiallyModified -> {
                return DemoSeedActionResult.Failure(
                    "A previous demo dataset is partially missing or modified " +
                        "(${preflight.missingDemoAccounts} account(s), " +
                        "${preflight.missingDemoTransactions} transaction(s) missing). " +
                        "Run \"Reset Demo Data Only\" first to clean up tracked demo records safely."
                )
            }
            is DemoSeederInspection.IncompatibleData -> {
                return DemoSeedActionResult.Failure(preflight.reason)
            }
            is DemoSeederInspection.NotLoaded -> Unit
        }

        val previousCurrency = primaryCurrencyStore.primaryCurrency.value
        val wasCategorySeedMarked = categorySeedTracker.hasCompletedInitialSeed()
        var switchedCurrency = false

        val outcome = try {
            transactionRunner.runInTransaction {
                val existingAccounts = accountDao.getAllAccounts()
                if (existingAccounts.isEmpty() && previousCurrency != plan.currency) {
                    when (val currencyResult = accountRepository.setPrimaryCurrency(plan.currency)) {
                        is AccountActionResult.Failure -> abort(currencyResult.error.message)
                        is AccountActionResult.Success -> switchedCurrency = true
                    }
                }

                // Seed defaults inside the DB transaction only; defer SharedPrefs flag until commit.
                val existingCategoryCount = categoryDao.getCategoryCount()
                if (existingCategoryCount == 0) {
                    categoryDao.insertCategories(CategorySeedData.defaultCategories)
                } else {
                    val missingSystem = CategorySeedData.systemProtectedCategories.filter {
                        categoryDao.getCategoryById(it.id) == null
                    }
                    if (missingSystem.isNotEmpty()) {
                        categoryDao.insertCategories(missingSystem)
                    }
                }

                val createdCategoryIds = mutableListOf<String>()
                val roleToCategoryId = resolveOrCreateCategories(
                    roles = plan.categoryRoles,
                    createdCategoryIds = createdCategoryIds
                )

                val createdAccountIds = mutableListOf<String>()
                val keyToAccountId = linkedMapOf<DemoAccountKey, String>()
                for (spec in plan.accounts) {
                    val created = when (
                        val res = accountRepository.createAccount(
                            name = spec.name,
                            type = spec.type,
                            openingBalanceMinorUnits = spec.openingBalanceMinorUnits
                        )
                    ) {
                        is AccountActionResult.Success -> res.value
                        is AccountActionResult.Failure -> abort(res.error.message)
                    }
                    createdAccountIds.add(created.id)
                    keyToAccountId[spec.key] = created.id
                }

                val createdTransactionIds = mutableListOf<String>()
                val createdReconRecordIds = mutableListOf<String>()
                val createdReconTxIds = mutableListOf<String>()

                for (operation in plan.operations) {
                    when (operation) {
                        is DemoOperation.StandardTransaction -> {
                            val sourceId = keyToAccountId.getValue(operation.sourceAccount)
                            val destId = operation.destinationAccount?.let { keyToAccountId.getValue(it) }
                            val catId = operation.categoryRole?.let { roleToCategoryId.getValue(it) }
                            val res = transactionRepository.recordTransaction(
                                TransactionDraft(
                                    flowType = operation.flowType,
                                    amountMinorUnits = operation.amountMinorUnits,
                                    sourceAccountId = sourceId,
                                    destinationAccountId = destId,
                                    categoryId = catId,
                                    occurredDateEpochDay = operation.occurredDate.toEpochDay(),
                                    note = operation.note,
                                    origin = TransactionOrigin.STANDARD
                                )
                            )
                            val tx = when (res) {
                                is AccountingResult.Success -> res.value
                                is AccountingResult.Failure -> abort(res.error.message)
                            }
                            createdTransactionIds.add(tx.id)
                        }

                        is DemoOperation.DebtPaymentSplit -> {
                            val paymentId = keyToAccountId.getValue(operation.paymentAccount)
                            val liabilityId = keyToAccountId.getValue(operation.liabilityAccount)
                            val interestCatId = operation.interestCategoryRole?.let {
                                roleToCategoryId.getValue(it)
                            }
                            val res = transactionRepository.recordDebtPaymentWithInterest(
                                DebtPaymentDraft(
                                    principalMinorUnits = operation.principalMinorUnits,
                                    interestMinorUnits = operation.interestMinorUnits,
                                    paymentAccountId = paymentId,
                                    liabilityAccountId = liabilityId,
                                    interestCategoryId = interestCatId,
                                    occurredDateEpochDay = operation.occurredDate.toEpochDay(),
                                    note = operation.note,
                                    origin = TransactionOrigin.STANDARD
                                )
                            )
                            val txs = when (res) {
                                is AccountingResult.Success -> res.value
                                is AccountingResult.Failure -> abort(res.error.message)
                            }
                            createdTransactionIds.addAll(txs.map { it.id })
                        }

                        is DemoOperation.CashReconciliationShortfall -> {
                            val accountId = keyToAccountId.getValue(operation.account)
                            val currentAccount = accountDao.getAccountById(accountId)
                                ?: abort("Missing demo account during reconciliation.")
                            val actualBalance = java.lang.Math.subtractExact(
                                currentAccount.currentBalanceMinorUnits,
                                operation.shortfallMinorUnits
                            )
                            val res = transactionRepository.recordReconciliationAdjustment(
                                accountId = accountId,
                                actualBalanceMinorUnits = actualBalance,
                                occurredDateEpochDay = operation.occurredDate.toEpochDay()
                            )
                            val record = when (res) {
                                is AccountingResult.Success -> res.value
                                is AccountingResult.Failure -> abort(res.error.message)
                            }
                            createdReconRecordIds.add(record.id)
                            record.adjustmentTransactionId?.let { createdReconTxIds.add(it) }
                        }
                    }
                }

                val integrityReports = transactionRepository.verifyAllAccountsIntegrity()
                val inconsistent = integrityReports.filterNot { it.isConsistent }
                if (inconsistent.isNotEmpty()) {
                    val names = inconsistent.joinToString(", ") { it.accountName }
                    abort("Accounting integrity check failed for: $names. Transaction rolled back.")
                }

                DemoSeederManifest(
                    datasetVersion = plan.datasetVersion,
                    datasetSignature = plan.signature,
                    seededCurrencyCode = plan.currency.code,
                    loadedAtEpochMillis = timeProvider.currentTimeMillis(),
                    createdAccountIds = createdAccountIds,
                    createdCategoryIds = createdCategoryIds,
                    createdTransactionIds = createdTransactionIds,
                    createdReconciliationRecordIds = createdReconRecordIds,
                    createdReconciliationTransactionIds = createdReconTxIds
                )
            }
        } catch (t: Throwable) {
            if (switchedCurrency) {
                primaryCurrencyStore.setPrimaryCurrency(previousCurrency)
            }
            return DemoSeedActionResult.Failure(
                t.message ?: "Failed to load demo dataset. All changes were rolled back."
            )
        }

        if (!wasCategorySeedMarked) {
            categorySeedTracker.markInitialSeedCompleted()
        }
        stateStore.writeManifest(outcome)
        if (!financialCyclePreferencesStore.preferences.value.onboardingCompletedOrDismissed) {
            financialCyclePreferencesStore.markOnboardingCompletedOrDismissed()
        }
        return DemoSeedActionResult.Success(manifest = outcome, plan = plan)
    }

    suspend fun resetDemoDataset(): DemoResetActionResult {
        val manifest = stateStore.readManifest() ?: return DemoResetActionResult.NothingToReset

        val counts = try {
            transactionRunner.runInTransaction {
                val demoAccountIds = manifest.createdAccountIds.toHashSet()
                val demoRegularTxIds = manifest.createdTransactionIds.toHashSet()
                val demoReconTxIds = manifest.createdReconciliationTransactionIds.toHashSet()
                val demoReconRecordIds = manifest.createdReconciliationRecordIds.toHashSet()
                val allDemoTxIds = demoRegularTxIds + demoReconTxIds

                val allTransactions = transactionDao.getAllTransactions()
                val externalRef = allTransactions.firstOrNull { tx ->
                    tx.id !in allDemoTxIds &&
                        (tx.sourceAccountId in demoAccountIds ||
                            (tx.destinationAccountId != null && tx.destinationAccountId in demoAccountIds))
                }
                if (externalRef != null) {
                    abort(
                        "Cannot auto-reset because a non-demo transaction (\"${externalRef.note.ifBlank { externalRef.flowType.displayName }}\") " +
                            "references a demo account. Delete or move that transaction first so your user data stays protected."
                    )
                }

                for (accountId in manifest.createdAccountIds) {
                    val latestRec = reconciliationDao.getLatestReconciliationForAccount(accountId)
                    if (latestRec != null && latestRec.id !in demoReconRecordIds) {
                        abort(
                            "Cannot auto-reset because a user-created reconciliation record exists on a demo account."
                        )
                    }
                }

                var removedTxCount = 0
                val deletedIds = hashSetOf<String>()

                for (txId in manifest.createdTransactionIds) {
                    if (txId in deletedIds) continue
                    val existingTx = transactionDao.getTransactionById(txId) ?: continue
                    val groupIds = if (existingTx.linkedGroupId != null) {
                        transactionDao.getTransactionsByLinkedGroupId(existingTx.linkedGroupId)
                            .map { it.id }
                    } else {
                        listOf(txId)
                    }
                    when (val res = transactionRepository.deleteTransaction(txId)) {
                        is AccountingResult.Success -> {
                            deletedIds.addAll(groupIds)
                            removedTxCount += groupIds.size
                        }
                        is AccountingResult.Failure -> abort(res.error.message)
                    }
                }

                // Reverse and remove tracked demo reconciliation adjustments cleanly.
                val now = timeProvider.currentTimeMillis()
                for ((index, reconTxId) in manifest.createdReconciliationTransactionIds.withIndex()) {
                    val existingReconTx = transactionDao.getTransactionById(reconTxId)
                    if (existingReconTx != null) {
                        val entries = ledgerEntryDao.getEntriesForTransaction(reconTxId)
                        val referencedIds = entries.mapNotNull { it.accountId }.toSet()
                        val accountsById = referencedIds.mapNotNull { id ->
                            accountDao.getAccountById(id)?.let { id to it }
                        }.toMap()
                        val reversalDeltas = when (
                            val revRes = LedgerPostingPlanner.computeReversalDeltas(entries, accountsById)
                        ) {
                            is AccountingResult.Success -> revRes.value
                            is AccountingResult.Failure -> abort(revRes.error.message)
                        }
                        for ((accId, delta) in reversalDeltas) {
                            if (delta != 0L) {
                                accountDao.applyBalanceDelta(accId, delta, now)
                            }
                        }
                    }

                    manifest.createdReconciliationRecordIds.getOrNull(index)?.let { recordId ->
                        reconciliationCleanup.deleteReconciliationRecordById(recordId)
                    }
                    if (existingReconTx != null) {
                        transactionDao.deleteTransactionById(reconTxId)
                        removedTxCount++
                    }
                }
                for (recordId in manifest.createdReconciliationRecordIds) {
                    reconciliationCleanup.deleteReconciliationRecordById(recordId)
                }

                var removedAccountCount = 0
                for (accountId in manifest.createdAccountIds) {
                    val account = accountDao.getAccountById(accountId) ?: continue
                    when (val res = accountRepository.deleteUnusedAccount(account.id)) {
                        is AccountActionResult.Success -> removedAccountCount++
                        is AccountActionResult.Failure -> abort(res.error.message)
                    }
                }

                // Remove only demo-created categories if they are unused by any user transactions/schedules.
                val activeSchedules = recurringScheduleDao.observeAllSchedules().first()
                var removedCategoryCount = 0
                for (categoryId in manifest.createdCategoryIds.asReversed()) {
                    val existingCat = categoryDao.getCategoryById(categoryId) ?: continue
                    if (existingCat.isSystem) continue
                    val hasUserTx = transactionDao.countTransactionsForCategory(categoryId) > 0
                    val hasSub = categoryDao.getSubcategories(categoryId).isNotEmpty()
                    val hasSchedule = activeSchedules.any { it.categoryId == categoryId }
                    if (!hasUserTx && !hasSub && !hasSchedule) {
                        when (val res = categoryRepository.deleteUnusedCategory(categoryId)) {
                            is CategoryActionResult.Success -> removedCategoryCount++
                            is CategoryActionResult.Failure -> Unit
                        }
                    }
                }

                val remainingIntegrity = transactionRepository.verifyAllAccountsIntegrity()
                if (remainingIntegrity.any { !it.isConsistent }) {
                    abort("Integrity verification failed while resetting demo data. Reset rolled back.")
                }

                Triple(removedTxCount, removedAccountCount, removedCategoryCount)
            }
        } catch (t: Throwable) {
            return DemoResetActionResult.Failure(
                t.message ?: "Unable to reset demo data. Existing records remain unchanged."
            )
        }

        stateStore.clearManifest()
        return DemoResetActionResult.Success(
            removedTransactions = counts.first,
            removedAccounts = counts.second,
            removedCategories = counts.third
        )
    }

    private suspend fun resolveOrCreateCategories(
        roles: List<DemoCategoryRole>,
        createdCategoryIds: MutableList<String>
    ): Map<DemoCategoryRole, String> {
        val allCategories = categoryDao.observeAllCategories().first().toMutableList()
        val byId = allCategories.associateByTo(linkedMapOf()) { it.id }

        fun isActiveWithActiveParent(category: CategoryEntity?): Boolean {
            if (category == null || category.isArchived) return false
            val parentId = category.parentCategoryId ?: return true
            val parent = byId[parentId] ?: return false
            return !parent.isArchived
        }

        val resolved = linkedMapOf<DemoCategoryRole, String>()
        for (role in roles) {
            val preferred = byId[role.preferredSeedId]
            if (isActiveWithActiveParent(preferred)) {
                resolved[role] = preferred!!.id
                continue
            }

            val nameMatch = allCategories.firstOrNull { cat ->
                cat.flowType == role.flowType &&
                    cat.name.trim().equals(role.categoryName, ignoreCase = true) &&
                    isActiveWithActiveParent(cat)
            }
            if (nameMatch != null) {
                resolved[role] = nameMatch.id
                continue
            }

            // Need to create a fresh parent (if missing/archived) + subcategory safely without touching user categories.
            val parentCandidate = role.fallbackParentSeedId?.let { byId[it] }
                ?.takeIf { !it.isArchived && it.flowType == role.flowType }
                ?: allCategories.firstOrNull { cat ->
                    cat.parentCategoryId == null &&
                        !cat.isArchived &&
                        cat.flowType == role.flowType &&
                        cat.name.trim().equals(role.fallbackParentName, ignoreCase = true)
                }

            val parentEntity = if (parentCandidate != null) {
                parentCandidate
            } else {
                val createdParent = when (
                    val res = categoryRepository.createParentCategory(
                        name = uniqueDemoCategoryName(role.fallbackParentName, role.flowType, null, allCategories),
                        flowType = role.flowType,
                        economicClassification = role.economicClassification
                    )
                ) {
                    is CategoryActionResult.Success -> res.value
                    is CategoryActionResult.Failure -> abort(res.error.message)
                }
                createdCategoryIds.add(createdParent.id)
                allCategories.add(createdParent)
                byId[createdParent.id] = createdParent
                createdParent
            }

            val childName = uniqueDemoCategoryName(
                baseName = "${role.categoryName} (Demo)",
                flowType = role.flowType,
                parentId = parentEntity.id,
                existing = allCategories
            )
            val createdSub = when (
                val res = categoryRepository.createSubcategory(
                    parentCategoryId = parentEntity.id,
                    name = childName
                )
            ) {
                is CategoryActionResult.Success -> res.value
                is CategoryActionResult.Failure -> abort(res.error.message)
            }
            createdCategoryIds.add(createdSub.id)
            allCategories.add(createdSub)
            byId[createdSub.id] = createdSub
            resolved[role] = createdSub.id
        }
        return resolved
    }

    private fun uniqueDemoCategoryName(
        baseName: String,
        flowType: com.argental.finance.domain.model.FlowType,
        parentId: String?,
        existing: List<CategoryEntity>
    ): String {
        val siblings = existing.filter {
            it.parentCategoryId == parentId && it.flowType == flowType
        }
        if (siblings.none { it.name.trim().equals(baseName.trim(), ignoreCase = true) }) {
            return baseName.trim()
        }
        var suffix = 2
        while (true) {
            val candidate = "$baseName #$suffix"
            if (siblings.none { it.name.trim().equals(candidate, ignoreCase = true) }) {
                return candidate
            }
            suffix++
        }
    }

    private fun abort(message: String): Nothing {
        throw IllegalStateException(message)
    }
}
