package com.example.vevyl.domain.model

data class Transfer(
    val id: String,
    val sourceWalletId: Long,
    val destinationWalletId: Long,
    val amount: Long,
    val description: String?,
    val transactionDate: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val sourceWalletName: String? = null,
    val destinationWalletName: String? = null
)
