package com.example.vevyl.data.local.pojo

import androidx.room.Embedded
import androidx.room.Relation
import com.example.vevyl.data.local.entity.TransferEntity
import com.example.vevyl.data.local.entity.WalletEntity

data class TransferWithDetails(
    @Embedded val transfer: TransferEntity,
    @Relation(
        parentColumn = "source_wallet_id",
        entityColumn = "id"
    )
    val sourceWallet: WalletEntity,
    @Relation(
        parentColumn = "destination_wallet_id",
        entityColumn = "id"
    )
    val destinationWallet: WalletEntity
)
