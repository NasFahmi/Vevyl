package com.example.vevyl.data.repository

import androidx.room.withTransaction
import com.example.vevyl.data.local.VevylDatabase
import com.example.vevyl.data.mapper.toDomain
import com.example.vevyl.data.mapper.toEntity
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Transfer
import com.example.vevyl.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TransactionRepositoryImpl(
    private val database: VevylDatabase
) : TransactionRepository {

    private val transactionDao = database.transactionDao()
    private val transferDao = database.transferDao()
    private val walletDao = database.walletDao()

    override fun getAllTransactions(): Flow<List<Transaction>> {
        return transactionDao.getAllTransactionsWithDetails().map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun getTransactionsByDateRange(startDate: Long, endDate: Long): Flow<List<Transaction>> {
        return transactionDao.getTransactionsByDateRange(startDate, endDate).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun getAllTransfers(): Flow<List<Transfer>> {
        return transferDao.getAllTransfersWithDetails().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun addTransaction(transaction: Transaction): Result<Unit> {
        if (transaction.amount <= 0) {
            return Result.failure(IllegalArgumentException("Amount must be greater than zero."))
        }

        return try {
            database.withTransaction {
                val wallet = walletDao.getWalletByIdDirect(transaction.walletId)
                    ?: throw IllegalArgumentException("Wallet not found.")

                val newBalance = when (transaction.type) {
                    CategoryType.INCOME -> wallet.currentBalance + transaction.amount
                    CategoryType.EXPENSE -> wallet.currentBalance - transaction.amount
                }

                walletDao.updateBalance(wallet.id, newBalance)
                transactionDao.insertTransaction(transaction.toEntity())
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateTransaction(
        oldTransaction: Transaction,
        newTransaction: Transaction
    ): Result<Unit> {
        if (newTransaction.amount <= 0) {
            return Result.failure(IllegalArgumentException("Amount must be greater than zero."))
        }

        return try {
            database.withTransaction {
                val oldWallet = walletDao.getWalletByIdDirect(oldTransaction.walletId)
                    ?: throw IllegalArgumentException("Old wallet not found.")

                val revertedBalance = when (oldTransaction.type) {
                    CategoryType.INCOME -> oldWallet.currentBalance - oldTransaction.amount
                    CategoryType.EXPENSE -> oldWallet.currentBalance + oldTransaction.amount
                }
                walletDao.updateBalance(oldWallet.id, revertedBalance)

                val targetWallet = if (newTransaction.walletId == oldWallet.id) {
                    walletDao.getWalletByIdDirect(newTransaction.walletId)!!
                } else {
                    walletDao.getWalletByIdDirect(newTransaction.walletId)
                        ?: throw IllegalArgumentException("New wallet not found.")
                }

                val finalBalance = when (newTransaction.type) {
                    CategoryType.INCOME -> targetWallet.currentBalance + newTransaction.amount
                    CategoryType.EXPENSE -> targetWallet.currentBalance - newTransaction.amount
                }
                walletDao.updateBalance(targetWallet.id, finalBalance)

                transactionDao.updateTransaction(newTransaction.toEntity())
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteTransaction(transaction: Transaction): Result<Unit> {
        return try {
            database.withTransaction {
                val wallet = walletDao.getWalletByIdDirect(transaction.walletId)
                if (wallet != null) {
                    val newBalance = when (transaction.type) {
                        CategoryType.INCOME -> wallet.currentBalance - transaction.amount
                        CategoryType.EXPENSE -> wallet.currentBalance + transaction.amount
                    }
                    walletDao.updateBalance(wallet.id, newBalance)
                }
                transactionDao.deleteTransaction(transaction.toEntity())
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun addTransfer(transfer: Transfer): Result<Unit> {
        if (transfer.amount <= 0) {
            return Result.failure(IllegalArgumentException("Amount must be greater than zero."))
        }
        if (transfer.sourceWalletId == transfer.destinationWalletId) {
            return Result.failure(IllegalArgumentException("Source and destination wallets must be different."))
        }

        return try {
            database.withTransaction {
                val sourceWallet = walletDao.getWalletByIdDirect(transfer.sourceWalletId)
                    ?: throw IllegalArgumentException("Source wallet not found.")
                val destWallet = walletDao.getWalletByIdDirect(transfer.destinationWalletId)
                    ?: throw IllegalArgumentException("Destination wallet not found.")

                walletDao.updateBalance(sourceWallet.id, sourceWallet.currentBalance - transfer.amount)
                walletDao.updateBalance(destWallet.id, destWallet.currentBalance + transfer.amount)

                transferDao.insertTransfer(transfer.toEntity())
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getTotalExpenseForCategory(
        categoryId: Long,
        startDate: Long,
        endDate: Long
    ): Long {
        return transactionDao.getTotalExpenseForCategoryBetween(categoryId, startDate, endDate) ?: 0L
    }

    override suspend fun getTotalByPeriod(
        type: CategoryType,
        startDate: Long,
        endDate: Long
    ): Long {
        return transactionDao.getTotalByPeriod(type.name, startDate, endDate) ?: 0L
    }
}
