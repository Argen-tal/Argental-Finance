package com.argental.finance.data.local

import androidx.room.withTransaction
import javax.inject.Inject

interface TransactionRunner {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
}

class RoomTransactionRunner @Inject constructor(
    private val database: ArgentalDatabase
) : TransactionRunner {
    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        return database.withTransaction {
            block()
        }
    }
}
