package com.example.vevyl.domain.repository

import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Transfer
import kotlinx.coroutines.flow.Flow

interface TransactionRepository {
    fun getAllTransactions(): Flow<List<Transaction>>
    fun getTransactionsByDateRange(startDate: Long, endDate: Long): Flow<List<Transaction>>
    fun getAllTransfers(): Flow<List<Transfer>>
    suspend fun addTransaction(transaction: Transaction): Result<Unit>
    suspend fun updateTransaction(oldTransaction: Transaction, newTransaction: Transaction): Result<Unit>
    suspend fun deleteTransaction(transaction: Transaction): Result<Unit>
    suspend fun addTransfer(transfer: Transfer): Result<Unit>
    suspend fun getTotalExpenseForCategory(categoryId: Long, startDate: Long, endDate: Long): Long
    suspend fun getTotalByPeriod(type: CategoryType, startDate: Long, endDate: Long): Long
}
