package com.example.vevyl.ai.planner

import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.first
import java.util.Calendar

/**
 * Persists an approved Personal Budgeting split into Room DB:
 * - Reserve buckets (e.g. Dana Darurat, Tabungan & Investasi) become dedicated Wallets.
 * - Spending buckets (e.g. Kebutuhan Pokok, Jajan, Transportasi) become Categories + Monthly Budgets,
 *   with their combined funds placed in the primary operational wallet so Total Balance stays exact.
 */
class PersonalBudgetApplier(
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository
) {

    suspend fun apply(totalIncome: Long, items: List<BudgetAllocationItem>) {
        if (totalIncome <= 0L || items.isEmpty()) return

        val now = System.currentTimeMillis()
        val existingWallets = walletRepository.getActiveWallets().first().toMutableList()
        val reserveItems = items.filter { it.bucket.kind == BudgetBucketKind.RESERVE_WALLET }
        val expenseItems = items.filter { it.bucket.kind == BudgetBucketKind.EXPENSE_BUDGET }

        // 1. Allocate Reserve/Saving buckets into dedicated Wallets
        var reserveTotal = 0L
        for (item in reserveItems) {
            if (item.amount <= 0L) continue
            reserveTotal += item.amount
            val existing = existingWallets.find { it.name.equals(item.bucket.name, ignoreCase = true) }
            if (existing != null) {
                val updated = existing.copy(
                    initialBalance = existing.initialBalance + item.amount,
                    currentBalance = existing.currentBalance + item.amount,
                    updatedAt = now
                )
                walletRepository.updateWallet(updated)
            } else {
                val newWallet = Wallet(
                    name = item.bucket.name,
                    type = "SAVINGS",
                    initialBalance = item.amount,
                    currentBalance = item.amount,
                    currency = "IDR",
                    icon = item.bucket.icon,
                    color = item.bucket.colorHex,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
                walletRepository.addWallet(newWallet)
            }
        }

        // 2. Allocate operational spending funds to primary wallet (e.g., Cash)
        val operationalTotal = (totalIncome - reserveTotal).coerceAtLeast(0L)
        if (operationalTotal > 0L) {
            val primaryWallet = existingWallets.find { it.name.equals("Cash", ignoreCase = true) }
                ?: existingWallets.firstOrNull { !it.type.equals("SAVINGS", ignoreCase = true) }
                ?: existingWallets.firstOrNull()

            if (primaryWallet != null) {
                walletRepository.updateWallet(
                    primaryWallet.copy(
                        initialBalance = primaryWallet.initialBalance + operationalTotal,
                        currentBalance = primaryWallet.currentBalance + operationalTotal,
                        updatedAt = now
                    )
                )
            } else {
                walletRepository.addWallet(
                    Wallet(
                        name = "Cash",
                        type = "CASH",
                        initialBalance = operationalTotal,
                        currentBalance = operationalTotal,
                        currency = "IDR",
                        icon = "payments",
                        color = "#4CAF50",
                        isActive = true,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }

        // 3. Create/match Expense Categories and save Monthly Budgets for each spending bucket
        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val existingCategories = categoryRepository.getCategoriesByType(CategoryType.EXPENSE).first().toMutableList()

        for (item in expenseItems) {
            if (item.amount <= 0L) continue
            val matchedCategory = findOrCreateExpenseCategory(item.bucket, existingCategories, now)
            val existingBudget = budgetRepository.getBudgetForCategory(matchedCategory.id, year, month)
            val newLimit = (existingBudget?.amountLimit ?: 0L) + item.amount
            budgetRepository.saveBudget(
                Budget(
                    id = existingBudget?.id ?: 0L,
                    categoryId = matchedCategory.id,
                    year = year,
                    month = month,
                    amountLimit = newLimit,
                    createdAt = existingBudget?.createdAt ?: now,
                    updatedAt = now
                )
            )
        }
    }

    private suspend fun findOrCreateExpenseCategory(
        bucket: BudgetBucketOption,
        existingCategories: MutableList<Category>,
        now: Long
    ): Category {
        // Exact match first (e.g. "Transportasi", or previously created "Jajan" / "Kebutuhan Pokok")
        existingCategories.find { it.name.equals(bucket.name, ignoreCase = true) }?.let { return it }

        // Smart match for known default categories where names share clear root
        val mappedExisting = when (bucket.id) {
            "transportasi" -> existingCategories.find { it.name.contains("Transportasi", ignoreCase = true) }
            "tagihan" -> existingCategories.find { it.name.contains("Tagihan", ignoreCase = true) }
            "hiburan" -> existingCategories.find { it.name.contains("Hiburan", ignoreCase = true) }
            else -> null
        }
        if (mappedExisting != null) return mappedExisting

        // Otherwise create a dedicated category (e.g. "Kebutuhan Pokok", "Jajan", or user's custom bucket)
        val newCategory = Category(
            name = bucket.name,
            type = CategoryType.EXPENSE,
            icon = bucket.icon,
            color = bucket.colorHex,
            isDefault = false,
            isActive = true,
            createdAt = now
        )
        val insertedId = categoryRepository.addCategory(newCategory)
        val saved = newCategory.copy(id = insertedId)
        existingCategories.add(saved)
        return saved
    }
}
