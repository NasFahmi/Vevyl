package com.example.vevyl.presentation.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WalletUiState(
    val wallets: List<Wallet> = emptyList(),
    val isLoading: Boolean = false
)

class WalletViewModel(
    private val walletRepository: WalletRepository
) : ViewModel() {

    val uiState: StateFlow<WalletUiState> = walletRepository.getAllWallets()
        .map { WalletUiState(wallets = it, isLoading = false) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WalletUiState(isLoading = true)
        )

    fun addWallet(name: String, type: String, initialBalance: Long, icon: String, color: String) {
        viewModelScope.launch {
            val wallet = Wallet(
                name = name,
                type = type,
                initialBalance = initialBalance,
                currentBalance = initialBalance,
                icon = icon,
                color = color
            )
            walletRepository.addWallet(wallet)
        }
    }
}
