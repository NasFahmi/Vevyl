package com.example.vevyl.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "transfers",
    foreignKeys = [
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_wallet_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["destination_wallet_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index("source_wallet_id"),
        Index("destination_wallet_id"),
        Index("transaction_date")
    ]
)
data class TransferEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "source_wallet_id")
    val sourceWalletId: Long,
    @ColumnInfo(name = "destination_wallet_id")
    val destinationWalletId: Long,
    val amount: Long,
    val description: String?,
    @ColumnInfo(name = "transaction_date")
    val transactionDate: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
)
