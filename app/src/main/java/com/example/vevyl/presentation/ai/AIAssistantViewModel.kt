package com.example.vevyl.presentation.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.processor.AIProcessor
import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: MessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val proposal: ParsedTransactionProposal? = null
)

enum class MessageSender {
    USER,
    ASSISTANT
}

data class AIAssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isProcessing: Boolean = false,
    val isModelLoaded: Boolean = true
)

class AIAssistantViewModel(
    private val transactionRepository: TransactionRepository,
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository,
    private val localLLMEngine: LocalLLMEngine
) : ViewModel() {

    private val toolRegistry = FinancialToolRegistry(
        transactionRepository = transactionRepository,
        walletRepository = walletRepository,
        categoryRepository = categoryRepository,
        budgetRepository = budgetRepository
    )

    private val aiProcessor = AIProcessor(
        toolRegistry = toolRegistry,
        llmEngine = localLLMEngine
    )

    private val _uiState = MutableStateFlow(
        AIAssistantUiState(
            messages = listOf(
                ChatMessage(
                    sender = MessageSender.ASSISTANT,
                    text = "Halo! Saya Vevyl AI Financial Assistant (Privat & On-Device). Ada yang bisa saya bantu dengan catatan keuangan Anda hari ini?"
                )
            )
        )
    )
    val uiState: StateFlow<AIAssistantUiState> = _uiState.asStateFlow()

    fun sendMessage(prompt: String) {
        if (prompt.isBlank()) return

        val userMsg = ChatMessage(sender = MessageSender.USER, text = prompt)
        _uiState.value = _uiState.value.copy(
            messages = _uiState.value.messages + userMsg,
            isProcessing = true
        )

        viewModelScope.launch {
            val response = aiProcessor.processQuery(prompt)
            val aiMsg = ChatMessage(
                sender = MessageSender.ASSISTANT,
                text = response.replyText,
                proposal = response.transactionProposal
            )

            _uiState.value = _uiState.value.copy(
                messages = _uiState.value.messages + aiMsg,
                isProcessing = false
            )
        }
    }

    fun confirmProposal(proposal: ParsedTransactionProposal) {
        viewModelScope.launch {
            val wallets = walletRepository.getActiveWallets().first()
            val categories = categoryRepository.getCategoriesByType(proposal.type).first()

            val walletId = wallets.find { it.name.equals(proposal.walletName, ignoreCase = true) }?.id
                ?: wallets.firstOrNull()?.id ?: 1L

            val categoryId = categories.find { it.name.equals(proposal.categoryName, ignoreCase = true) }?.id
                ?: categories.firstOrNull()?.id

            val transaction = Transaction(
                id = UUID.randomUUID().toString(),
                walletId = walletId,
                categoryId = categoryId,
                type = proposal.type,
                amount = proposal.amount,
                description = proposal.description,
                transactionDate = System.currentTimeMillis()
            )

            val result = transactionRepository.addTransaction(transaction)
            val replyText = if (result.isSuccess) {
                "Transaksi berhasil disimpan ke database!"
            } else {
                "Gagal menyimpan transaksi: ${result.exceptionOrNull()?.message}"
            }

            _uiState.value = _uiState.value.copy(
                messages = _uiState.value.messages + ChatMessage(sender = MessageSender.ASSISTANT, text = replyText)
            )
        }
    }
}
