package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType

@Entity(
    tableName = "categories",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentCategoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["parentCategoryId"]),
        Index(value = ["flowType"]),
        Index(value = ["isArchived"])
    ]
)
data class CategoryEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val parentCategoryId: String?,
    val flowType: FlowType,
    val economicClassification: EconomicClassification?,
    val isSystem: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0
)
