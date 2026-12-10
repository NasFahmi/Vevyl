package com.example.vevyl.presentation.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
    val isLoading: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val budgetRepository: BudgetRepository,
    private val categoryRepository: CategoryRepository
) : ViewModel() {

    private val calendar = Calendar.getInstance()
    private val _selectedYear = MutableStateFlow(calendar.get(Calendar.YEAR))
    private val _selectedMonth = MutableStateFlow(calendar.get(Calendar.MONTH) + 1)

    val uiState: StateFlow<BudgetUiState> = combine(
        _selectedYear,
        _selectedMonth,
        categoryRepository.getCategoriesByType(CategoryType.EXPENSE)
    ) { year, month, categories ->
        Triple(year, month, categories)
    }.flatMapLatest { (year, month, categories) ->
        budgetRepository.getBudgetsForPeriod(year, month).map { budgets ->
            val totalLimit = budgets.sumOf { it.amountLimit }
            val totalSpent = budgets.sumOf { it.spentAmount }

            BudgetUiState(
                selectedYear = year,
                selectedMonth = month,
                budgets = budgets,
                expenseCategories = categories,
                totalBudgetLimit = totalLimit,
                totalSpent = totalSpent,
                isLoading = false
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
