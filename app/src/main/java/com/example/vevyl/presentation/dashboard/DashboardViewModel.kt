package com.example.vevyl.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class DashboardUiState(
    val wallets: List<Wallet> = emptyList(),
    val totalBalance: Long = 0,
    val monthlyIncome: Long = 0,
    val monthlyExpense: Long = 0,
    val netCashFlow: Long = 0,
    val recentTransactions: List<Transaction> = emptyList(),
    val isAiModelLoaded: Boolean = false,
    val activeModelName: String? = null,
    val isLoading: Boolean = false
)

class DashboardViewModel(
    private val walletRepository: WalletRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository,
    private val modelManager: ModelManager
) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = combine(
        walletRepository.getActiveWallets(),
        transactionRepository.getAllTransactions(),
        modelManager.modelsState
    ) { wallets, transactions, models ->
        val totalBalance = wallets.sumOf { it.currentBalance }
        val activeModel = models.find { it.isActive }

        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfMonth = calendar.timeInMillis
        calendar.add(Calendar.MONTH, 1)
        val endOfMonth = calendar.timeInMillis - 1

        val monthlyTransactions = transactions.filter {
            it.transactionDate in startOfMonth..endOfMonth
        }

        val income = monthlyTransactions.filter { it.type == CategoryType.INCOME }.sumOf { it.amount }
        val expense = monthlyTransactions.filter { it.type == CategoryType.EXPENSE }.sumOf { it.amount }

        DashboardUiState(
            wallets = wallets,
            totalBalance = totalBalance,
            monthlyIncome = income,
            monthlyExpense = expense,
            netCashFlow = income - expense,
            recentTransactions = transactions.take(5),
            isAiModelLoaded = activeModel?.isDownloaded == true,
            activeModelName = activeModel?.name,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState(isLoading = true)
    )

    fun applyInitialAllocation(initialBalance: Long, needsAmount: Long, wantsAmount: Long, savingsAmount: Long) {
        viewModelScope.launch {
            val wallets = walletRepository.getActiveWallets().first()
            val primaryWallet = wallets.firstOrNull() ?: return@launch

            val updatedWallet = primaryWallet.copy(
                initialBalance = initialBalance,
                currentBalance = initialBalance,
                updatedAt = System.currentTimeMillis()
            )
            walletRepository.updateWallet(updatedWallet)

            val calendar = Calendar.getInstance()
            val year = calendar.get(Calendar.YEAR)
            val month = calendar.get(Calendar.MONTH) + 1

            val categories = categoryRepository.getCategoriesByType(CategoryType.EXPENSE).first()

            val foodCat = categories.find { it.name.contains("Makanan", ignoreCase = true) }
            val billCat = categories.find { it.name.contains("Tagihan", ignoreCase = true) }
            val transportCat = categories.find { it.name.contains("Transportasi", ignoreCase = true) }
            val shopCat = categories.find { it.name.contains("Belanja", ignoreCase = true) }

            if (foodCat != null) {
                budgetRepository.saveBudget(Budget(categoryId = foodCat.id, year = year, month = month, amountLimit = (needsAmount * 0.6).toLong()))
            }
            if (billCat != null) {
                budgetRepository.saveBudget(Budget(categoryId = billCat.id, year = year, month = month, amountLimit = (needsAmount * 0.4).toLong()))
            }
            if (transportCat != null) {
                budgetRepository.saveBudget(Budget(categoryId = transportCat.id, year = year, month = month, amountLimit = (wantsAmount * 0.5).toLong()))
            }
            if (shopCat != null) {
                budgetRepository.saveBudget(Budget(categoryId = shopCat.id, year = year, month = month, amountLimit = (wantsAmount * 0.5).toLong()))
            }
        }
    }
}
