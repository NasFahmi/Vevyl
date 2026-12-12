package com.example.vevyl.di

import android.content.Context
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.data.ai.ChatHistoryStorage
import com.example.vevyl.data.ai.LocalLLMEngineImpl
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.data.local.VevylDatabase
import com.example.vevyl.data.repository.BudgetRepositoryImpl
import com.example.vevyl.data.repository.CategoryRepositoryImpl
import com.example.vevyl.data.repository.TransactionRepositoryImpl
import com.example.vevyl.data.repository.WalletRepositoryImpl
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository

/**
 * Dependency Injection container for Vevyl.
 * Provides application-wide singletons for Database, Repositories, Use Cases, and AI Engines.
 */
interface AppContainer {
    val walletRepository: WalletRepository
    val categoryRepository: CategoryRepository
    val transactionRepository: TransactionRepository
    val budgetRepository: BudgetRepository
    val modelManager: ModelManager
    val localLLMEngine: LocalLLMEngine
    val chatHistoryStorage: ChatHistoryStorage
}

class DefaultAppContainer(
    private val context: Context
) : AppContainer {

    private val database: VevylDatabase by lazy {
        VevylDatabase.getDatabase(context)
    }

    override val modelManager: ModelManager by lazy {
        ModelManager(context)
    }

    override val localLLMEngine: LocalLLMEngine by lazy {
        LocalLLMEngineImpl(context, modelManager)
    }

    override val chatHistoryStorage: ChatHistoryStorage by lazy {
        ChatHistoryStorage(context)
    }

    override val walletRepository: WalletRepository by lazy {
        WalletRepositoryImpl(database.walletDao())
    }

    override val categoryRepository: CategoryRepository by lazy {
        CategoryRepositoryImpl(database.categoryDao())
    }

    override val transactionRepository: TransactionRepository by lazy {
        TransactionRepositoryImpl(database)
    }

    override val budgetRepository: BudgetRepository by lazy {
        BudgetRepositoryImpl(
            budgetDao = database.budgetDao(),
            categoryDao = database.categoryDao(),
            transactionDao = database.transactionDao()
        )
    }
}
