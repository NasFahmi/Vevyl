package com.example.vevyl.ai.tools

import com.example.vevyl.ai.planner.AlternativeOption
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import com.example.vevyl.presentation.common.CurrencyFormatter
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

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

data class ResourceCheckResult(
    val query: String,
    val found: Boolean,
    val sourceType: String, // "WALLET", "BUDGET", "NONE"
    val matchedWalletName: String? = null,
    val matchedCategoryName: String? = null,
    val availableAmount: Long = 0L,
    val limitAmount: Long? = null,
    val spentAmount: Long? = null,
    val isSufficient: Boolean = false,
    val detailMessage: String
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

    suspend fun getAvailableCategoryNames(type: CategoryType): List<String> {
        return categoryRepository.getCategoriesByType(type).first().map { it.name }
    }

    suspend fun resolveCategoryName(type: CategoryType, requestedName: String?): String? {
        val categories = categoryRepository.getCategoriesByType(type).first()
        if (categories.isEmpty()) return requestedName
        val query = requestedName?.trim()?.lowercase().orEmpty()
        if (query.isBlank()) return categories.firstOrNull()?.name

        return categories.find { it.name.equals(query, ignoreCase = true) }?.name
            ?: categories.find { it.name.lowercase().contains(query) || query.contains(it.name.lowercase()) }?.name
            ?: categories.firstOrNull { cat ->
                query.split(Regex("""[\s&,/]+""")).any { token ->
                    token.length >= 3 && cat.name.lowercase().contains(token)
                }
            }?.name
            ?: requestedName
    }

    suspend fun resolveWalletName(requestedName: String?): String? {
        val wallets = walletRepository.getActiveWallets().first()
        if (wallets.isEmpty()) return requestedName
        val query = requestedName?.trim()?.lowercase().orEmpty()
        if (query.isBlank()) return wallets.firstOrNull()?.name

        return wallets.find { it.name.equals(query, ignoreCase = true) }?.name
            ?: wallets.find { it.name.lowercase().contains(query) || query.contains(it.name.lowercase()) }?.name
            ?: wallets.firstOrNull()?.name
    }

    fun isAdvisoryOrHypotheticalQuery(input: String): Boolean {
        val lower = input.lowercase().trim()
        val advisoryMarkers = listOf(
            "?",
            "misal",
            "andai",
            "kalau",
            "jika",
            "ingin",
            "mau beli",
            "rencana",
            "kira kira",
            "kira-kira",
            "rekomendasi",
            "saran",
            "sebaiknya",
            "bagusnya",
            "cocok",
            "pakai bagian",
            "masuk kategori",
            "apakah",
            "berapa",
            "mana yang",
            "bolehkah",
            "cukup tidak",
            "cukup gak",
            "cukup ga"
        )
        return advisoryMarkers.any { lower.contains(it) }
    }

    suspend fun checkResourceAvailability(target: String?, requiredAmount: Long): ResourceCheckResult {
        val query = target?.trim().orEmpty()
        val lower = query.lowercase()
        val wallets = walletRepository.getActiveWallets().first()
        val calendar = Calendar.getInstance()
        val budgets = budgetRepository.getBudgetsForPeriod(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1
        ).first()

        // 1. Check exact or fuzzy match against Wallets first (e.g. "Dana Darurat", "Cash", "Jajan", "GoPay")
        val matchedWallet = if (lower.isNotBlank()) {
            wallets.find { it.name.equals(lower, ignoreCase = true) }
                ?: wallets.find { it.name.lowercase().contains(lower) || lower.contains(it.name.lowercase()) }
                ?: findWalletBySynonym(wallets, lower)
        } else {
            null
        }

        // 2. Check exact or fuzzy match against Monthly Budgets (e.g. "Jajan", "Makanan & Minuman", "Hiburan")
        val matchedBudget = if (lower.isNotBlank()) {
            budgets.find { it.categoryName.equals(lower, ignoreCase = true) }
                ?: budgets.find {
                    val name = it.categoryName?.lowercase().orEmpty()
                    name.isNotBlank() && (name.contains(lower) || lower.contains(name))
                }
                ?: findBudgetBySynonym(budgets, lower)
        } else {
            null
        }

        // Prefer Budget check when matched (and also verify a wallet can fund it),
        // unless the user specifically matched a Wallet directly and no exact budget matched.
        val exactWalletMatch = matchedWallet != null && matchedWallet.name.equals(lower, ignoreCase = true)
        if (matchedBudget != null && !exactWalletMatch) {
            val remainingBudget = (matchedBudget.amountLimit - matchedBudget.spentAmount).coerceAtLeast(0L)
            val fundingWallet = matchedWallet
                ?: wallets.maxByOrNull { it.currentBalance }
            val walletBalance = fundingWallet?.currentBalance ?: 0L
            val budgetSufficient = remainingBudget >= requiredAmount
            val walletSufficient = walletBalance >= requiredAmount
            val isSufficient = budgetSufficient && walletSufficient
            val catName = matchedBudget.categoryName ?: query

            val detail = when {
                isSufficient ->
                    "Anggaran $catName masih tersedia ${CurrencyFormatter.formatRupiah(remainingBudget)} " +
                        "(terpakai ${CurrencyFormatter.formatRupiah(matchedBudget.spentAmount)}/${CurrencyFormatter.formatRupiah(matchedBudget.amountLimit)}), " +
                        "dan saldo dompet ${fundingWallet?.name ?: "utama"} cukup (${CurrencyFormatter.formatRupiah(walletBalance)})."
                !budgetSufficient ->
                    "Anggaran $catName tersisa ${CurrencyFormatter.formatRupiah(remainingBudget)} " +
                        "(terpakai ${CurrencyFormatter.formatRupiah(matchedBudget.spentAmount)}/${CurrencyFormatter.formatRupiah(matchedBudget.amountLimit)}), " +
                        "tidak cukup untuk ${CurrencyFormatter.formatRupiah(requiredAmount)}."
                else ->
                    "Anggaran $catName masih cukup (${CurrencyFormatter.formatRupiah(remainingBudget)}), " +
                        "tetapi saldo dompet ${fundingWallet?.name ?: "utama"} hanya ${CurrencyFormatter.formatRupiah(walletBalance)}."
            }

            return ResourceCheckResult(
                query = query,
                found = true,
                sourceType = "BUDGET",
                matchedWalletName = fundingWallet?.name,
                matchedCategoryName = catName,
                availableAmount = minOf(remainingBudget, walletBalance),
                limitAmount = matchedBudget.amountLimit,
                spentAmount = matchedBudget.spentAmount,
                isSufficient = isSufficient,
                detailMessage = detail
            )
        }

        if (matchedWallet != null) {
            val isSufficient = matchedWallet.currentBalance >= requiredAmount
            val detail = if (isSufficient) {
                "Dompet ${matchedWallet.name} memiliki saldo ${CurrencyFormatter.formatRupiah(matchedWallet.currentBalance)} (mencukupi untuk ${CurrencyFormatter.formatRupiah(requiredAmount)})."
            } else {
                "Saldo dompet ${matchedWallet.name} hanya ${CurrencyFormatter.formatRupiah(matchedWallet.currentBalance)}, tidak cukup untuk ${CurrencyFormatter.formatRupiah(requiredAmount)}."
            }
            return ResourceCheckResult(
                query = query,
                found = true,
                sourceType = "WALLET",
                matchedWalletName = matchedWallet.name,
                matchedCategoryName = matchedBudget?.categoryName,
                availableAmount = matchedWallet.currentBalance,
                isSufficient = isSufficient,
                detailMessage = detail
            )
        }

        return ResourceCheckResult(
            query = query.ifBlank { "Sumber dana" },
            found = false,
            sourceType = "NONE",
            availableAmount = 0L,
            isSufficient = false,
            detailMessage = "Pos anggaran maupun dompet '$query' tidak ditemukan di database saat ini."
        )
    }

    private fun findWalletBySynonym(
        wallets: List<com.example.vevyl.domain.model.Wallet>,
        lower: String
    ): com.example.vevyl.domain.model.Wallet? {
        val emergencyKeywords = listOf("darurat", "emergency", "cadangan", "tabungan", "saving")
        if (emergencyKeywords.any { lower.contains(it) }) {
            return wallets.find { w ->
                val wn = w.name.lowercase()
                emergencyKeywords.any { wn.contains(it) }
            }
        }
        return null
    }

    private fun findBudgetBySynonym(
        budgets: List<com.example.vevyl.domain.model.Budget>,
        lower: String
    ): com.example.vevyl.domain.model.Budget? {
        val foodSnackKeywords = listOf("jajan", "kopi", "makan", "minum", "cemilan", "snack", "food", "ngopi", "es krim", "ice")
        if (foodSnackKeywords.any { lower.contains(it) }) {
            return budgets.find { b ->
                val bn = b.categoryName?.lowercase().orEmpty()
                bn.contains("jajan") || bn.contains("makan") || bn.contains("food") || bn.contains("minum")
            }
        }
        val transportKeywords = listOf("transport", "bensin", "ojol", "gojek", "grab", "parkir")
        if (transportKeywords.any { lower.contains(it) }) {
            return budgets.find { b -> b.categoryName?.lowercase()?.contains("transport") == true }
        }
        val entertainmentKeywords = listOf("hiburan", "nonton", "game", "hangout", "main")
        if (entertainmentKeywords.any { lower.contains(it) }) {
            return budgets.find { b -> b.categoryName?.lowercase()?.contains("hiburan") == true }
        }
        return null
    }

    suspend fun findAlternativeOptions(
        requiredAmount: Long,
        excludeNames: Set<String> = emptySet()
    ): List<AlternativeOption> {
        val excludedLower = excludeNames.map { it.lowercase() }.toSet()
        val wallets = walletRepository.getActiveWallets().first()
        val calendar = Calendar.getInstance()
        val budgets = budgetRepository.getBudgetsForPeriod(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1
        ).first()

        val options = mutableListOf<AlternativeOption>()

        for (wallet in wallets) {
            if (wallet.currentBalance >= requiredAmount && wallet.name.lowercase() !in excludedLower) {
                options.add(
                    AlternativeOption(
                        label = "Dompet ${wallet.name} (${CurrencyFormatter.formatRupiah(wallet.currentBalance)})",
                        walletName = wallet.name,
                        categoryName = null,
                        availableAmount = wallet.currentBalance
                    )
                )
            }
        }

        val bestWallet = wallets.maxByOrNull { it.currentBalance }
        if (bestWallet != null && bestWallet.currentBalance >= requiredAmount) {
            for (budget in budgets) {
                val catName = budget.categoryName ?: continue
                val remaining = budget.amountLimit - budget.spentAmount
                if (remaining >= requiredAmount && catName.lowercase() !in excludedLower) {
                    options.add(
                        AlternativeOption(
                            label = "Anggaran $catName (sisa ${CurrencyFormatter.formatRupiah(remaining)})",
                            walletName = bestWallet.name,
                            categoryName = catName,
                            availableAmount = remaining
                        )
                    )
                }
            }
        }

        return options.distinctBy { "${it.walletName}|${it.categoryName}" }.take(4)
    }

    suspend fun executeTransactionDirect(
        type: CategoryType,
        amount: Long,
        categoryName: String?,
        walletName: String?,
        description: String?
    ): Result<Transaction> {
        val wallets = walletRepository.getActiveWallets().first()
        val categories = categoryRepository.getCategoriesByType(type).first()

        val resolvedWalletName = resolveWalletName(walletName)
        val wallet = wallets.find { it.name.equals(resolvedWalletName, ignoreCase = true) }
            ?: wallets.firstOrNull()
            ?: return Result.failure(IllegalStateException("Tidak ada dompet aktif di database."))

        val resolvedCategoryName = resolveCategoryName(type, categoryName)
        val category = categories.find { it.name.equals(resolvedCategoryName, ignoreCase = true) }
            ?: categories.firstOrNull()

        val transaction = Transaction(
            id = UUID.randomUUID().toString(),
            walletId = wallet.id,
            categoryId = category?.id,
            type = type,
            amount = amount,
            description = description,
            transactionDate = System.currentTimeMillis(),
            walletName = wallet.name,
            categoryName = category?.name
        )

        val result = transactionRepository.addTransaction(transaction)
        return if (result.isSuccess) {
            Result.success(transaction)
        } else {
            Result.failure(result.exceptionOrNull() ?: IllegalStateException("Gagal menyimpan transaksi."))
        }
    }

    suspend fun undoTransaction(transaction: Transaction): Result<Unit> {
        return transactionRepository.deleteTransaction(transaction)
    }

    suspend fun parseNaturalLanguageTransaction(input: String): ParsedTransactionProposal? {
        val lower = input.lowercase()

        var amount = 0L
        val jtRegex = Regex("""(?<![a-zA-Z0-9])(\d+(?:[.,]\d+)?)\s*(jt|juta)(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
        val jtMatch = jtRegex.find(lower)
        val kRegex = Regex("""(?<![a-zA-Z0-9])(\d+(?:[.,]\d+)?)\s*(k|rb|ribu)(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
        val kMatch = kRegex.find(lower)
        if (jtMatch != null) {
            amount = ((jtMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0) * 1_000_000.0).toLong()
        } else if (kMatch != null) {
            amount = ((kMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0) * 1_000.0).toLong()
        } else {
            val digitRegex = Regex("""\b(\d{4,})\b""")
            val digitMatch = digitRegex.find(lower.replace(".", ""))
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
