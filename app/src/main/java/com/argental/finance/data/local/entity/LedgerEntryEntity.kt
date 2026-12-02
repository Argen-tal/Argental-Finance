package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.LedgerAccountKind
import com.argental.finance.domain.model.LedgerDirection

@Entity(
    tableName = "ledger_entries",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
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
        Index(value = ["transactionId", "entryIndex"], unique = true),
        Index(value = ["accountId"]),
        Index(value = ["categoryId"]),
        Index(value = ["occurredDateEpochDay"])
    ]
)
data class LedgerEntryEntity(
    @PrimaryKey
    val id: String,
    val transactionId: String,
    val entryIndex: Int,
    val ledgerAccountKind: LedgerAccountKind,
    val accountId: String? = null,
    val categoryId: String? = null,
    val direction: LedgerDirection,
    val amountMinorUnits: Long,
    val occurredDateEpochDay: Long
)
