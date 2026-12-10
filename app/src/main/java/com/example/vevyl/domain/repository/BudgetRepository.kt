package com.example.vevyl.domain.repository

import com.example.vevyl.domain.model.Budget
import kotlinx.coroutines.flow.Flow

interface BudgetRepository {
    fun getBudgetsForPeriod(year: Int, month: Int): Flow<List<Budget>>
    suspend fun getBudgetForCategory(categoryId: Long, year: Int, month: Int): Budget?
    suspend fun saveBudget(budget: Budget): Long
    suspend fun deleteBudget(budget: Budget)
}
