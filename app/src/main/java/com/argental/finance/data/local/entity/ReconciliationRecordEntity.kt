package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus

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
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["reversalTransactionId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["adjustmentTransactionId"]),
        Index(value = ["reversalTransactionId"]),
        Index(value = ["reconciledAtEpochMillis"]),
        Index(value = ["effectiveDateEpochDay"]),
        Index(value = ["status"])
    ]
)
data class ReconciliationRecordEntity(
    @PrimaryKey
    val id: String,
    val accountId: String,
    val reconciledAtEpochMillis: Long,
    val effectiveDateEpochDay: Long,
    val currencyCode: String,
    val calculatedBalanceMinorUnits: Long,
    val actualBalanceMinorUnits: Long,
    val discrepancyMinorUnits: Long,
    val reason: ReconciliationReason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
    val status: ReconciliationStatus = ReconciliationStatus.ADJUSTMENT_POSTED,
    val note: String = "",
    val adjustmentTransactionId: String? = null,
    val reversedAtEpochMillis: Long? = null,
    val reversalTransactionId: String? = null
)
