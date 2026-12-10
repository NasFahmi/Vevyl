package com.example.vevyl.domain.model

data class Wallet(
    val id: Long = 0,
    val name: String,
    val type: String,
    val initialBalance: Long,
    val currentBalance: Long,
    val currency: String = "IDR",
    val icon: String = "wallet",
    val color: String = "#4CAF50",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
