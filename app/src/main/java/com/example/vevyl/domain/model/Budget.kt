package com.example.vevyl.domain.model

data class Budget(
    val id: Long = 0,
    val categoryId: Long,
    val year: Int,
    val month: Int,
    val amountLimit: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val categoryName: String? = null,
    val categoryIcon: String? = null,
    val categoryColor: String? = null,
    val spentAmount: Long = 0
)
