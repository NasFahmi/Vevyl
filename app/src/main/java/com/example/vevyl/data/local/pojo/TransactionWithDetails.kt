package com.example.vevyl.data.local.pojo

import androidx.room.Embedded
import androidx.room.Relation
import com.example.vevyl.data.local.entity.CategoryEntity
import com.example.vevyl.data.local.entity.TransactionEntity
import com.example.vevyl.data.local.entity.WalletEntity

data class TransactionWithDetails(
    @Embedded val transaction: TransactionEntity,
    @Relation(
        parentColumn = "wallet_id",
        entityColumn = "id"
    )
    val wallet: WalletEntity,
    @Relation(
        parentColumn = "category_id",
        entityColumn = "id"
    )
    val category: CategoryEntity?
)
