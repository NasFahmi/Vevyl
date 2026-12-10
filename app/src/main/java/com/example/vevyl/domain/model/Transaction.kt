package com.example.vevyl.domain.model

data class Transaction(
    val id: String,
    val walletId: Long,
    val categoryId: Long?,
    val type: CategoryType,
    val amount: Long,
    val description: String?,
    val transactionDate: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val walletName: String? = null,
    val categoryName: String? = null,
    val categoryIcon: String? = null,
    val categoryColor: String? = null
)
