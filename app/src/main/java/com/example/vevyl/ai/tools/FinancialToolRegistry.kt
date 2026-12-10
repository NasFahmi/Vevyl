package com.example.vevyl.ai.tools

import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class FinancialSummaryResult(
    val period: String,
    val totalIncome: Long,
    val totalExpense: Long,
    val netCashFlow: Long
)

data class CategoryExpenseResult(
    val categoryName: String,
    val totalExpense: Long
)

data class WalletBalanceResult(
    val walletName: String,
    val currentBalance: Long
)

data class BudgetStatusResult(
    val categoryName: String,
    val limit: Long,
    val spent: Long,
    val percentage: Int
)

data class ParsedTransactionProposal(
    val type: CategoryType,
    val amount: Long,
    val categoryName: String?,
    val walletName: String?,
    val description: String?
)

class FinancialToolRegistry(
    private val transactionRepository: TransactionRepository,
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository
) {

    suspend fun getFinancialSummaryForCurrentMonth(): FinancialSummaryResult {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startDate = calendar.timeInMillis
        val monthName = SimpleDateFormat("MMMM yyyy", Locale.forLanguageTag("id-ID")).format(calendar.time)
        calendar.add(Calendar.MONTH, 1)
        val endDate = calendar.timeInMillis - 1

        val income = transactionRepository.getTotalByPeriod(CategoryType.INCOME, startDate, endDate)
        val expense = transactionRepository.getTotalByPeriod(CategoryType.EXPENSE, startDate, endDate)

        return FinancialSummaryResult(
            period = monthName,
            totalIncome = income,
            totalExpense = expense,
            netCashFlow = income - expense
        )
    }

    suspend fun getExpensesByCategoryCurrentMonth(): List<CategoryExpenseResult> {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startDate = calendar.timeInMillis
        calendar.add(Calendar.MONTH, 1)
        val endDate = calendar.timeInMillis - 1

        val categories = categoryRepository.getCategoriesByType(CategoryType.EXPENSE).first()
        val list = mutableListOf<CategoryExpenseResult>()

        for (category in categories) {
            val total = transactionRepository.getTotalExpenseForCategory(category.id, startDate, endDate)
            if (total > 0) {
                list.add(CategoryExpenseResult(category.name, total))
            }
        }
        return list.sortedByDescending { it.totalExpense }
    }

    suspend fun getWalletBalances(): List<WalletBalanceResult> {
        val wallets = walletRepository.getActiveWallets().first()
        return wallets.map { WalletBalanceResult(it.name, it.currentBalance) }
    }

    suspend fun getBudgetStatusCurrentMonth(): List<BudgetStatusResult> {
        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1

        val budgets = budgetRepository.getBudgetsForPeriod(year, month).first()
        return budgets.map {
            val percentage = if (it.amountLimit > 0) ((it.spentAmount.toDouble() / it.amountLimit) * 100).toInt() else 0
            BudgetStatusResult(
                categoryName = it.categoryName ?: "Kategori",
                limit = it.amountLimit,
                spent = it.spentAmount,
                percentage = percentage
            )
        }
    }

    suspend fun parseNaturalLanguageTransaction(input: String): ParsedTransactionProposal? {
        val lower = input.lowercase()

        var amount = 0L
        val kRegex = Regex("""(\d+)\s*(k|rb|ribu)""", RegexOption.IGNORE_CASE)
        val kMatch = kRegex.find(lower)
        if (kMatch != null) {
            amount = kMatch.groupValues[1].toLongOrNull()?.times(1000L) ?: 0L
        } else {
            val digitRegex = Regex("""\b(\d+)\b""")
            val digitMatch = digitRegex.find(lower)
            if (digitMatch != null) {
                amount = digitMatch.groupValues[1].toLongOrNull() ?: 0L
            }
        }

        if (amount <= 0) return null

        val isIncome = lower.contains("gaji") || lower.contains("dapat") || lower.contains("terima") || lower.contains("masuk") || lower.contains("bonus")
        val type = if (isIncome) CategoryType.INCOME else CategoryType.EXPENSE

        val wallets = walletRepository.getActiveWallets().first()
        val matchedWallet = wallets.find { lower.contains(it.name.lowercase()) } ?: wallets.firstOrNull()

        val categories = categoryRepository.getCategoriesByType(type).first()
        val matchedCategory = categories.find { lower.contains(it.name.lowercase()) } ?: categories.firstOrNull()

        return ParsedTransactionProposal(
            type = type,
            amount = amount,
            categoryName = matchedCategory?.name,
            walletName = matchedWallet?.name,
            description = input
        )
    }
}
