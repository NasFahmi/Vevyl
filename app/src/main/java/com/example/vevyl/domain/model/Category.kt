package com.example.vevyl.domain.model

data class Category(
    val id: Long = 0,
    val name: String,
    val type: CategoryType,
    val icon: String = "category",
    val color: String = "#2196F3",
    val isDefault: Boolean = false,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)
