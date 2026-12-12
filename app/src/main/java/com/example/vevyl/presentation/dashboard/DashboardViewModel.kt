package com.example.vevyl.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.BudgetAllocationItem
import com.example.vevyl.ai.planner.BudgetBucketOption
import com.example.vevyl.ai.planner.BudgetRecommendationResult
import com.example.vevyl.ai.planner.PersonalBudgetAllocator
import com.example.vevyl.ai.planner.PersonalBudgetApplier
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val isLoading: Boolean = false,
    val isGeneratingBudgetPlan: Boolean = false,
    val budgetRecommendation: BudgetRecommendationResult? = null
)

class DashboardViewModel(
    private val walletRepository: WalletRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository,
    private val modelManager: ModelManager,
    private val localLLMEngine: LocalLLMEngine? = null
) : ViewModel() {

    private val budgetAllocator = PersonalBudgetAllocator(localLLMEngine)
    private val budgetApplier = PersonalBudgetApplier(
        walletRepository = walletRepository,
        categoryRepository = categoryRepository,
        budgetRepository = budgetRepository
    )

    private val _isGeneratingBudgetPlan = MutableStateFlow(false)
    private val _budgetRecommendation = MutableStateFlow<BudgetRecommendationResult?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        walletRepository.getActiveWallets(),
        transactionRepository.getAllTransactions(),
        modelManager.modelsState,
        _isGeneratingBudgetPlan,
        _budgetRecommendation
    ) { wallets, transactions, models, isGenerating, recommendation ->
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
            isLoading = false,
            isGeneratingBudgetPlan = isGenerating,
            budgetRecommendation = recommendation
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState(isLoading = true)
    )

    fun generateBudgetRecommendation(totalIncome: Long, selectedBuckets: List<BudgetBucketOption>) {
        if (totalIncome <= 0L || selectedBuckets.isEmpty()) return
        viewModelScope.launch {
            _isGeneratingBudgetPlan.value = true
            try {
                val result = budgetAllocator.recommend(totalIncome, selectedBuckets)
                _budgetRecommendation.value = result
            } finally {
                _isGeneratingBudgetPlan.value = false
            }
        }
    }

    fun clearBudgetRecommendation() {
        _budgetRecommendation.value = null
    }

    fun applyPersonalBudgetSplit(totalIncome: Long, items: List<BudgetAllocationItem>) {
        viewModelScope.launch {
            budgetApplier.apply(totalIncome, items)
            _budgetRecommendation.value = null
        }
    }
}
