package com.example.vevyl.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.data.exporter.DataExporter
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class SettingsUiState(
    val walletCount: Int = 0,
    val transactionCount: Int = 0,
    val currency: String = "IDR (Rupiah)",
    val aiEngineName: String = "Local Small Language Model (On-Device)",
    val exportedJson: String? = null,
    val isExporting: Boolean = false
)

class SettingsViewModel(
    walletRepository: WalletRepository,
    categoryRepository: CategoryRepository,
    transactionRepository: TransactionRepository
) : ViewModel() {

    private val dataExporter = DataExporter(walletRepository, categoryRepository, transactionRepository)

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                walletRepository.getAllWallets(),
                transactionRepository.getAllTransactions()
            ) { wallets, transactions ->
                _uiState.value.copy(
                    walletCount = wallets.size,
                    transactionCount = transactions.size
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun exportData() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isExporting = true)
            val json = dataExporter.exportDataToJson()
            _uiState.value = _uiState.value.copy(
                exportedJson = json,
                isExporting = false
            )
        }
    }

    fun clearExportedData() {
        _uiState.value = _uiState.value.copy(exportedJson = null)
    }
}
