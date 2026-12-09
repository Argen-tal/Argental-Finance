package com.argental.finance.di

import android.content.Context
import androidx.room.Room
import com.argental.finance.data.local.ArgentalDatabase
import com.argental.finance.data.local.ArgentalDatabaseMigrations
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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private const val DATABASE_NAME = "argental_finance.db"

    @Provides
    @Singleton
    fun provideArgentalDatabase(
        @ApplicationContext context: Context
    ): ArgentalDatabase {
        return Room.databaseBuilder(
            context,
            ArgentalDatabase::class.java,
            DATABASE_NAME
        )
            .addMigrations(
                ArgentalDatabaseMigrations.MIGRATION_1_2,
                ArgentalDatabaseMigrations.MIGRATION_2_3,
                ArgentalDatabaseMigrations.MIGRATION_3_4,
                ArgentalDatabaseMigrations.MIGRATION_4_5
            )
            .build()
    }

    @Provides
    fun provideAccountDao(database: ArgentalDatabase): AccountDao = database.accountDao()

    @Provides
    fun provideCategoryDao(database: ArgentalDatabase): CategoryDao = database.categoryDao()

    @Provides
    fun provideTransactionDao(database: ArgentalDatabase): TransactionDao = database.transactionDao()

    @Provides
    fun provideLedgerEntryDao(database: ArgentalDatabase): LedgerEntryDao = database.ledgerEntryDao()

    @Provides
    fun provideBudgetProfileDao(database: ArgentalDatabase): BudgetProfileDao =
        database.budgetProfileDao()

    @Provides
    fun provideReconciliationDao(database: ArgentalDatabase): ReconciliationDao =
        database.reconciliationDao()

    @Provides
    fun provideRecurringScheduleDao(database: ArgentalDatabase): RecurringScheduleDao =
        database.recurringScheduleDao()

    @Provides
    fun provideCsvImportStagingDao(database: ArgentalDatabase): CsvImportStagingDao =
        database.csvImportStagingDao()

    @Provides
    fun provideImportBatchDao(database: ArgentalDatabase): ImportBatchDao =
        database.importBatchDao()

    @Provides
    fun provideCsvMappingProfileDao(database: ArgentalDatabase): CsvMappingProfileDao =
        database.csvMappingProfileDao()
}
