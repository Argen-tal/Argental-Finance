package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus

@Entity(
    tableName = "recurring_schedules",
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
        Index(value = ["nextDueEpochDay"]),
        Index(value = ["sourceAccountId"]),
        Index(value = ["destinationAccountId"]),
        Index(value = ["categoryId"]),
        Index(value = ["isActive"])
    ]
)
data class RecurringScheduleEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val flowType: FlowType,
    val amountMinorUnits: Long,
    val sourceAccountId: String,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val frequency: RecurrenceFrequency,
    val nextDueEpochDay: Long,
    val lastConfirmedEpochDay: Long? = null,
    val isActive: Boolean = true,
    val note: String = "",
    val anchorDayOfMonth: Int = 1,
    val status: RecurringScheduleStatus =
        if (isActive) RecurringScheduleStatus.ACTIVE else RecurringScheduleStatus.PAUSED,
    val lastConfirmedDueEpochDay: Long? = null
)
