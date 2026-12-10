package com.example.vevyl.presentation.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Transfer
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class TransactionsUiState(
    val transactions: List<Transaction> = emptyList(),
    val transfers: List<Transfer> = emptyList(),
    val wallets: List<Wallet> = emptyList(),
    val categories: List<Category> = emptyList(),
    val selectedFilterType: String? = null,
    val isLoading: Boolean = false,
    val userMessage: String? = null
)

class TransactionsViewModel(
    private val transactionRepository: TransactionRepository,
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository
) : ViewModel() {

    private val _filterType = MutableStateFlow<String?>(null)
    private val _userMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<TransactionsUiState> = combine(
        transactionRepository.getAllTransactions(),
        transactionRepository.getAllTransfers(),
        walletRepository.getActiveWallets(),
        categoryRepository.getAllCategories(),
        _filterType,
        _userMessage
    ) { array ->
        @Suppress("UNCHECKED_CAST")
        val transactions = array[0] as List<Transaction>
        @Suppress("UNCHECKED_CAST")
        val transfers = array[1] as List<Transfer>
        @Suppress("UNCHECKED_CAST")
        val wallets = array[2] as List<Wallet>
        @Suppress("UNCHECKED_CAST")
        val categories = array[3] as List<Category>
        val filter = array[4] as String?
        val message = array[5] as String?

        val filteredTx = when (filter) {
            "INCOME" -> transactions.filter { it.type == CategoryType.INCOME }
            "EXPENSE" -> transactions.filter { it.type == CategoryType.EXPENSE }
            else -> transactions
        }

        TransactionsUiState(
            transactions = filteredTx,
            transfers = if (filter == null || filter == "TRANSFER") transfers else emptyList(),
            wallets = wallets,
            categories = categories,
            selectedFilterType = filter,
            isLoading = false,
            userMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TransactionsUiState(isLoading = true)
    )

    fun setFilterType(type: String?) {
        _filterType.value = type
    }

    fun addTransaction(
        walletId: Long,
        categoryId: Long?,
        type: CategoryType,
        amount: Long,
        description: String?,
        date: Long
    ) {
        viewModelScope.launch {
            val transaction = Transaction(
                id = UUID.randomUUID().toString(),
                walletId = walletId,
                categoryId = categoryId,
                type = type,
                amount = amount,
                description = description,
                transactionDate = date
            )
            val result = transactionRepository.addTransaction(transaction)
            result.onFailure {
                _userMessage.value = it.message ?: "Gagal menyimpan transaksi"
            }.onSuccess {
                _userMessage.value = "Transaksi berhasil disimpan"
            }
        }
    }

    fun addTransfer(
        sourceWalletId: Long,
        destinationWalletId: Long,
        amount: Long,
        description: String?,
        date: Long
    ) {
        viewModelScope.launch {
            val transfer = Transfer(
                id = UUID.randomUUID().toString(),
                sourceWalletId = sourceWalletId,
                destinationWalletId = destinationWalletId,
                amount = amount,
                description = description,
                transactionDate = date
            )
            val result = transactionRepository.addTransfer(transfer)
            result.onFailure {
                _userMessage.value = it.message ?: "Gagal melakukan transfer"
            }.onSuccess {
                _userMessage.value = "Transfer berhasil disimpan"
            }
        }
    }

    fun deleteTransaction(transaction: Transaction) {
        viewModelScope.launch {
            transactionRepository.deleteTransaction(transaction)
        }
    }

    fun clearUserMessage() {
        _userMessage.value = null
    }
}
