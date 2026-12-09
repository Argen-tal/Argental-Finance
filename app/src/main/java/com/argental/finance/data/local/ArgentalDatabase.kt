package com.argental.finance.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.argental.finance.data.local.converter.ArgentalTypeConverters
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.BudgetProfileDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.CsvImportStagingDao
import com.argental.finance.data.local.dao.CsvMappingProfileDao
import com.argental.finance.data.local.dao.ImportBatchDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.data.local.entity.CsvMappingProfileEntity
import com.argental.finance.data.local.entity.ImportBatchEntity
import com.argental.finance.data.local.entity.ImportBatchItemEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        LedgerEntryEntity::class,
        BudgetProfileEntity::class,
        ReconciliationRecordEntity::class,
        RecurringScheduleEntity::class,
        CsvImportStagingBatchEntity::class,
        CsvImportStagingRowEntity::class,
        ImportBatchEntity::class,
        ImportBatchItemEntity::class,
        CsvMappingProfileEntity::class
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(ArgentalTypeConverters::class)
abstract class ArgentalDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun ledgerEntryDao(): LedgerEntryDao
    abstract fun budgetProfileDao(): BudgetProfileDao
    abstract fun reconciliationDao(): ReconciliationDao
    abstract fun recurringScheduleDao(): RecurringScheduleDao
    abstract fun csvImportStagingDao(): CsvImportStagingDao
    abstract fun importBatchDao(): ImportBatchDao
    abstract fun csvMappingProfileDao(): CsvMappingProfileDao
}
