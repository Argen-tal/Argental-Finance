package com.argental.finance.perf.data

import com.argental.finance.data.local.ArgentalDatabase
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Perf-build-only helper that deletes a specific reconciliation audit row by exact ID
 * inside an active transaction when resetting demo-seeded data, without exposing deletion
 * in production DAOs or repositories.
 */
interface PerfReconciliationCleanup {
    suspend fun deleteReconciliationRecordById(recordId: String)
}

@Singleton
class RoomPerfReconciliationCleanup @Inject constructor(
    private val database: ArgentalDatabase
) : PerfReconciliationCleanup {

    override suspend fun deleteReconciliationRecordById(recordId: String) {
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM reconciliation_records WHERE id = ?",
            arrayOf(recordId)
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PerfSeederModule {

    @Binds
    @Singleton
    abstract fun bindPerfReconciliationCleanup(
        impl: RoomPerfReconciliationCleanup
    ): PerfReconciliationCleanup

    @Binds
    @Singleton
    abstract fun bindDemoSeederStateStore(
        impl: SharedPrefsDemoSeederStateStore
    ): DemoSeederStateStore
}
