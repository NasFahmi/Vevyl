package com.example.vevyl.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.vevyl.data.local.entity.TransactionEntity
import com.example.vevyl.data.local.pojo.TransactionWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Transaction
    @Query("SELECT * FROM transactions ORDER BY transaction_date DESC, created_at DESC")
    fun getAllTransactionsWithDetails(): Flow<List<TransactionWithDetails>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getTransactionById(id: String): TransactionEntity?

    @Transaction
    @Query("SELECT * FROM transactions WHERE transaction_date >= :startDate AND transaction_date <= :endDate ORDER BY transaction_date DESC")
    fun getTransactionsByDateRange(startDate: Long, endDate: Long): Flow<List<TransactionWithDetails>>

    @Query("SELECT * FROM transactions WHERE wallet_id = :walletId")
    fun getTransactionsByWallet(walletId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT SUM(amount) FROM transactions WHERE category_id = :categoryId AND type = 'EXPENSE' AND transaction_date >= :startDate AND transaction_date <= :endDate")
    suspend fun getTotalExpenseForCategoryBetween(categoryId: Long, startDate: Long, endDate: Long): Long?

    @Query("SELECT SUM(amount) FROM transactions WHERE type = :type AND transaction_date >= :startDate AND transaction_date <= :endDate")
    suspend fun getTotalByPeriod(type: String, startDate: Long, endDate: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity)

    @Delete
    suspend fun deleteTransaction(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTransactionById(id: String)
}
