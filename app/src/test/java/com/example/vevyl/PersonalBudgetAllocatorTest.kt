package com.example.vevyl

import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.BudgetBucketKind
import com.example.vevyl.ai.planner.BudgetBucketOption
import com.example.vevyl.ai.planner.PersonalBudgetAllocator
import com.example.vevyl.ai.planner.PersonalBudgetApplier
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalBudgetAllocatorTest {

    @Test
    fun llmRecommendation_normalizesPercentagesTo100AndExactIncomeTotal() = runBlocking {
        val selected = PersonalBudgetAllocator.PRESET_BUCKETS.filter {
            it.id in PersonalBudgetAllocator.DEFAULT_SELECTED_IDS
        }

        // Deliberately return percentages summing to 105 to test normalization guard
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                return """
                    {
                      "advice": "Pembagian ini pas banget buat gaji 5 juta biar kebutuhan aman dan tabungan tetap jalan!",
                      "allocations": [
                        {"name": "Kebutuhan Pokok", "percentage": 45, "reason": "Prioritas utama kebutuhan harian."},
                        {"name": "Tabungan & Investasi", "percentage": 25, "reason": "Biar aset bertumbuh rutin."},
                        {"name": "Dana Darurat", "percentage": 20, "reason": "Bantalan kalau ada kondisi mendadak."},
                        {"name": "Jajan", "percentage": 15, "reason": "Biar tetap bisa ngopi tanpa ganggu pos utama."}
                      ]
                    }
                """.trimIndent()
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val allocator = PersonalBudgetAllocator(fakeLlm)
        val result = allocator.recommend(totalIncome = 5_000_000L, selectedBuckets = selected)

        assertTrue(result.generatedByLlm)
        assertEquals(4, result.items.size)
        assertEquals(100, result.items.sumOf { it.percentage })
        assertEquals(5_000_000L, result.items.sumOf { it.amount })
        assertTrue(result.aiAdvice.contains("5 juta"))
    }

    @Test
    fun fallbackRecommendation_supportsCustomBucketsAndExactSum() = runBlocking {
        val selected = PersonalBudgetAllocator.PRESET_BUCKETS.take(3) + BudgetBucketOption(
            id = "custom_skincare",
            name = "Skincare",
            kind = BudgetBucketKind.EXPENSE_BUDGET,
            defaultWeight = 10,
            icon = "category",
            colorHex = "#607D8B",
            isCustom = true
        )

        val allocator = PersonalBudgetAllocator(llmEngine = null)
        val result = allocator.recommend(totalIncome = 3_333_333L, selectedBuckets = selected)

        assertFalse(result.generatedByLlm)
        assertEquals(4, result.items.size)
        assertEquals(100, result.items.sumOf { it.percentage })
        assertEquals(3_333_333L, result.items.sumOf { it.amount })
        assertTrue(result.items.any { it.bucket.name == "Skincare" })
    }

    @Test
    fun budgetApplier_createsReserveWalletsAndExpenseBudgetsWithExactTotalBalance() = runBlocking {
        val wallets = mutableListOf(
            Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 0L, currentBalance = 0L)
        )
        val categories = mutableListOf(
            Category(id = 1L, name = "Makanan & Minuman", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336")
        )
        val budgets = mutableListOf<Budget>()

        val walletRepo = object : WalletRepository {
            override fun getActiveWallets(): Flow<List<Wallet>> = flowOf(wallets)
            override fun getAllWallets(): Flow<List<Wallet>> = flowOf(wallets)
            override fun getWalletById(id: Long): Flow<Wallet?> = flowOf(wallets.find { it.id == id })
            override suspend fun addWallet(wallet: Wallet): Long {
                val id = (wallets.maxOfOrNull { it.id } ?: 0L) + 1L
                wallets.add(wallet.copy(id = id))
                return id
            }
            override suspend fun updateWallet(wallet: Wallet) {
                val idx = wallets.indexOfFirst { it.id == wallet.id }
                if (idx >= 0) wallets[idx] = wallet
            }
            override suspend fun deleteWallet(wallet: Wallet) {
                wallets.removeIf { it.id == wallet.id }
            }
        }
        val categoryRepo = object : CategoryRepository {
            override fun getAllCategories(): Flow<List<Category>> = flowOf(categories)
            override fun getCategoriesByType(type: CategoryType): Flow<List<Category>> =
                flowOf(categories.filter { it.type == type })
            override suspend fun getCategoryById(id: Long): Category? = categories.find { it.id == id }
            override suspend fun addCategory(category: Category): Long {
                val id = (categories.maxOfOrNull { it.id } ?: 0L) + 1L
                categories.add(category.copy(id = id))
                return id
            }
            override suspend fun updateCategory(category: Category) {}
            override suspend fun deleteCategory(category: Category) {}
        }
        val budgetRepo = object : BudgetRepository {
            override fun getBudgetsForPeriod(year: Int, month: Int): Flow<List<Budget>> = flowOf(budgets)
            override suspend fun getBudgetForCategory(categoryId: Long, year: Int, month: Int): Budget? =
                budgets.find { it.categoryId == categoryId && it.year == year && it.month == month }
            override suspend fun saveBudget(budget: Budget): Long {
                val idx = budgets.indexOfFirst { it.id != 0L && it.id == budget.id }
                return if (idx >= 0) {
                    budgets[idx] = budget
                    budget.id
                } else {
                    val id = (budgets.maxOfOrNull { it.id } ?: 0L) + 1L
                    budgets.add(budget.copy(id = id))
                    id
                }
            }
            override suspend fun deleteBudget(budget: Budget) {}
        }

        val selected = PersonalBudgetAllocator.PRESET_BUCKETS.filter {
            it.id in PersonalBudgetAllocator.DEFAULT_SELECTED_IDS
        }
        val recommendation = PersonalBudgetAllocator().recommend(5_000_000L, selected)

        val applier = PersonalBudgetApplier(walletRepo, categoryRepo, budgetRepo)
        applier.apply(5_000_000L, recommendation.items)

        // Sum of all wallet balances (Cash + Dana Darurat + Tabungan & Investasi) must equal 5,000,000
        assertEquals(5_000_000L, wallets.sumOf { it.currentBalance })
        assertTrue(wallets.any { it.name == "Dana Darurat" && it.currentBalance > 0L })
        assertTrue(wallets.any { it.name == "Tabungan & Investasi" && it.currentBalance > 0L })
        // Spending categories (Kebutuhan Pokok & Jajan) must be created and budgeted
        assertTrue(categories.any { it.name == "Kebutuhan Pokok" })
        assertTrue(categories.any { it.name == "Jajan" })
        assertEquals(2, budgets.size)
    }
}
