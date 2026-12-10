package com.example.vevyl.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.vevyl.data.local.entity.TransferEntity
import com.example.vevyl.data.local.pojo.TransferWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface TransferDao {
    @Transaction
    @Query("SELECT * FROM transfers ORDER BY transaction_date DESC, created_at DESC")
    fun getAllTransfersWithDetails(): Flow<List<TransferWithDetails>>

    @Query("SELECT * FROM transfers WHERE id = :id")
    suspend fun getTransferById(id: String): TransferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransfer(transfer: TransferEntity)

    @Delete
    suspend fun deleteTransfer(transfer: TransferEntity)
}
