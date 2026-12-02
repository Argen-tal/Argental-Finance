package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reconciliation_records",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["adjustmentTransactionId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["adjustmentTransactionId"]),
        Index(value = ["reconciledAtEpochMillis"])
    ]
)
data class ReconciliationRecordEntity(
    @PrimaryKey
    val id: String,
    val accountId: String,
    val reconciledAtEpochMillis: Long,
    val calculatedBalanceMinorUnits: Long,
    val actualBalanceMinorUnits: Long,
    val discrepancyMinorUnits: Long,
    val adjustmentTransactionId: String? = null
)
