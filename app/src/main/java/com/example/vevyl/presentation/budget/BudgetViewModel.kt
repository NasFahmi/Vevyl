package com.example.vevyl.presentation.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.BudgetAllocationItem
import com.example.vevyl.ai.planner.BudgetBucketOption
import com.example.vevyl.ai.planner.BudgetRecommendationResult
import com.example.vevyl.ai.planner.PersonalBudgetAllocator
import com.example.vevyl.ai.planner.PersonalBudgetApplier
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class BudgetUiState(
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val budgets: List<Budget> = emptyList(),
    val expenseCategories: List<Category> = emptyList(),
    val totalBudgetLimit: Long = 0,
    val totalSpent: Long = 0,
    val isLoading: Boolean = false,
    val isAiModelLoaded: Boolean = false,
    val activeModelName: String? = null,
    val isGeneratingBudgetPlan: Boolean = false,
    val budgetRecommendation: BudgetRecommendationResult? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val budgetRepository: BudgetRepository,
    private val categoryRepository: CategoryRepository,
    private val walletRepository: WalletRepository? = null,
    private val modelManager: ModelManager? = null,
    private val localLLMEngine: LocalLLMEngine? = null
) : ViewModel() {

    private val budgetAllocator = PersonalBudgetAllocator(localLLMEngine)
    private val budgetApplier = walletRepository?.let { wRepo ->
        PersonalBudgetApplier(
            walletRepository = wRepo,
            categoryRepository = categoryRepository,
            budgetRepository = budgetRepository
        )
    }

    private val calendar = Calendar.getInstance()
    private val _selectedYear = MutableStateFlow(calendar.get(Calendar.YEAR))
    private val _selectedMonth = MutableStateFlow(calendar.get(Calendar.MONTH) + 1)
    private val _isGeneratingBudgetPlan = MutableStateFlow(false)
    private val _budgetRecommendation = MutableStateFlow<BudgetRecommendationResult?>(null)

    private val modelsFlow = modelManager?.modelsState ?: flowOf(emptyList())

    val uiState: StateFlow<BudgetUiState> = combine(
        _selectedYear,
        _selectedMonth,
        categoryRepository.getCategoriesByType(CategoryType.EXPENSE)
    ) { year, month, categories ->
        Triple(year, month, categories)
    }.flatMapLatest { (year, month, categories) ->
        combine(
            budgetRepository.getBudgetsForPeriod(year, month),
            modelsFlow,
            _isGeneratingBudgetPlan,
            _budgetRecommendation
        ) { budgets, models, isGenerating, recommendation ->
            val totalLimit = budgets.sumOf { it.amountLimit }
            val totalSpent = budgets.sumOf { it.spentAmount }
            val activeModel = models.find { it.isActive }

            BudgetUiState(
                selectedYear = year,
                selectedMonth = month,
                budgets = budgets,
                expenseCategories = categories,
                totalBudgetLimit = totalLimit,
                totalSpent = totalSpent,
                isLoading = false,
                isAiModelLoaded = activeModel?.isDownloaded == true,
                activeModelName = activeModel?.name,
                isGeneratingBudgetPlan = isGenerating,
                budgetRecommendation = recommendation
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BudgetUiState(isLoading = true)
    )

    fun changePeriod(year: Int, month: Int) {
        _selectedYear.value = year
        _selectedMonth.value = month
    }

    fun generateBudgetRecommendation(totalIncome: Long, selectedBuckets: List<BudgetBucketOption>) {
        if (totalIncome <= 0L || selectedBuckets.isEmpty()) return
        viewModelScope.launch {
            _isGeneratingBudgetPlan.value = true
            try {
                _budgetRecommendation.value = budgetAllocator.recommend(totalIncome, selectedBuckets)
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
            budgetApplier?.apply(totalIncome, items)
            _budgetRecommendation.value = null
        }
    }

    fun saveBudget(categoryId: Long, amountLimit: Long) {
        viewModelScope.launch {
            val currentYear = _selectedYear.value
            val currentMonth = _selectedMonth.value
            val existing = budgetRepository.getBudgetForCategory(categoryId, currentYear, currentMonth)

            val budgetToSave = Budget(
                id = existing?.id ?: 0,
                categoryId = categoryId,
                year = currentYear,
                month = currentMonth,
                amountLimit = amountLimit
            )
            budgetRepository.saveBudget(budgetToSave)
        }
    }

    fun deleteBudget(budget: Budget) {
        viewModelScope.launch {
            budgetRepository.deleteBudget(budget)
        }
    }
}
