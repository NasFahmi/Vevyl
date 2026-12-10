package com.example.vevyl.data.repository

import com.example.vevyl.data.local.dao.BudgetDao
import com.example.vevyl.data.local.dao.CategoryDao
import com.example.vevyl.data.local.dao.TransactionDao
import com.example.vevyl.data.mapper.toDomain
import com.example.vevyl.data.mapper.toEntity
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.repository.BudgetRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Calendar

class BudgetRepositoryImpl(
    private val budgetDao: BudgetDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao
) : BudgetRepository {

    override fun getBudgetsForPeriod(year: Int, month: Int): Flow<List<Budget>> {
        return budgetDao.getBudgetsForPeriod(year, month).map { entities ->
            val calendar = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startDate = calendar.timeInMillis
            calendar.add(Calendar.MONTH, 1)
            val endDate = calendar.timeInMillis - 1

            entities.map { entity ->
                val category = categoryDao.getCategoryById(entity.categoryId)
                val spent = transactionDao.getTotalExpenseForCategoryBetween(entity.categoryId, startDate, endDate) ?: 0L
                entity.toDomain(
                    categoryName = category?.name,
                    categoryIcon = category?.icon,
                    categoryColor = category?.color,
                    spentAmount = spent
                )
            }
        }
    }

    override suspend fun getBudgetForCategory(categoryId: Long, year: Int, month: Int): Budget? {
        val entity = budgetDao.getBudgetByCategoryAndPeriod(categoryId, year, month) ?: return null
        val category = categoryDao.getCategoryById(categoryId)

        val calendar = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startDate = calendar.timeInMillis
        calendar.add(Calendar.MONTH, 1)
        val endDate = calendar.timeInMillis - 1

        val spent = transactionDao.getTotalExpenseForCategoryBetween(categoryId, startDate, endDate) ?: 0L

        return entity.toDomain(
            categoryName = category?.name,
            categoryIcon = category?.icon,
            categoryColor = category?.color,
            spentAmount = spent
        )
    }

    override suspend fun saveBudget(budget: Budget): Long {
        return budgetDao.insertBudget(budget.toEntity())
    }

    override suspend fun deleteBudget(budget: Budget) {
        budgetDao.deleteBudget(budget.toEntity())
    }
}
