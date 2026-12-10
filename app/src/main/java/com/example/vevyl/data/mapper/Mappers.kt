package com.example.vevyl.data.mapper

import com.example.vevyl.data.local.entity.BudgetEntity
import com.example.vevyl.data.local.entity.CategoryEntity
import com.example.vevyl.data.local.entity.TransactionEntity
import com.example.vevyl.data.local.entity.TransferEntity
import com.example.vevyl.data.local.entity.WalletEntity
import com.example.vevyl.data.local.pojo.TransactionWithDetails
import com.example.vevyl.data.local.pojo.TransferWithDetails
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Transfer
import com.example.vevyl.domain.model.Wallet

fun WalletEntity.toDomain(): Wallet = Wallet(
    id = id,
    name = name,
    type = type,
    initialBalance = initialBalance,
    currentBalance = currentBalance,
    currency = currency,
    icon = icon,
    color = color,
    isActive = isActive,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun Wallet.toEntity(): WalletEntity = WalletEntity(
    id = id,
    name = name,
    type = type,
    initialBalance = initialBalance,
    currentBalance = currentBalance,
    currency = currency,
    icon = icon,
    color = color,
    isActive = isActive,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    type = CategoryType.valueOf(type),
    icon = icon,
    color = color,
    isDefault = isDefault,
    isActive = isActive,
    createdAt = createdAt
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    type = type.name,
    icon = icon,
    color = color,
    isDefault = isDefault,
    isActive = isActive,
    createdAt = createdAt
)

fun TransactionWithDetails.toDomain(): Transaction = Transaction(
    id = transaction.id,
    walletId = transaction.walletId,
    categoryId = transaction.categoryId,
    type = CategoryType.valueOf(transaction.type),
    amount = transaction.amount,
    description = transaction.description,
    transactionDate = transaction.transactionDate,
    createdAt = transaction.createdAt,
    updatedAt = transaction.updatedAt,
    walletName = wallet.name,
    categoryName = category?.name,
    categoryIcon = category?.icon,
    categoryColor = category?.color
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    walletId = walletId,
    categoryId = categoryId,
    type = type.name,
    amount = amount,
    description = description,
    transactionDate = transactionDate,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun TransferWithDetails.toDomain(): Transfer = Transfer(
    id = transfer.id,
    sourceWalletId = transfer.sourceWalletId,
    destinationWalletId = transfer.destinationWalletId,
    amount = transfer.amount,
    description = transfer.description,
    transactionDate = transfer.transactionDate,
    createdAt = transfer.createdAt,
    sourceWalletName = sourceWallet.name,
    destinationWalletName = destinationWallet.name
)

fun Transfer.toEntity(): TransferEntity = TransferEntity(
    id = id,
    sourceWalletId = sourceWalletId,
    destinationWalletId = destinationWalletId,
    amount = amount,
    description = description,
    transactionDate = transactionDate,
    createdAt = createdAt
)

fun BudgetEntity.toDomain(categoryName: String? = null, categoryIcon: String? = null, categoryColor: String? = null, spentAmount: Long = 0): Budget = Budget(
    id = id,
    categoryId = categoryId,
    year = year,
    month = month,
    amountLimit = amountLimit,
    createdAt = createdAt,
    updatedAt = updatedAt,
    categoryName = categoryName,
    categoryIcon = categoryIcon,
    categoryColor = categoryColor,
    spentAmount = spentAmount
)

fun Budget.toEntity(): BudgetEntity = BudgetEntity(
    id = id,
    categoryId = categoryId,
    year = year,
    month = month,
    amountLimit = amountLimit,
    createdAt = createdAt,
    updatedAt = updatedAt
)
