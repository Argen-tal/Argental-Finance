package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.TransactionOrigin

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceAccountId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["destinationAccountId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["occurredDateEpochDay"]),
        Index(value = ["flowType"]),
        Index(value = ["sourceAccountId"]),
        Index(value = ["destinationAccountId"]),
        Index(value = ["categoryId"]),
        Index(value = ["linkedGroupId"]),
        Index(value = ["origin"]),
        Index(value = ["importBatchId"]),
        Index(value = ["externalReference"])
    ]
)
data class TransactionEntity(
    @PrimaryKey
    val id: String,
    val flowType: FlowType,
    val amountMinorUnits: Long,
    val sourceAccountId: String,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val occurredDateEpochDay: Long,
    val note: String = "",
    val origin: TransactionOrigin = TransactionOrigin.STANDARD,
    val linkedGroupId: String? = null,
    val recurringScheduleId: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val reconciliationAccountDirection: LedgerDirection? = null,
    val importBatchId: String? = null,
    val modifiedAfterImport: Boolean = false,
    val externalReference: String? = null
)
