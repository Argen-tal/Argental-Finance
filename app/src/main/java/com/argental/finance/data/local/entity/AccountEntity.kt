package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.AccountType

@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["type"]),
        Index(value = ["isArchived"])
    ]
)
data class AccountEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val type: AccountType,
    val currencyCode: String,
    val openingBalanceMinorUnits: Long,
    val currentBalanceMinorUnits: Long,
    val lastReconciledAtEpochMillis: Long? = null,
    val lastReconciledBalanceMinorUnits: Long? = null,
    val isArchived: Boolean = false,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long
)
