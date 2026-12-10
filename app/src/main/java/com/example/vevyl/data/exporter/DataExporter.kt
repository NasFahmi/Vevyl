package com.example.vevyl.data.exporter

import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VevylBackupData(
    val version: String = "1.0",
    val exportedAt: Long = System.currentTimeMillis(),
    val walletCount: Int,
    val transactionCount: Int,
    val wallets: List<WalletBackupModel>,
    val categories: List<CategoryBackupModel>,
    val transactions: List<TransactionBackupModel>
)

@Serializable
data class WalletBackupModel(
    val id: Long,
    val name: String,
    val type: String,
    val currentBalance: Long
)

@Serializable
data class CategoryBackupModel(
    val id: Long,
    val name: String,
    val type: String
)

@Serializable
data class TransactionBackupModel(
    val id: String,
    val walletId: Long,
    val categoryId: Long?,
    val type: String,
    val amount: Long,
    val description: String?,
    val date: Long
)

class DataExporter(
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository
) {
    private val json = Json { prettyPrint = true }

    suspend fun exportDataToJson(): String {
        val wallets = walletRepository.getAllWallets().first()
        val categories = categoryRepository.getAllCategories().first()
        val transactions = transactionRepository.getAllTransactions().first()

        val backup = VevylBackupData(
            walletCount = wallets.size,
            transactionCount = transactions.size,
            wallets = wallets.map { WalletBackupModel(it.id, it.name, it.type, it.currentBalance) },
            categories = categories.map { CategoryBackupModel(it.id, it.name, it.type.name) },
            transactions = transactions.map {
                TransactionBackupModel(
                    id = it.id,
                    walletId = it.walletId,
                    categoryId = it.categoryId,
                    type = it.type.name,
                    amount = it.amount,
                    description = it.description,
                    date = it.transactionDate
                )
            }
        )

        return json.encodeToString(backup)
    }
}
